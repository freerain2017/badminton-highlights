#!/usr/bin/env python3
"""Build a signed release APK, upload it, and embed the download link in a blog post.

Designed to be idempotent: re-running replaces the managed download section and
keeps all human-written article text, form fields, tags and publish time intact.
When `github_repo` and `github_token` are configured, the APK and the
corresponding-source archive are also published to a GitHub Release.

Usage:
    python3 scripts/release_publish.py --dry-run
    FREERAIN_ADMIN_PASSWORD=xxx python3 scripts/release_publish.py
    python3 scripts/release_publish.py --skip-build --skip-upload   # blog only
    python3 scripts/release_publish.py --skip-build --publish       # publish the article
    python3 scripts/release_publish.py --skip-github                # no GitHub Release

Config: scripts/release_config.yaml (simple `key: value`; ${ENV} is expanded).
Secrets must come from environment variables, never from the tracked file.
"""

from __future__ import annotations

import argparse
import hashlib
import html
import http.cookiejar
import json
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


def config_value(cfg: dict[str, str], key: str) -> str:
    """Read a config value, treating an unexpanded `${ENV_VAR}` as unset."""
    value = cfg.get(key, "").strip()
    return "" if value.startswith("${") and value.endswith("}") else value


REQUIRED_SIGNATURE_SCHEMES = {
    # AGP 8.x 在 minSdk >= 24 时不会输出 v1（JAR）签名，Android 7.0+ 全部走 v2 校验，
    # 因此发布产物只强制校验 v2 + v3；v3 为后续密钥轮换保留能力。
    "v2": "Verified using v2 scheme (APK Signature Scheme v2): true",
    "v3": "Verified using v3 scheme (APK Signature Scheme v3): true",
}


def missing_signature_schemes(apksigner_output: str) -> list[str]:
    """Return the scheme names the release APK must have but did not report."""
    return [name for name, line in REQUIRED_SIGNATURE_SCHEMES.items() if line not in apksigner_output]


def sha256_file(path: str | Path) -> str:
    digest = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def build_download_markdown(
    version: str,
    min_android: str,
    size_text: str,
    url: str,
    sha256: str,
    source_url: str | None = None,
    source_archive_url: str | None = None,
) -> str:
    """Build the managed section, delimited by markers for safe idempotent updates.

    AGPL-3.0 requires the corresponding source to be offered together with the
    binary. When source links are supplied they are rendered inside the same
    managed block, so every publish keeps the source offer on the same page.
    """
    lines = [
        DOWNLOAD_START,
        "---",
        "",
        LEGACY_HEADING,
        "",
        f"**{version} · Android {min_android} 及以上 · {size_text}**",
        "",
        f"[⬇ 下载 APK 安装包]({url})",
        "",
        "首次安装需在系统设置中允许「安装未知来源应用」。若覆盖安装提示签名冲突，"
        "请先卸载旧版本再安装（本地历史记录会清空）。应用完全离线运行，"
        "无需联网、无需注册账号，视频不会离开手机。",
        "",
        f"- SHA-256：`{sha256}`",
    ]
    if source_url or source_archive_url:
        links = []
        if source_url:
            links.append(f"[GitHub 仓库]({source_url})")
        if source_archive_url:
            links.append(f"[源码包]({source_archive_url})")
        lines.append(f"- 源代码（AGPL-3.0）：{' · '.join(links)}")
        lines.append(
            "- 许可证：[GNU AGPL-3.0](https://www.gnu.org/licenses/agpl-3.0.html)；"
            "本应用基于 [hhoao/huji](https://github.com/hhoao/huji) 修改，"
            "内置模型来自 [Ultralytics YOLO](https://ultralytics.com/license)（AGPL-3.0）"
        )
    lines.append(DOWNLOAD_END)
    return "\n".join(lines)


def source_archive_name(version: str) -> str:
    """Name of the corresponding-source archive published next to the APK."""
    return f"badminton-highlights-{version}-src.tar.gz"


def github_release_tag(version: str) -> str:
    """Normalize the config version label into a git tag name (`0.1.1` -> `v0.1.1`)."""
    version = version.strip()
    return version if version.startswith("v") else f"v{version}"


def build_github_release_payload(tag: str, version: str, source_url: str) -> dict[str, object]:
    """Release body doubles as the AGPL offer for the binaries attached to it."""
    return {
        "tag_name": tag,
        "name": f"BadmintonClips {version}",
        "body": (
            f"离线安卓羽毛球自动剪辑 App {version}。\n\n"
            f"- 许可证：GNU AGPL-3.0，对应源码：{source_url}/tree/{tag}\n"
            "- 资产：签名 APK 与同版本对应源码包 `badminton-highlights-<version>-src.tar.gz`\n"
        ),
        "draft": False,
        "prerelease": False,
    }


def github_asset_url(repo: str, tag: str, asset_name: str) -> str:
    """Public download URL of an uploaded release asset."""
    return f"https://github.com/{repo}/releases/download/{tag}/{asset_name}"


def github_upload_url(upload_url: str, asset_name: str) -> str:
    """Turn the templated `upload_url` returned by the API into a concrete one."""
    return upload_url.split("{", 1)[0] + "?name=" + urllib.parse.quote(asset_name)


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


def extract_article_fields(page_html: str) -> dict[str, str | list[str]]:
    """Pull all submitted form values out of a Django admin change page.

    `<select multiple>` becomes a list of the selected option values (empty list
    when nothing is selected), so re-posting never sends an invalid empty value.
    """
    fields: dict[str, str | list[str]] = {}
    for tag in re.findall(r"<(?:input|textarea|select)\b[^>]*>", page_html, re.I):
        a = _attrs(tag)
        name = a.get("name")
        if not name:
            continue
        if re.match(r"<input", tag, re.I) and a.get("type") in ("submit", "button", "file"):
            continue
        if re.match(r"<select", tag, re.I):
            continue  # parsed below, where `multiple` is handled
        fields[name] = a.get("value", "")

    for match in re.finditer(
        r"<textarea\b[^>]*name=\"([^\"]+)\"[^>]*>(.*?)</textarea>", page_html, re.I | re.S
    ):
        fields[match.group(1)] = html.unescape(match.group(2)).strip()

    for match in re.finditer(
        r"<select\b[^>]*?\bname=\"([^\"]+)\"[^>]*>(.*?)</select>", page_html, re.I | re.S
    ):
        name = match.group(1)
        opening_tag = match.group(0).split(">", 1)[0]
        options = re.findall(r"<option\b([^>]*)>", match.group(2), re.I)
        selected = [o for o in options if re.search(r"\bselected\b", o)]
        if re.search(r"\bmultiple\b", opening_tag, re.I):
            fields[name] = [_attrs(o).get("value", "") for o in selected]
            continue
        chosen = selected or options[:1]
        if chosen:
            fields[name] = _attrs(chosen[0]).get("value", "")

    return fields


def build_form_payload(
    fields: dict[str, str | list[str]],
    content: str,
    summary: str,
    status: str | None = None,
) -> dict[str, str | list[str]]:
    """Keep every admin field as-is, overriding only content and summary.

    `status` is only overridden when the caller explicitly asks to publish, so a
    draft article is never published by accident.
    """
    ignored = {"_save", "_addanother", "_continue", "is_top"}
    payload = {
        key: value
        for key, value in fields.items()
        if key not in ignored and not key.startswith("_save")
    }
    payload["content"] = content
    payload["summary"] = summary
    if status:
        payload["status"] = status
    return payload


def extract_form_errors(page_html: str) -> list[str]:
    """Collect validation messages Django re-renders on a rejected admin form."""
    messages: list[str] = []
    for block in re.findall(
        r"<ul[^>]*class=\"[^\"]*errorlist[^\"]*\"[^>]*>(.*?)</ul>", page_html, re.I | re.S
    ):
        for item in re.findall(r"<li>(.*?)</li>", block, re.I | re.S):
            text = html.unescape(re.sub(r"<[^>]+>", "", item)).strip()
            if text:
                messages.append(text)
    return messages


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
        "allprojects { p ->\n"
        "    // 在 AGP 创建 variant 之前配置签名，afterEvaluate 阶段再设置 v1 已不生效。\n"
        "    p.plugins.withId('com.android.application') {\n"
        "        def props = new Properties()\n"
        "        def lp = new File(p.projectDir, 'local.properties')\n"
        "        if (lp.exists()) { lp.withInputStream { props.load(it) } }\n"
        "        def ks = props.getProperty('release.keystore')\n"
        "        if (ks) {\n"
        "            p.android.signingConfigs {\n"
        "                release {\n"
        "                    storeFile p.file(ks)\n"
        "                    storePassword props.getProperty('release.storePassword')\n"
        "                    keyAlias props.getProperty('release.keyAlias')\n"
        "                    keyPassword props.getProperty('release.keyPassword')\n"
        "                    // AGP 8.x 在 minSdk >= 24 时不输出 v1；显式开 v3 以支持后续密钥轮换。\n"
        "                    enableV3Signing = true\n"
        "                }\n"
        "            }\n"
        "            p.android.buildTypes.release.signingConfig = p.android.signingConfigs.release\n"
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
    result = run(
        [cfg["apksigner"], "verify", "--verbose", "--print-certs", str(apk)],
        capture=True,
    )
    missing = missing_signature_schemes(result.stdout)
    if "Verifies" not in result.stdout or missing:
        raise RuntimeError(
            "APK signature verification failed; missing schemes: "
            + (", ".join(missing) or "none")
            + "\n"
            + result.stdout
            + result.stderr
        )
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


def build_source_archive(cfg: dict[str, str], dry_run: bool) -> Path:
    """Create the corresponding-source tarball from the current commit.

    A dirty working tree would make the archive differ from the built APK, so a
    real publish refuses to continue unless everything is committed.
    """
    project = Path(cfg["project_dir"])
    prefix = f"badminton-highlights-{cfg['version']}/"
    archive = project / "build" / "release" / source_archive_name(cfg["version"])
    cmd = [
        "git", "-C", str(project), "archive", "--format=tar.gz",
        f"--prefix={prefix}", "-o", str(archive), "HEAD",
    ]
    if dry_run:
        print("[dry-run] " + " ".join(cmd))
        return archive
    status = run(["git", "-C", str(project), "status", "--porcelain"], capture=True)
    if status.stdout.strip():
        raise RuntimeError(
            "Working tree is not clean; commit all changes before publishing source:\n"
            + status.stdout
        )
    archive.parent.mkdir(parents=True, exist_ok=True)
    run(cmd)
    if not archive.exists() or archive.stat().st_size == 0:
        raise RuntimeError(f"Source archive was not created: {archive}")
    return archive


def upload_source_archive(cfg: dict[str, str], archive: Path, dry_run: bool) -> str:
    """Upload the source archive next to the APK, matching AGPL-3.0 §6(d)."""
    remote = f"{cfg['ssh_user']}@{cfg['ssh_host']}"
    remote_path = f"{cfg['remote_dir']}/{archive.name}"
    url = f"{cfg['base_url']}/media/downloads/{archive.name}"
    commands = [
        ["ssh", "-o", "BatchMode=yes", remote, f"mkdir -p {cfg['remote_dir']}"],
        ["scp", "-o", "BatchMode=yes", str(archive), f"{remote}:{remote_path}"],
        ["ssh", "-o", "BatchMode=yes", remote, f"sha256sum {remote_path}"],
    ]
    if dry_run:
        for cmd in commands:
            print("[dry-run] " + " ".join(cmd))
        return url
    for cmd in commands[:-1]:
        run(cmd)
    result = run(commands[-1], capture=True)
    remote_hash = result.stdout.split()[0] if result.stdout.split() else ""
    local_hash = sha256_file(archive)
    if remote_hash.lower() != local_hash.lower():
        raise RuntimeError(
            f"Source archive checksum mismatch: local={local_hash} remote={remote_hash}"
        )
    return url


GITHUB_API = "https://api.github.com"


def _github_request(
    method: str,
    url: str,
    token: str,
    payload: dict[str, object] | None = None,
    body: bytes | None = None,
    content_type: str = "application/vnd.github+json",
) -> tuple[int, dict]:
    """Call the GitHub REST API and return (status, decoded JSON).

    HTTP errors are returned instead of raised so callers can branch on 404/422.
    """
    headers = {
        "Authorization": f"Bearer {token}",
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "badminton-highlights-release",
    }
    data = body
    if payload is not None:
        data = json.dumps(payload).encode("utf-8")
    request = urllib.request.Request(url, data=data, headers=headers, method=method)
    request.add_header("Content-Type", content_type)
    try:
        with urllib.request.urlopen(request, timeout=120) as resp:
            raw = resp.read()
            return resp.status, json.loads(raw) if raw else {}
    except urllib.error.HTTPError as exc:
        raw = exc.read()
        try:
            parsed = json.loads(raw) if raw else {}
        except json.JSONDecodeError:
            parsed = {"message": raw.decode("utf-8", "replace")}
        return exc.code, parsed


def ensure_github_release(cfg: dict[str, str], tag: str, dry_run: bool) -> dict:
    """Create the release for `tag`, or reuse the existing one (idempotent)."""
    repo = cfg["github_repo"]
    if dry_run:
        print(f"[dry-run] create or reuse GitHub release {repo}@{tag}")
        return {"upload_url": f"{GITHUB_API}/repos/{repo}/releases/0/assets{{?name,label}}", "assets": []}
    token = cfg["github_token"]
    status, release = _github_request(
        "GET", f"{GITHUB_API}/repos/{repo}/releases/tags/{tag}", token
    )
    if status == 200:
        print(f"[info] reusing existing GitHub release {tag}")
        return release
    if status != 404:
        raise RuntimeError(f"GitHub release lookup failed ({status}): {release}")
    payload = build_github_release_payload(tag, cfg["version"], cfg["source_url"])
    status, release = _github_request(
        "POST", f"{GITHUB_API}/repos/{repo}/releases", token, payload=payload
    )
    if status not in (200, 201):
        raise RuntimeError(f"GitHub release creation failed ({status}): {release}")
    return release


def upload_github_asset(
    cfg: dict[str, str], release: dict, asset: Path, tag: str, dry_run: bool
) -> str:
    """Attach a file to the release, replacing a same-named asset from an earlier run."""
    repo = cfg["github_repo"]
    url = github_asset_url(repo, tag, asset.name)
    if dry_run:
        print(f"[dry-run] upload GitHub release asset {asset.name} -> {url}")
        return url
    token = cfg["github_token"]
    for existing in release.get("assets", []):
        if existing.get("name") == asset.name:
            status, result = _github_request(
                "DELETE", f"{GITHUB_API}/repos/{repo}/releases/assets/{existing['id']}", token
            )
            if status not in (200, 204):
                raise RuntimeError(f"GitHub asset deletion failed ({status}): {result}")
    status, result = _github_request(
        "POST",
        github_upload_url(release["upload_url"], asset.name),
        token,
        body=asset.read_bytes(),
        content_type="application/octet-stream",
    )
    if status not in (200, 201):
        raise RuntimeError(f"GitHub asset upload failed ({status}): {result}")
    return url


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

    def _post(self, url: str, data: dict[str, str | list[str]]) -> str:
        body = urllib.parse.urlencode(data, doseq=True).encode()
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

    def update_article(
        self,
        cfg: dict[str, str],
        content: str,
        summary: str,
        status: str | None = None,
    ) -> None:
        url = f"{self.base}/admin/blog/article/{cfg['article_id']}/change/"
        page = self._get(url)
        fields = extract_article_fields(page)
        token = fields.get("csrfmiddlewaretoken")
        if not token:
            raise RuntimeError("CSRF token not found on article edit page")
        payload = build_form_payload(fields, content, summary, status)
        payload["csrfmiddlewaretoken"] = token
        payload["_save"] = "保存"
        saved = self._post(url, payload)
        errors = extract_form_errors(saved)
        if errors:
            raise RuntimeError("Article save rejected: " + "; ".join(errors))


def verify_public(
    cfg: dict[str, str],
    download_url: str,
    sha256: str,
    source_url: str | None = None,
    source_archive_url: str | None = None,
) -> None:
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
    if source_url:
        with urllib.request.urlopen(source_url, timeout=30) as resp:
            if resp.status != 200:
                raise RuntimeError(f"Source repository URL invalid: {source_url}")
    if source_archive_url:
        request = urllib.request.Request(
            source_archive_url, headers={"Range": "bytes=0-1"}
        )
        with urllib.request.urlopen(request, timeout=30) as resp:
            data = resp.read()
            if not data.startswith(b"\x1f\x8b"):
                raise RuntimeError(
                    f"Source archive URL is not a gzip file: {source_archive_url}"
                )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", default=str(CONFIG_PATH))
    parser.add_argument("--dry-run", action="store_true", help="print actions without doing them")
    parser.add_argument("--offline", action="store_true", help="pass --offline to Gradle")
    parser.add_argument("--skip-build", action="store_true")
    parser.add_argument("--skip-upload", action="store_true")
    parser.add_argument("--skip-blog", action="store_true")
    parser.add_argument("--skip-github", action="store_true", help="do not publish a GitHub Release")
    parser.add_argument("--publish", action="store_true", help="set the article status to published")
    parser.add_argument("--version", help="override version label in config")
    args = parser.parse_args(argv)

    config_file = Path(args.config)
    if not config_file.exists():
        config_file = EXAMPLE_CONFIG_PATH
        print(f"[warn] {args.config} missing, using example config")
    cfg = parse_config(config_file.read_text(encoding="utf-8"))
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
    elif not args.dry_run:
        print(
            "[warn] --skip-build reuses the existing APK; the source archive is "
            "generated from HEAD and may not match that binary"
        )

    download_url = (
        f"{cfg['base_url']}/media/downloads/{cfg['apk_name']}"
        if args.skip_upload
        else upload_apk(cfg, apk, sha256, args.dry_run)
    )

    # AGPL-3.0 §6(d): publish the corresponding source next to the binary.
    source_url = cfg.get("source_url", "").strip()
    if not source_url:
        raise RuntimeError("source_url is required for AGPL-3.0 compliance")
    source_archive = build_source_archive(cfg, args.dry_run)
    if args.skip_upload:
        source_archive_url = f"{cfg['base_url']}/media/downloads/{source_archive.name}"
    else:
        source_archive_url = upload_source_archive(cfg, source_archive, args.dry_run)

    # 备份分发通道：同样的 APK 与源码包也挂到 GitHub Release。
    github_urls: list[str] = []
    github_repo = config_value(cfg, "github_repo")
    if github_repo and not args.skip_github:
        github_token = config_value(cfg, "github_token")
        if not github_token:
            print("[warn] github_repo is set but github_token is empty; skipping GitHub Release")
        else:
            tag = github_release_tag(cfg["version"])
            release = ensure_github_release(cfg, tag, args.dry_run)
            github_urls.append(upload_github_asset(cfg, release, apk, tag, args.dry_run))
            github_urls.append(
                upload_github_asset(cfg, release, source_archive, tag, args.dry_run)
            )

    section = build_download_markdown(
        cfg["version"],
        cfg["min_android"],
        size_text=size_mb,
        url=download_url,
        sha256=sha256,
        source_url=source_url,
        source_archive_url=source_archive_url,
    )
    if not args.skip_blog:
        if not cfg.get("admin_password"):
            raise RuntimeError("admin_password is empty; set FREERAIN_ADMIN_PASSWORD in env")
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
            session.update_article(
                cfg, new_content, new_summary, status="published" if args.publish else None
            )
            verify_public(
                cfg,
                download_url,
                sha256,
                source_url=source_url,
                source_archive_url=source_archive_url,
            )
            print(f"[ok] article updated: {cfg['public_url']}")

    print(f"[ok] APK: {apk} | sha256={sha256}")
    print(f"[ok] download: {download_url}")
    print(f"[ok] source: {source_archive} -> {source_archive_url}")
    for url in github_urls:
        print(f"[ok] github asset: {url}")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as exc:  # noqa: BLE001 - CLI should surface a clear message
        print(f"[error] {exc}", file=sys.stderr)
        sys.exit(1)
