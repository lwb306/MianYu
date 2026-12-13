import hashlib
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from urllib.error import HTTPError

from publish import publish
from upload import deploy, check_previous


class TestPublication(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.apk = self.root / "signed.apk"
        self.apk.write_bytes(b"test fixture only")
        self.package = "cn.mianyu.asmr.preview"
        self.name = "update-" + self.package + ".json"
        self.base = "https://download.example.org/mianyu/"
        self.dest = "D:/site/mianyu"
        inspected = patch("publish.inspect", return_value=(self.package, 2, "1.1.0-preview"))
        self.inspect = inspected.start()
        self.addCleanup(inspected.stop)

    def stage(self):
        return publish(self.root, self.apk, self.root, "测试")

    def test_digest_size_and_manifest(self):
        info = self.stage()
        self.assertEqual(hashlib.sha256(self.apk.read_bytes()).hexdigest(), info["sha256"])
        self.assertEqual(self.apk.stat().st_size, info["size"])
        self.assertEqual(info, json.loads((self.root/"public"/self.name).read_bytes()))
        self.assertEqual(info, self.stage())

    def test_replacing_same_code_with_different_content_rejected(self):
        self.stage()
        self.apk.write_bytes(b"different artifact")
        with self.assertRaises(ValueError):
            self.stage()

    def test_remote_downgrade_wrong_channel_and_mismatch_rejected(self):
        info = self.stage()
        check_previous(None, info)
        for replacement in ({"versionCode": 3}, {"sha256": "bad"}, {"packageName": "another"}):
            with self.assertRaises(ValueError):
                check_previous(json.dumps({**info, **replacement}).encode(), info)

    def test_failed_public_download_never_publishes_manifest(self):
        info = self.stage()
        with patch("upload.send") as send, patch("upload.fetch", side_effect=[
                HTTPError(self.base, 404, "not found", None, None), b"error page"]):
            with self.assertRaises(ValueError):
                deploy("example", self.dest, self.base, self.root/"public", info)
        self.assertEqual(send.call_count, 1)
        self.assertEqual(send.call_args.args[2].suffix, ".apk")

    def test_only_verified_files_leave_the_build_host(self):
        info = self.stage()
        manifest = (self.root/"public"/self.name).read_bytes()
        with patch("upload.send") as send, patch("upload.fetch", side_effect=[
                HTTPError(self.base, 404, "not found", None, None), self.apk.read_bytes(), manifest]):
            deploy("example", self.dest, self.base, self.root/"public", info)
        self.assertEqual([op.args[2].name for op in send.call_args_list], [info["file"], self.name])

    def test_no_upload_to_an_unrelated_directory(self):
        info = self.stage()
        for path in ("C:/web", "C:/web/../mianyu", "C:/", "D:/other-app"):
            with self.assertRaises(ValueError):
                deploy("example", path, self.base, self.root/"public", info)

    def test_rejected_apk_does_not_touch_public(self):
        self.inspect.side_effect = ValueError("wrong certificate")
        with self.assertRaises(ValueError):
            self.stage()
        self.assertFalse((self.root/"public").exists())
