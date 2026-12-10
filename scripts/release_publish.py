#!/usr/bin/env python3
"""Build a signed release APK, upload it, and embed the download link in a blog post.

Designed to be idempotent: re-running replaces the managed download section and
keeps all human-written article text, form fields, tags and publish time intact.

Usage:
    python3 scripts/release_publish.py --dry-run
    FREERAIN_ADMIN_PASSWORD=xxx python3 scripts/release_publish.py
    python3 scripts/release_publish.py --skip-build --skip-upload   # blog only

Config: scripts/release_config.yaml (simple `key: value`; ${ENV} is expanded).
Secrets must come from environment variables, never from the tracked file.
"""

from __future__ import annotations

import argparse
import hashlib
import html
import http.cookiejar
import os
import re
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

DOWNLOAD_START = "<!-- AUTOCLIP_DOWNLOAD_START -->"
DOWNLOAD_END = "<!-- AUTOCLIP_DOWNLOAD_END -->"
LEGACY_HEADING = "## 下载安装"
SUMMARY_NOTE_DEFAULT = "文末可下载 APK 安装包。"

CONFIG_PATH = Path(__file__).resolve().parent / "release_config.yaml"
EXAMPLE_CONFIG_PATH = Path(__file__).resolve().parent / "release_config.example.yaml"


# --------------------------------------------------------------------------- #
# Pure helpers (unit tested)
# --------------------------------------------------------------------------- #

def parse_config(text: str) -> dict[str, str]:
    """Parse a minimal `key: value` config. Expands ${ENV_VAR} in values."""
    result: dict[str, str] = {}
    for raw in text.splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or ":" not in line:
            continue
        key, value = line.split(":", 1)
        value = value.strip().strip('"').strip("'")
        result[key.strip()] = os.path.expandvars(value)
    return result


def sha256_file(path: str | Path) -> str:
    digest = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def build_download_markdown(
    version: str, min_android: str, size_text: str, url: str, sha256: str
) -> str:
    """Build the managed section, delimited by markers for safe idempotent updates."""
    return (
        f"{DOWNLOAD_START}\n"
        f"---\n\n"
        f"{LEGACY_HEADING}\n\n"
        f"**{version} · Android {min_android} 及以上 · {size_text}**\n\n"
        f"[⬇ 下载 APK 安装包]({url})\n\n"
        f"首次安装需在系统设置中允许「安装未知来源应用」。应用完全离线运行，"
        f"无需联网、无需注册账号，视频不会离开手机。\n\n"
        f"- SHA-256：`{sha256}`\n"
        f"{DOWNLOAD_END}"
    )


def _strip_legacy_section(content: str) -> str:
    """Remove an old unmarked '## 下载安装' section (kept for upgrade safety)."""
    index = content.find(LEGACY_HEADING)
    if index < 0:
        return content
    head = content[:index].rstrip()
    # Drop a horizontal rule immediately preceding the managed heading.
    head = re.sub(r"\n\s*---\s*$", "", head).rstrip()
    return head


def replace_download_section(content: str, section: str) -> str:
    """Replace the managed section between markers, or append it once.

    Also cleans up the legacy unmarked section from earlier manual posts, so a
    first run of the script does not stack two download sections.
    """
    if DOWNLOAD_START in content and DOWNLOAD_END in content:
        before, rest = content.split(DOWNLOAD_START, 1)
        _, after = rest.split(DOWNLOAD_END, 1)
        head = before.rstrip()
        tail = after.strip()
        return head + "\n\n" + section + (("\n\n" + tail) if tail else "") + "\n"
    head = _strip_legacy_section(content)
    return head.rstrip() + "\n\n" + section + "\n"


def append_download_note(summary: str, note: str = SUMMARY_NOTE_DEFAULT) -> str:
    """Add the download hint to the summary at most once."""
    summary = summary.strip()
    if not summary or note in summary:
        return summary + ("" if not summary else "")
    return summary + note


def _attrs(tag: str) -> dict[str, str]:
    return {
        m.group(1): html.unescape(m.group(3) or m.group(2) or "")
        for m in re.finditer(r'([A-Za-z_][\w-]*)\s*=\s*("([^"]*)"|\'([^\']*)\')', tag)
    }


def extract_article_fields(page_html: str) -> dict[str, str]:
    """Pull all submitted form values out of a Django admin change page."""
    fields: dict[str, str] = {}
    for tag in re.findall(r"<(?:input|textarea|select)\b[^>]*>", page_html, re.I):
        a = _attrs(tag)
        name = a.get("name")
        if not name:
            continue
        if re.match(r"<input", tag, re.I) and a.get("type") in ("submit", "button", "file"):
            continue
        fields[name] = a.get("value", "")

    for match in re.finditer(
        r"<textarea\b[^>]*name=\"([^\"]+)\"[^>]*>(.*?)</textarea>", page_html, re.I | re.S
    ):
        fields[match.group(1)] = html.unescape(match.group(2)).strip()

    for match in re.finditer(r"<select\b[^>]*name=\"([^\"]+)\"[^>]*>(.*?)</select>", page_html, re.I | re.S):
        options = re.findall(r"<option\b([^>]*)>", match.group(2), re.I)
        selected = [o for o in options if re.search(r"\bselected\b", o)]
        chosen = selected or options[:1]
        if chosen:
            a = _attrs(chosen[0])
            fields[match.group(1)] = a.get("value", "")

    return fields


def build_form_payload(
    fields: dict[str, str], content: str, summary: str
) -> dict[str, str]:
    """Keep every admin field as-is, overriding only content and summary."""
    ignored = {"_save", "_addanother", "_continue", "is_top"}
    payload = {
        key: value
        for key, value in fields.items()
        if key not in ignored and not key.startswith("_save")
    }
    payload["content"] = content
    payload["summary"] = summary
    return payload


# --------------------------------------------------------------------------- #
# Side-effecting pipeline steps
# --------------------------------------------------------------------------- #

def read_local_properties(path: Path) -> dict[str, str]:
    values: dict[str, str] = {}
    if not path.exists():
        return values
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line.strip() or line.strip().startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        values[key.strip()] = value.strip().replace("\\:", ":").replace("\\\\", "\\")
    return values


def run(cmd: list[str], *, cwd: str | None = None, capture: bool = False, check: bool = True):
    print(f"$ {' '.join(cmd)}")
    if capture:
        return subprocess.run(cmd, cwd=cwd, text=True, capture_output=True, check=check)
    return subprocess.run(cmd, cwd=cwd, check=check)


def build_release(cfg: dict[str, str], dry_run: bool, offline: bool) -> tuple[Path, str]:
    app_dir = Path(cfg["app_dir"])
    init = Path(cfg.get("signing_init", str(Path(__file__).resolve().parent / "_signing.init.gradle")))
    init.write_text(
        "allprojects {\n"
        "    afterEvaluate { p ->\n"
        "        if (p.plugins.hasPlugin('com.android.application')) {\n"
        "            def props = new Properties()\n"
        "            def lp = new File(p.projectDir, 'local.properties')\n"
        "            if (lp.exists()) { lp.withInputStream { props.load(it) } }\n"
        "            def ks = props.getProperty('release.keystore')\n"
        "            if (ks) {\n"
        "                p.android.signingConfigs {\n"
        "                    release {\n"
        "                        storeFile p.file(ks)\n"
        "                        storePassword props.getProperty('release.storePassword')\n"
        "                        keyAlias props.getProperty('release.keyAlias')\n"
        "                        keyPassword props.getProperty('release.keyPassword')\n"
        "                    }\n"
        "                }\n"
        "                p.android.buildTypes.release.signingConfig = p.android.signingConfigs.release\n"
        "            }\n"
        "        }\n"
        "    }\n"
        "}\n",
        encoding="utf-8",
    )
    cmd = [cfg["gradle"], "-p", str(app_dir), "assembleRelease", "-I", str(init), "--no-daemon"]
    if offline:
        cmd.append("--offline")
    if dry_run:
        print("[dry-run] " + " ".join(cmd))
    else:
        env = os.environ.copy()
        env["JAVA_HOME"] = cfg["java_home"]
        saved = os.environ.copy()
        os.environ.update(env)
        try:
            subprocess.run(cmd, cwd=cfg["project_dir"], check=True)
        finally:
            os.environ.clear()
            os.environ.update(saved)

    apk = app_dir / "build/outputs/apk/release" / cfg["apk_name"]
    if dry_run:
        return apk, "dry-run"
    if not apk.exists():
        raise RuntimeError(f"APK not found after build: {apk}")
    result = run([cfg["apksigner"], "verify", "--print-certs", str(apk)], capture=True)
    if "Verifies" not in result.stdout or "Verified using v2 scheme" not in result.stdout:
        raise RuntimeError("APK signature verification failed:\n" + result.stdout + result.stderr)
    return apk, sha256_file(apk)


def upload_apk(cfg: dict[str, str], apk: Path, sha256: str, dry_run: bool) -> str:
    remote = f"{cfg['ssh_user']}@{cfg['ssh_host']}"
    remote_path = f"{cfg['remote_dir']}/{cfg['apk_name']}"
    commands = [
        ["ssh", "-o", "BatchMode=yes", remote, f"mkdir -p {cfg['remote_dir']}"],
        ["scp", "-o", "BatchMode=yes", str(apk), f"{remote}:{remote_path}"],
        ["ssh", "-o", "BatchMode=yes", remote, f"sha256sum {remote_path}"],
    ]
    if dry_run:
        for cmd in commands:
            print("[dry-run] " + " ".join(cmd))
        return f"{cfg['base_url']}/media/downloads/{cfg['apk_name']}"
    for cmd in commands[:-1]:
        run(cmd)
    result = run(commands[-1], capture=True)
    remote_hash = result.stdout.split()[0] if result.stdout.split() else ""
    if remote_hash.lower() != sha256.lower():
        raise RuntimeError(f"Upload checksum mismatch: local={sha256} remote={remote_hash}")
    return f"{cfg['base_url']}/media/downloads/{cfg['apk_name']}"


class AdminSession:
    """Minimal Django admin client with CSRF + HTTPS Referer/Origin handling."""

    def __init__(self, base: str, username: str, password: str):
        self.base = base.rstrip("/")
        self.username = username
        self.password = password
        self.jar = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(
            urllib.request.HTTPCookieProcessor(self.jar)
        )

    def _get(self, url: str) -> str:
        with self.opener.open(urllib.request.Request(url, headers={"Referer": self.base + "/"})) as resp:
            return resp.read().decode("utf-8")

    def _post(self, url: str, data: dict[str, str]) -> str:
        body = urllib.parse.urlencode(data).encode()
        request = urllib.request.Request(
            url,
            data=body,
            headers={
                "Referer": url,
                "Origin": self.base,
                "Content-Type": "application/x-www-form-urlencoded",
            },
        )
        with self.opener.open(request) as resp:
            return resp.read().decode("utf-8")

    def login(self) -> None:
        login_url = self.base + "/admin/login/"
        page = self._get(login_url)
        token = re.search(r'name="csrfmiddlewaretoken"\s+value="([^"]+)"', page)
        if not token:
            raise RuntimeError("CSRF token not found on login page")
        page = self._post(
            login_url,
            {
                "csrfmiddlewaretoken": token.group(1),
                "username": self.username,
                "password": self.password,
                "next": "/admin/",
            },
        )
        if "登录" in page and 'name="username"' in page:
            raise RuntimeError("Admin login failed (check credentials)")

    def update_article(self, cfg: dict[str, str], content: str, summary: str) -> None:
        url = f"{self.base}/admin/blog/article/{cfg['article_id']}/change/"
        page = self._get(url)
        fields = extract_article_fields(page)
        token = fields.get("csrfmiddlewaretoken")
        if not token:
            raise RuntimeError("CSRF token not found on article edit page")
        payload = build_form_payload(fields, content, summary)
        payload["csrfmiddlewaretoken"] = token
        payload["_save"] = "保存"
        self._post(url, payload)


def verify_public(cfg: dict[str, str], download_url: str, sha256: str) -> None:
    public = cfg["public_url"]
    with urllib.request.urlopen(public, timeout=30) as resp:
        page = resp.read().decode("utf-8")
    if download_url not in page:
        raise RuntimeError(f"Download link missing from public article: {public}")
    if sha256 not in page:
        raise RuntimeError(f"SHA-256 missing from public article: {public}")
    request = urllib.request.Request(download_url, headers={"Range": "bytes=0-3"})
    with urllib.request.urlopen(request, timeout=30) as resp:
        data = resp.read()
        if resp.status not in (200, 206) or not data.startswith(b"PK"):
            raise RuntimeError(f"APK download URL invalid: {download_url}")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", default=str(CONFIG_PATH))
    parser.add_argument("--dry-run", action="store_true", help="print actions without doing them")
    parser.add_argument("--offline", action="store_true", help="pass --offline to Gradle")
    parser.add_argument("--skip-build", action="store_true")
    parser.add_argument("--skip-upload", action="store_true")
    parser.add_argument("--skip-blog", action="store_true")
    parser.add_argument("--version", help="override version label in config")
    args = parser.parse_args(argv)

    config_file = Path(args.config)
    if not config_file.exists():
        config_file = EXAMPLE_CONFIG_PATH
        print(f"[warn] {args.config} missing, using example config")
    cfg = parse_config(config_file.read_text(encoding="utf-8"))
    if not cfg.get("admin_password"):
        raise RuntimeError("admin_password is empty; set FREERAIN_ADMIN_PASSWORD in env")
    if args.version:
        cfg["version"] = args.version

    apk = Path(cfg["app_dir"]) / "build/outputs/apk/release" / cfg["apk_name"]
    sha256 = sha256_file(apk) if apk.exists() else ""
    size_mb = f"{apk.stat().st_size / 1024 / 1024:.0f} MB" if apk.exists() else cfg.get("size_text", "")

    if not args.skip_build:
        apk, sha256 = build_release(cfg, args.dry_run, args.offline)
        size_mb = f"{apk.stat().st_size / 1024 / 1024:.0f} MB"
    elif not sha256:
        raise RuntimeError(f"--skip-build requires an existing APK: {apk}")

    download_url = (
        f"{cfg['base_url']}/media/downloads/{cfg['apk_name']}"
        if args.skip_upload
        else upload_apk(cfg, apk, sha256, args.dry_run)
    )

    section = build_download_markdown(
        cfg["version"], cfg["min_android"], size_text=size_mb, url=download_url, sha256=sha256
    )
    if not args.skip_blog:
        session = AdminSession(cfg["base_url"], cfg["admin_username"], cfg["admin_password"])
        if args.dry_run:
            print("[dry-run] login to admin and update article; new section:")
            print(section)
        else:
            session.login()
            # Preserve the existing article text by reading it from the admin form.
            url = f"{cfg['base_url']}/admin/blog/article/{cfg['article_id']}/change/"
            page = session._get(url)
            fields = extract_article_fields(page)
            new_content = replace_download_section(fields["content"], section)
            new_summary = append_download_note(fields.get("summary", ""))
            session.update_article(cfg, new_content, new_summary)
            verify_public(cfg, download_url, sha256)
            print(f"[ok] article updated: {cfg['public_url']}")

    print(f"[ok] APK: {apk} | sha256={sha256}")
    print(f"[ok] download: {download_url}")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as exc:  # noqa: BLE001 - CLI should surface a clear message
        print(f"[error] {exc}", file=sys.stderr)
        sys.exit(1)
