"""Deploy one signed channel via Windows OpenSSH. Only the APK and manifest leave this machine."""
import argparse
import hashlib
import json
import re
import ssl
import subprocess
import time
import urllib.parse
import urllib.request
import uuid
from pathlib import Path
from urllib.error import HTTPError

from publish import SIGNERS, publish

OPTIONS = ["-o", "StrictHostKeyChecking=yes", "-o", "BatchMode=yes", "-o", "ConnectTimeout=20",
           "-o", "ServerAliveInterval=10", "-o", "ConnectionAttempts=2"]


def sha(data):
    return hashlib.sha256(data).hexdigest()


def fetch(url, limit, *, byte_range=None):
    class NoRedirect(urllib.request.HTTPRedirectHandler):
        def redirect_request(self, *args):
            return None
    handlers = [NoRedirect()]
    if urllib.parse.urlsplit(url).netloc == "frp-cat.com:22297":
        cert = Path(__file__).resolve().parents[1] / "app/src/main/res/raw/mianyu_updates.pem"
        context = ssl.create_default_context(cafile=str(cert))
        handlers.append(urllib.request.HTTPSHandler(context=context))
    opener = urllib.request.build_opener(*handlers)
    headers = {"Cache-Control": "no-cache", "Accept-Encoding": "identity"}
    if byte_range is not None:
        start, end, total = byte_range
        headers["Range"] = f"bytes={start}-{end}"
    with opener.open(urllib.request.Request(url, headers=headers), timeout=120) as response:
        if response.headers.get("Content-Encoding", "identity").lower() != "identity":
            raise ValueError("Unexpected update content encoding")
        if byte_range is None:
            if response.status != 200:
                raise ValueError("Expected 200")
        elif (response.status != 206 or
              response.headers.get("Content-Range") != f"bytes {start}-{end}/{total}"):
            raise ValueError("Range requests not supported, previous manifest untouched")
        body = response.read(limit + 1)
        if len(body) > limit or (byte_range is not None and len(body) != end-start+1):
            raise ValueError("Unexpected response length")
        return body


def check_previous(old, new):
    if not old:
        return
    prev = json.loads(old)
    if prev["packageName"] != new["packageName"] or prev["versionCode"] > new["versionCode"]:
        raise ValueError("Another channel or a newer version already exists")
    if prev["versionCode"] == new["versionCode"] and prev["sha256"] != new["sha256"]:
        raise ValueError("An existing version cannot be replaced by a different build")


def send(host, path, file, expected, previous=None):
    temp = "mianyu-upload-" + uuid.uuid4().hex + ".part"
    if not re.fullmatch(r"[A-Za-z0-9._-]+\.(apk|json)", file.name):
        raise ValueError("Unsafe filename")
    # A random staging path and compare-and-swap prevent concurrent manifest overwrites.
    for attempt in range(3):
        try:
            subprocess.run(["scp", *OPTIONS, str(file), host + ":" + path + "/" + temp],
                           check=True, timeout=600)
            break
        except subprocess.CalledProcessError as error:
            if error.returncode != 255 or attempt == 2:
                raise
            time.sleep(3 * (attempt + 1))
    test = "throw 'Refusing to overwrite an existing file'"
    if previous:
        test = (
            f"if ((Get-FileHash -LiteralPath $dest -Algorithm SHA256).Hash -ne '{previous}') "
            "{ throw 'Previous manifest changed' }; $backup=$tmp+'.bak'; "
            "[IO.File]::Replace($tmp,$dest,$backup); Remove-Item -LiteralPath $backup -Force"
        )
    command = (
        "$ErrorActionPreference='Stop'; "
        f"$root='{path}'; $tmp=Join-Path $root '{temp}'; $dest=Join-Path $root '{file.name}'; "
        "try { "
        f"if ((Get-FileHash -LiteralPath $tmp -Algorithm SHA256).Hash -ne '{expected}') "
        "{ throw 'Staging digest mismatch' }; "
        "if (Test-Path -LiteralPath $dest) { "
        f"if ((Get-FileHash -LiteralPath $dest -Algorithm SHA256).Hash -ne '{expected}') "
        "{ " + test + " } } else { [IO.File]::Move($tmp,$dest) }; "
        "(Get-FileHash -LiteralPath $dest -Algorithm SHA256).Hash "
        "} finally { if (Test-Path -LiteralPath $tmp) { Remove-Item -LiteralPath $tmp -Force } }"
    )
    result = subprocess.run(["ssh", *OPTIONS, host, command], stdout=subprocess.PIPE, check=True, timeout=90)
    if result.stdout.strip().decode("ascii").lower() != expected:
        raise ValueError("Remote digest mismatch")


def deploy(host, directory, base, public, info):
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]{0,120}", host):
        raise ValueError("Specify the configured SSH alias")
    if not re.fullmatch(r"[A-Za-z]:/(?:[a-zA-Z0-9_-]+/)+mianyu", directory):
        raise ValueError("Expected the dedicated Windows deployment directory ending in /mianyu")
    if not re.fullmatch(r"https://[A-Za-z0-9.-]+(?::[0-9]+)?/(?:[A-Za-z0-9_-]+/)*mianyu/", base):
        raise ValueError("Expected a public HTTPS directory ending in /mianyu/")
    app = info["packageName"]
    if app not in SIGNERS:
        raise ValueError("Unknown package")
    manifest = public / ("update-" + app + ".json")
    path = public / info["file"]
    if json.loads(manifest.read_bytes()) != info or sha(path.read_bytes()) != info["sha256"]:
        raise ValueError("Staged content changed")
    try:
        old = fetch(base + manifest.name, 16384)
    except HTTPError as error:
        if error.code != 404:
            raise
        old = None
    check_previous(old, info)
    send(host, directory, path, info["sha256"])
    if sha(fetch(base + path.name, info["size"])) != info["sha256"]:
        raise ValueError("Public APK mismatch. The previous manifest is untouched.")
    print("APK verified over HTTPS", base + path.name, flush=True)
    if info.get("reuse"):
        # Exercise a non-zero offset as well as the final byte before switching channels.
        total = info["size"]
        with path.open("rb") as local:
            for start in (total // 2, total - 64):
                local.seek(start)
                if fetch(base + path.name, 64, byte_range=(start, start+63, total)) != local.read(64):
                    raise ValueError("Public range mismatch. The previous manifest is untouched.")
        print("Partial APK responses verified over HTTPS", flush=True)
    send(host, directory, manifest, sha(manifest.read_bytes()), sha(old) if old else None)
    if fetch(base + manifest.name, 16384) != manifest.read_bytes():
        raise ValueError("Public manifest mismatch")
    print("Manifest verified over HTTPS", base + manifest.name, flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("apk", type=Path)
    parser.add_argument("--root", required=True, type=Path)
    parser.add_argument("--host", required=True)
    parser.add_argument("--directory", required=True)
    parser.add_argument("--base", required=True)
    parser.add_argument("--build-tools", required=True, type=Path)
    parser.add_argument("--notes", default="")
    args = parser.parse_args()
    info = publish(args.root, args.apk, args.build_tools, args.notes)
    deploy(args.host, args.directory, args.base, args.root / "public", info)
