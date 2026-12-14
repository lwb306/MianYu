import hashlib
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
