import hashlib
import io
import json
import tempfile
import unittest
import urllib.request
from pathlib import Path
from unittest.mock import patch

from verify_github import AssetRedirect, LATEST, META, RELEASES, asset_url, fetch, verify


class GitHubPublicationTest(unittest.TestCase):
    tag = "v1.7.1-preview"
    cdn = ("https://release-assets.githubusercontent.com/github-production-release-asset/"
           "1494766838/12345678-1234-abcd-1234-1234567890ab?signature=example")

    def test_only_this_repository_and_release_are_followed(self):
        tagged = RELEASES + "download/" + self.tag + "/" + META
        handler = AssetRedirect(tagged)
        first = urllib.request.Request(LATEST + META)
        second = handler.redirect_request(first, None, 302, "", {}, tagged)
        third = handler.redirect_request(second, None, 302, "", {}, self.cdn)
        self.assertTrue(asset_url(third.full_url))
        self.assertRaises(ValueError, handler.redirect_request, third, None, 302, "", {}, self.cdn)
        for url in [self.cdn.replace("1494766838", "100"), self.cdn.replace("https:", "http:"),
                    self.cdn.replace("com/", "com.example.org/"), self.cdn + "#fragment",
                    self.cdn.split("?")[0], tagged.replace("1.7.1", "1.8.0"), tagged + "?extra"]:
            self.assertRaises(ValueError, handler.redirect_request, first, None, 302, "", {}, url)

    def test_bad_tag_or_unrelated_assets_never_reach_network(self):
        with patch("verify_github.urllib.request.build_opener") as op:
            self.assertRaises(ValueError, fetch, "../unknown", META, 8)
            self.assertRaises(ValueError, fetch, self.tag, "not-a-release.apk", 8)
            op.assert_not_called()

    @staticmethod
    def reply(data, status=200, content_range=None):
        result = io.BytesIO(data)
        result.headers = {"Content-Range": content_range}
        result.status = status
        return result

    @patch("verify_github.time.sleep")
    @patch("verify_github.urllib.request.build_opener")
    def test_incomplete_package_resumes_from_exact_prefix(self, op, sleep):
        request = op.return_value.open
        request.side_effect = [self.reply(b"abc"), self.reply(b"def", 206, "bytes 3-5/6")]
        self.assertEqual(fetch(self.tag, "cn.mianyu.asmr.preview-13-abcdef123456.apk", 6), b"abcdef")
        self.assertEqual([call.args[0].get_header("Range") for call in request.call_args_list],
                         [None, "bytes=3-5"])
        sleep.assert_called_once()

    @patch("verify_github.time.sleep")
    @patch("verify_github.urllib.request.build_opener")
    def test_interrupted_recheck_does_not_mix_manifests(self, op, sleep):
        request = op.return_value.open
        request.side_effect = [self.reply(b"old"), self.reply(b"newest")]
        self.assertEqual(fetch(self.tag, META, 6), b"newest")
        self.assertIsNone(request.call_args.args[0].get_header("Range"))

    @patch("verify_github.time.sleep")
    @patch("verify_github.urllib.request.build_opener")
    def test_no_silent_restart_or_different_range(self, op, sleep):
        name = "cn.mianyu.asmr.preview-13-abcdef123456.apk"
        for bad in [self.reply(b"abcdef"), self.reply(b"cdef", 206, "bytes 2-5/6"),
                    self.reply(b"defg", 206, "bytes 3-5/6")]:
            op.return_value.open.side_effect = [self.reply(b"abc"), bad]
            self.assertRaises(ValueError, fetch, self.tag, name, 6)

    @patch("verify_github.time.sleep")
    @patch("verify_github.urllib.request.build_opener")
    def test_repeated_interruption_has_a_limit(self, op, sleep):
        op.return_value.open.side_effect = [self.reply(b"") for _ in range(6)]
        self.assertRaises(ValueError, fetch, self.tag, META, 6)
        self.assertEqual(op.return_value.open.call_count, 6)

    @patch("verify_github.time.sleep")
    @patch("verify_github.urllib.request.build_opener")
    def test_progress_across_more_than_six_connections(self, op, sleep):
        name = "cn.mianyu.asmr.preview-13-abcdef123456.apk"
        data = bytes(range(32))
        request = op.return_value.open
        request.side_effect = [self.reply(data[:4])] + [
            self.reply(data[i:i+4], 206, f"bytes {i}-31/32") for i in range(4, 32, 4)]
        self.assertEqual(fetch(self.tag, name, len(data)), data)
        self.assertEqual(request.call_count, 8)
        self.assertEqual(request.call_args.args[0].get_header("Range"), "bytes=28-31")

    @patch("verify_github.time.sleep")
    @patch("verify_github.urllib.request.build_opener")
    def test_stalled_package_remains_bounded_after_progress(self, op, sleep):
        name = "cn.mianyu.asmr.preview-13-abcdef123456.apk"
        request = op.return_value.open
        request.side_effect = [self.reply(b"ab")] + [self.reply(b"", 206, "bytes 2-31/32") for _ in range(6)]
        self.assertRaisesRegex(ValueError, "2 of 32 bytes", fetch, self.tag, name, 32)
        self.assertEqual(request.call_count, 7)

    def test_all_checks_and_corruption(self):
        data = bytes(range(256))
        digest = hashlib.sha256(data).hexdigest()
        name = "cn.mianyu.asmr.preview-13-" + digest[:12] + ".apk"
        raw = json.dumps(dict(versionName=self.tag[1:], packageName="cn.mianyu.asmr.preview",
                              versionCode=13, file=name, sha256=digest, size=len(data))).encode()
        with tempfile.TemporaryDirectory() as root:
            meta = Path(root) / META
            meta.write_bytes(raw)
            with patch("verify_github.fetch", side_effect=[raw, data, data[:64], data[128:192], data[-64:]]) as get:
                verify(meta)
                self.assertEqual(get.call_count, 5)
            with patch("verify_github.fetch", side_effect=[raw, data, data[:64], data[128:192], b"wrong"]):
                self.assertRaises(ValueError, verify, meta)
            with patch("verify_github.fetch", side_effect=[raw, data[::-1]]):
                self.assertRaises(ValueError, verify, meta)
