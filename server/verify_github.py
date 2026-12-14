"""Anonymous post-publish checks for the preview channel. Never follow arbitrary redirects."""
import hashlib
import http.client
import json
import re
import sys
import time
import urllib.error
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
    first, last = (0, total - 1) if span is None else span
    require(0 <= first <= last < total <= 268435456, "Invalid range")
    expected = last - first + 1
    received = bytearray()
    # Poor links may deliver a few MiB on each connection. Count stalls separately
    # from useful progress, while still bounding the total number of connections.
    stalls = 0
    for attempt in range(64):
        # A moving manifest must be read in one response. Only the pinned APK is resumable.
        if name == META:
            received.clear()
        offset = first + len(received)
        ranged = span is not None or offset > 0
        if ranged:
            headers["Range"] = f"bytes={offset}-{last}"
        opener = urllib.request.build_opener(AssetRedirect(tagged))
        try:
            with opener.open(urllib.request.Request(url, headers=headers), timeout=90) as reply:
                require(reply.headers.get("Content-Encoding", "identity").lower() == "identity", "Encoded content")
                if ranged:
                    require(reply.status == 206 and
                            reply.headers.get("Content-Range") == f"bytes {offset}-{last}/{total}",
                            "Range verification failed")
                else:
                    require(reply.status == 200, "Download failed")
                length = reply.headers.get("Content-Length")
                require(length is None or int(length) == last + 1 - offset, "Unexpected content length")
                while True:
                    block = reply.read(min(65536, expected - len(received) + 1))
                    if not block:
                        break
                    received.extend(block)
                    require(len(received) <= expected, "Response too large")
                if len(received) == expected:
                    return bytes(received)
        except urllib.error.HTTPError as exc:
            if exc.code not in (408, 500, 502, 503, 504):
                raise
            exc.close()
        except (OSError, http.client.IncompleteRead):
            if len(received) == expected:
                raise
        progressed = name != META and len(received) > offset - first
        stalls = 0 if progressed else stalls + 1
        if stalls >= 6 or attempt == 63:
            break
        print(f"Retrying {name} after {len(received)} of {expected} bytes", flush=True)
        time.sleep(max(1, stalls))
    raise ValueError(f"Incomplete download of {name}: {len(received)} of {expected} bytes")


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
