"""Unit tests for the release publish script (pure helpers only, no network)."""

import os
import sys
import tempfile
import unittest
import urllib.parse
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from release_publish import (  # noqa: E402
    DOWNLOAD_END,
    DOWNLOAD_START,
    REQUIRED_SIGNATURE_SCHEMES,
    append_download_note,
    build_download_markdown,
    build_form_payload,
    build_github_release_payload,
    config_value,
    extract_article_fields,
    extract_form_errors,
    github_asset_url,
    github_release_tag,
    github_upload_url,
    missing_signature_schemes,
    parse_config,
    replace_download_section,
    sha256_file,
    source_archive_name,
)

ORIGINAL_ARTICLE = (
    "打完球，精彩对打常只占录像一小部分。这款离线安卓 App 用端侧 AI 逐帧识别"
    "打球片段，跳过捡球与间歇，自动合并导出成片。大视频不卡顿，单双打都支持，"
    "飞行模式也能用；视频不出手机，隐私有保障。想快速拿到打球集锦的球友，值得一试。"
)

LEGACY_SECTION = """

---

## 下载安装

**v0.1.0 · Android 7.0 及以上 · 约 62 MB**

[⬇ 下载 APK 安装包](https://www.freerain.cloud/media/downloads/badminton-highlights-release.apk)

首次安装需在系统设置中允许「安装未知来源应用」。

- 文件：`badminton-highlights-release.apk`
- SHA-256：`oldsum`
"""

EDIT_HTML = """<html><form action="/admin/blog/article/14/change/" method="post">
<input type="hidden" name="csrfmiddlewaretoken" value="TOKEN123">
<input type="text" name="title" value="羽毛球爱好者的福音" id="id_title">
<input type="text" name="slug" value="badminton-offline-auto-clip">
<input type="text" name="published_at_0" value="2026/12/10">
<input type="text" name="published_at_1" value="17:34">
<textarea name="summary" cols="40" rows="10">摘要文本</textarea>
<textarea name="content" cols="40" rows="10">
%s
</textarea>
<select name="status" id="id_status">
<option value="draft">草稿</option>
<option value="published" selected>已发布</option>
</select>
<select name="author" id="id_author"><option value="1" selected>admin</option></select>
<select name="category" id="id_category"><option value="5" selected>智慧运动</option></select>
<input type="checkbox" name="is_top" id="id_is_top">
</form></html>""" % (ORIGINAL_ARTICLE + LEGACY_SECTION)


class ReplaceDownloadSectionTest(unittest.TestCase):
    def test_absent_marker_appends_once(self):
        section = build_download_markdown(
            version="v0.1.0", min_android="7.0", size_text="62 MB",
            url="https://example.com/a.apk", sha256="abc123",
        )
        result = replace_download_section(ORIGINAL_ARTICLE, section)
        self.assertIn(DOWNLOAD_START, result)
        self.assertIn(DOWNLOAD_END, result)
        self.assertTrue(result.startswith(ORIGINAL_ARTICLE))
        self.assertEqual(result.count(DOWNLOAD_START), 1)

    def test_legacy_section_is_removed_not_stacked(self):
        """Current published article has a plain '## 下载安装' section with no markers."""
        section = build_download_markdown(
            version="v0.1.1", min_android="7.0", size_text="63 MB",
            url="https://example.com/b.apk", sha256="newsum",
        )
        result = replace_download_section(ORIGINAL_ARTICLE + LEGACY_SECTION, section)
        self.assertNotIn("oldsum", result)
        self.assertIn("newsum", result)
        self.assertEqual(result.count("## 下载安装"), 1)
        self.assertEqual(result.count(DOWNLOAD_START), 1)

    def test_existing_markers_replaced_and_idempotent(self):
        first = build_download_markdown("v1", "7.0", "1 MB", "u1", "h1")
        second = build_download_markdown("v2", "7.0", "2 MB", "u2", "h2")
        content = replace_download_section(ORIGINAL_ARTICLE, first)
        updated = replace_download_section(content, second)
        self.assertNotIn("h1", updated)
        self.assertIn("h2", updated)
        self.assertEqual(updated, replace_download_section(updated, second))

    def test_build_markdown_contains_required_facts(self):
        md = build_download_markdown(
            "v0.1.0", "7.0", "62 MB", "https://x/app.apk", "deadbeef",
            source_url="https://github.com/freerain2017/badminton-highlights",
            source_archive_url="https://x/badminton-highlights-v0.1.0-src.tar.gz",
        )
        for token in ("v0.1.0", "Android 7.0", "62 MB", "https://x/app.apk", "deadbeef"):
            self.assertIn(token, md)
        self.assertIn("[GitHub 仓库](https://github.com/freerain2017/badminton-highlights)", md)
        self.assertIn("[源码包](https://x/badminton-highlights-v0.1.0-src.tar.gz)", md)
        self.assertIn("AGPL-3.0", md)
        self.assertEqual(md.count("源代码"), 1)
        self.assertIn("签名冲突", md)

    def test_source_links_survive_section_replacement(self):
        first = build_download_markdown(
            "v0.1.0", "7.0", "62 MB", "u1", "h1",
            source_url="https://github.com/freerain2017/badminton-highlights",
            source_archive_url="https://x/v0.1.0-src.tar.gz",
        )
        second = build_download_markdown(
            "v0.1.1", "7.0", "35 MB", "u2", "h2",
            source_url="https://github.com/freerain2017/badminton-highlights",
            source_archive_url="https://x/v0.1.1-src.tar.gz",
        )
        updated = replace_download_section(
            replace_download_section(ORIGINAL_ARTICLE, first), second
        )
        self.assertNotIn("v0.1.0-src.tar.gz", updated)
        self.assertIn("v0.1.1-src.tar.gz", updated)
        self.assertEqual(updated.count("源代码"), 1)
        # 源代码行 1 次 + 许可证行 2 次（链接文字与括号内各一次）。
        self.assertEqual(updated.count("AGPL-3.0"), 3)


class SourceArchiveNameTest(unittest.TestCase):
    def test_contains_version(self):
        self.assertEqual(
            source_archive_name("v0.1.1"),
            "badminton-highlights-v0.1.1-src.tar.gz",
        )


class ConfigValueTest(unittest.TestCase):
    def test_unexpanded_placeholder_is_treated_as_unset(self):
        cfg = {"github_token": "${GITHUB_TOKEN}", "github_repo": "owner/repo"}
        self.assertEqual(config_value(cfg, "github_token"), "")
        self.assertEqual(config_value(cfg, "github_repo"), "owner/repo")
        self.assertEqual(config_value(cfg, "missing"), "")


class SignatureSchemeTest(unittest.TestCase):
    def test_release_output_with_all_schemes_is_accepted(self):
        output = "\n".join(["Verifies", *REQUIRED_SIGNATURE_SCHEMES.values()])
        self.assertEqual(missing_signature_schemes(output), [])

    def test_v2_only_apk_reports_v3_missing(self):
        output = "\n".join(["Verifies", REQUIRED_SIGNATURE_SCHEMES["v2"]])
        self.assertEqual(missing_signature_schemes(output), ["v3"])

    def test_non_verbose_output_reports_every_scheme(self):
        """apksigner without --verbose only prints `Verifies`, so schemes look absent."""
        self.assertEqual(missing_signature_schemes("Verifies\n"), ["v2", "v3"])


class GitHubReleaseTest(unittest.TestCase):
    def test_tag_is_normalized(self):
        self.assertEqual(github_release_tag("0.1.1"), "v0.1.1")
        self.assertEqual(github_release_tag("v0.1.1"), "v0.1.1")

    def test_asset_url_points_at_the_tag(self):
        self.assertEqual(
            github_asset_url("owner/repo", "v0.1.1", "app.apk"),
            "https://github.com/owner/repo/releases/download/v0.1.1/app.apk",
        )

    def test_upload_url_template_is_replaced_with_asset_name(self):
        self.assertEqual(
            github_upload_url(
                "https://uploads.github.com/repos/o/r/releases/1/assets{?name,label}",
                "a b.apk",
            ),
            "https://uploads.github.com/repos/o/r/releases/1/assets?name=a%20b.apk",
        )

    def test_payload_carries_tag_and_agpl_offer(self):
        payload = build_github_release_payload("v0.1.2", "v0.1.2", "https://github.com/o/r")
        self.assertEqual(payload["tag_name"], "v0.1.2")
        self.assertFalse(payload["draft"])
        self.assertIn("AGPL-3.0", payload["body"])
        self.assertIn("https://github.com/o/r/tree/v0.1.2", payload["body"])


class ParseConfigTest(unittest.TestCase):
    def test_yaml_style_simple_config(self):
        text = """
project_dir: D:/repo/app
article_id: "14"
slug: badminton-offline-auto-clip
version: v0.1.0
ssh_host: www.freerain.cloud
ssh_user: ubuntu
remote_dir: /home/ubuntu/site/media/downloads
base_url: https://www.freerain.cloud
admin_password: ${FREERAIN_ADMIN_PASSWORD}
"""
        os.environ["FREERAIN_ADMIN_PASSWORD"] = "secret-from-env"
        cfg = parse_config(text)
        self.assertEqual(cfg["article_id"], "14")
        self.assertEqual(cfg["slug"], "badminton-offline-auto-clip")
        self.assertEqual(cfg["admin_password"], "secret-from-env")
        self.assertEqual(cfg["remote_dir"], "/home/ubuntu/site/media/downloads")


class ExtractArticleFieldsTest(unittest.TestCase):
    def test_extracts_all_fields_from_django_form(self):
        fields = extract_article_fields(EDIT_HTML)
        self.assertEqual(fields["csrfmiddlewaretoken"], "TOKEN123")
        self.assertEqual(fields["title"], "羽毛球爱好者的福音")
        self.assertEqual(fields["slug"], "badminton-offline-auto-clip")
        self.assertEqual(fields["status"], "published")
        self.assertEqual(fields["author"], "1")
        self.assertEqual(fields["category"], "5")
        self.assertIn("## 下载安装", fields["content"])
        self.assertEqual(fields["published_at_0"], "2026/12/10")
        self.assertEqual(fields["published_at_1"], "17:34")

    def test_form_payload_overrides_only_content_and_summary(self):
        fields = extract_article_fields(EDIT_HTML)
        payload = build_form_payload(fields, "NEW CONTENT", "NEW SUMMARY")
        self.assertEqual(payload["content"], "NEW CONTENT")
        self.assertEqual(payload["summary"], "NEW SUMMARY")
        self.assertEqual(payload["title"], "羽毛球爱好者的福音")
        self.assertEqual(payload["status"], "published")
        self.assertNotIn("is_top", payload)

    def test_draft_status_is_kept_unless_publish_requested(self):
        fields = {"status": "draft", "title": "羽毛球"}
        self.assertEqual(build_form_payload(fields, "c", "s")["status"], "draft")
        self.assertEqual(
            build_form_payload(fields, "c", "s", status="published")["status"], "published"
        )


class MultiSelectTest(unittest.TestCase):
    MULTI_SELECT = (
        '<select name="tags" multiple class="selectfilter" data-field-name="标签">'
        '<option value="1">笔记</option>'
        '<option value="3" selected>部署运维</option>'
        '<option value="5" selected>羽毛球</option>'
        "</select>"
    )

    def test_all_selected_values_are_kept(self):
        fields = extract_article_fields(self.MULTI_SELECT)
        self.assertEqual(fields["tags"], ["3", "5"])
        self.assertNotIn("标签", fields)

    def test_multiple_select_is_not_parsed_as_single_value(self):
        """The old regex grabbed the last `name=` on the tag, i.e. `data-field-name`."""
        fields = extract_article_fields(self.MULTI_SELECT)
        self.assertIsInstance(fields["tags"], list)

    def test_empty_multiple_select_is_omitted_from_payload(self):
        html = '<select name="tags" multiple><option value="1">笔记</option></select>'
        payload = build_form_payload(extract_article_fields(html), "c", "s")
        encoded = urllib.parse.urlencode(payload, doseq=True)
        self.assertNotIn("tags", encoded)
        self.assertIn("content=c", encoded)

    def test_selected_values_are_encoded_once_per_value(self):
        payload = build_form_payload(extract_article_fields(self.MULTI_SELECT), "c", "s")
        encoded = urllib.parse.urlencode(payload, doseq=True)
        self.assertIn("tags=3", encoded)
        self.assertIn("tags=5", encoded)


class FormErrorsTest(unittest.TestCase):
    def test_collects_django_errorlist_messages(self):
        html = (
            '<div class="form-row errors"><ul class="errorlist">'
            "<li>“”不是一个有效的值</li></ul></div>"
            '<ul class="errorlist nonfield"><li>请更正下面的错误</li></ul>'
        )
        self.assertEqual(
            extract_form_errors(html), ["“”不是一个有效的值", "请更正下面的错误"]
        )

    def test_clean_form_reports_no_errors(self):
        self.assertEqual(extract_form_errors("<form></form>"), [])


class SummaryNoteTest(unittest.TestCase):
    def test_note_appended_once(self):
        note = "文末可下载 APK 安装包。"
        self.assertEqual(append_download_note("摘要", note), "摘要" + note)
        already = "摘要" + note
        self.assertEqual(append_download_note(already, note), already)


class Sha256Test(unittest.TestCase):
    def test_matches_known_digest(self):
        with tempfile.NamedTemporaryFile(delete=False) as fh:
            fh.write(b"hello")
            path = fh.name
        try:
            self.assertEqual(
                sha256_file(path),
                "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            )
        finally:
            os.unlink(path)


if __name__ == "__main__":
    unittest.main(verbosity=2)
