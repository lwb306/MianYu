import hashlib
import json
import tempfile
import unittest
from zipfile import ZipFile, ZIP_STORED, ZIP_DEFLATED, ZipInfo
from pathlib import Path
from unittest.mock import patch, MagicMock
from urllib.error import HTTPError

from publish import publish, reusable_entries, MIN_REUSE, MAX_ENTRIES, MANIFEST_LIMIT
from upload import deploy, check_previous, fetch


class TestPublication(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.apk = self.root / "signed.apk"
        with ZipFile(self.apk, "w") as apk:
            apk.writestr("assets/small.txt", b"test fixture only")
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

    def bundle(self):
        with ZipFile(self.apk, "w") as z:
            z.writestr("classes.dex", b"d"*MIN_REUSE)
            z.writestr("assets/compressed", b"w"*MIN_REUSE, compress_type=ZIP_DEFLATED)
            z.writestr("assets/../escape", b"v"*MIN_REUSE)
            z.writestr("assets/small", b"-"*(MIN_REUSE-1))
            entry = ZipInfo("assets/ja_zh.mymz")
            entry.extra = b"\xfe\xca\x04\x00test"
            z.writestr(entry, b"Z"*(MIN_REUSE*3), compress_type=ZIP_STORED)
            z.writestr("assets/sounds/pages.ogg", b"Q"*MIN_REUSE, compress_type=ZIP_STORED)
        return self.apk.read_bytes()

    def test_stored_offsets_are_raw_signed_apk_bytes(self):
        data = self.bundle()
        info = self.stage()
        self.assertEqual(info["reuse"], reusable_entries(data))
        self.assertEqual([r["entry"] for r in info["reuse"]], ["assets/ja_zh.mymz", "assets/sounds/pages.ogg"])
        self.assertEqual(self.stage(), info)
        for entry, name in zip(info["reuse"], [b"Z", b"Q"]):
            start, length = entry["offset"], entry["size"]
            block = data[start:start+length]
            self.assertEqual(name*length, block)
            self.assertEqual(hashlib.sha256(block).hexdigest(), entry["sha256"])

    def test_reuse_budget_fits_old_clients_and_keeps_largest(self):
        with ZipFile(self.apk, "w") as z:
            for i in range(MAX_ENTRIES+8):
                z.writestr("assets/"+("a"*137)+str(i), bytes([i])*(MIN_REUSE+i))
        info = publish(self.root, self.apk, self.root, "屿"*1500)
        idx = info["reuse"]
        self.assertLessEqual(len(idx), MAX_ENTRIES)
        self.assertLessEqual((self.root/"public"/self.name).stat().st_size, MANIFEST_LIMIT)
        self.assertEqual(idx[-1]["size"], MIN_REUSE+MAX_ENTRIES+7)
        self.assertEqual(idx, sorted(idx, key=lambda e: e["offset"]))

    def test_rejects_stored_entry_with_inconsistent_local_name_or_method(self):
        original = bytearray(self.bundle())
        with ZipFile(self.apk) as apk:
            pos = apk.getinfo("assets/ja_zh.mymz").header_offset
        for offset, replacement in [(30, ord("x")), (8, ZIP_DEFLATED)]:
            changed = original.copy()
            changed[pos+offset] = replacement
            with self.assertRaises(ValueError):
                reusable_entries(bytes(changed))

    def test_upload_verifier_requires_exact_ranges_and_identity(self):
        payload = b"12345"
        correct = "bytes 10-14/80"
        with patch("upload.urllib.request.build_opener") as create_opener:
            response = MagicMock()
            create_opener.return_value.open.return_value.__enter__.return_value = response
            url = self.base + "new.apk"
            for status, content_range, encoding, data in (
                    (200, correct, "identity", payload), (206, "bytes 9-13/80", "identity", payload),
                    (206, "bytes 10-14/99", "identity", payload), (206, correct, "gzip", payload),
                    (206, correct, "identity", payload+b"6"), (206, correct, "identity", payload[:-1])):
                response.status = status
                response.headers = {"Content-Range": content_range, "Content-Encoding": encoding}
                response.read.return_value = data
                with self.assertRaises(ValueError):
                    fetch(url, 5, byte_range=(10, 14, 80))
            response.read.return_value = payload
            self.assertEqual(fetch(url, 5, byte_range=(10, 14, 80)), payload)
            request = create_opener.return_value.open.call_args.args[0]
            self.assertEqual(request.get_header("Range"), "bytes=10-14")
            self.assertEqual(request.get_header("Accept-encoding"), "identity")

    def test_ranges_checked_before_promoting_manifest(self):
        data = self.bundle()
        info = self.stage()
        manifest = (self.root/"public"/self.name).read_bytes()
        start = len(data)//2
        with patch("upload.send") as send, patch("upload.fetch", side_effect=[
                None, data, data[start:start+64], data[-64:], manifest]) as fetch:
            deploy("example", self.dest, self.base, self.root/"public", info)
        self.assertEqual(fetch.call_args_list[2].kwargs["byte_range"], (start,start+63,len(data)))
        self.assertEqual([c.args[2].suffix for c in send.call_args_list], [".apk",".json"])
        with patch("upload.send") as send, patch("upload.fetch", side_effect=[None,data,b"wrong range"]):
            with self.assertRaises(ValueError):
                deploy("example", self.dest, self.base, self.root/"public", info)
        self.assertEqual(send.call_count, 1)

    def test_rejected_apk_does_not_touch_public(self):
        self.inspect.side_effect = ValueError("wrong certificate")
        with self.assertRaises(ValueError):
            self.stage()
        self.assertFalse((self.root/"public").exists())
