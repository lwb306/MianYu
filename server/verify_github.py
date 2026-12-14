"""Anonymous post-publish checks for the preview channel. Never follow arbitrary redirects."""
import hashlib
import json
import re
import sys
import urllib.parse
import urllib.request
from pathlib import Path

RELEASES = "https://github.com/lwb306/MianYu/releases/"
LATEST = RELEASES + "latest/download/"
META = "update-cn.mianyu.asmr.preview.json"
ASSET_PATH = re.compile(r"/github-production-release-asset/1494766838/[a-fA-F0-9]{8}-(?:[a-fA-F0-9]{4}-){3}[a-fA-F0-9]{12}")


def require(ok, message):
    if not ok:
        raise ValueError(message)


def asset_url(url):
    u = urllib.parse.urlsplit(url)
    return (u.scheme == "https" and u.netloc == "release-assets.githubusercontent.com"
            and not u.fragment and bool(u.query) and ASSET_PATH.fullmatch(u.path) is not None)


class AssetRedirect(urllib.request.HTTPRedirectHandler):
    def __init__(self, tagged):
        super().__init__()
        self.tagged = tagged

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        require(req.full_url in (self.tagged, LATEST + META), "Unexpected download redirect")
        require(asset_url(newurl) or (req.full_url == LATEST + META and newurl == self.tagged),
                "Unexpected GitHub destination")
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def fetch(tag, name, total, span=None):
    require(re.fullmatch(r"v\d+\.\d+\.\d+-preview", tag), "Unexpected version")
    require(name == META or re.fullmatch(r"cn\.mianyu\.asmr\.preview-\d+-[a-f0-9]{12}\.apk", name),
            "Unexpected file")
    tagged = RELEASES + "download/" + tag + "/" + name
    url = LATEST + name if name == META else tagged
    headers = {"Cache-Control": "no-cache", "Accept-Encoding": "identity", "User-Agent": "MianYu-Release-Check"}
    expected = total
    if span is not None:
        first, last = span
        require(0 <= first <= last < total, "Invalid range")
        headers["Range"] = f"bytes={first}-{last}"
        expected = last - first + 1
    opener = urllib.request.build_opener(AssetRedirect(tagged))
    with opener.open(urllib.request.Request(url, headers=headers), timeout=120) as reply:
        require(reply.headers.get("Content-Encoding", "identity").lower() == "identity", "Encoded content")
        if span is not None:
            require(reply.status == 206 and reply.headers.get("Content-Range") == f"bytes {first}-{last}/{total}",
                    "Range verification failed")
        else:
            require(reply.status == 200, "Download failed")
        data = reply.read(expected + 1)
        require(len(data) == expected, "Unexpected response size")
        return data


def verify(path):
    require(path.name == META and 0 < path.stat().st_size <= 16384, "Check the preview manifest")
    raw = path.read_bytes()
    m = json.loads(raw)
    require(m["packageName"] == "cn.mianyu.asmr.preview", "Wrong Android channel")
    tag = "v" + m["versionName"]
    require(re.fullmatch("[0-9a-f]{64}", m["sha256"]), "Invalid digest")
    name = f'{m["packageName"]}-{m["versionCode"]}-{m["sha256"][:12]}.apk'
    size = m["size"]
    require(name == m["file"] and 128 <= size <= 268435456, "Invalid release metadata")
    require(fetch(tag, META, len(raw)) == raw, "Latest release does not match the staged manifest")
    data = fetch(tag, name, size)
    require(hashlib.sha256(data).hexdigest() == m["sha256"], "Signed APK digest mismatch")
    for start in (0, size // 2, size - 64):
        require(fetch(tag, name, size, (start, start+63)) == data[start:start+64], "Range content mismatch")
    print(f"Verified {tag}, {size} bytes, SHA-256 {m['sha256']}, 3 ranges")


if __name__ == "__main__":
    verify(Path(sys.argv[1]))
