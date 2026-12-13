"""Verify a signed APK and stage an atomic update. Run on the build host, never copy signing keys."""
import argparse
import hashlib
from io import BytesIO
import struct
from zipfile import ZipFile, ZIP_STORED
import os
from pathlib import Path
import re
import subprocess

from artifacts import atomic, encode, read, lock


SIGNERS = {
    "cn.mianyu.asmr": "012b3dd09dc06aea23e49c8d6b537f1c6407d65c40e4d46675fd3772e4e81a3f",
    "cn.mianyu.asmr.preview": "1264cb97cf8ddd90930f233f7771a8ac73911a7678ffa3c51097bcd7802250e9"
}


def run(*argv):
    proc = subprocess.run(argv, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True)
    return proc.stdout.decode("utf8", "replace")


def inspect(apk, tools):
    win = os.name == "nt"
    java = Path(os.environ["JAVA_HOME"]) / "bin" / ("java.exe" if win else "java")
    signed = run(java, "-Duser.language=en", "-jar", tools / "lib" / "apksigner.jar",
                 "verify", "--min-sdk-version", "26", "--print-certs", apk)
    digests = re.findall(r"certificate SHA-256 digest:\s*([a-f0-9]{64})", signed, re.I)
    meta = run(tools / ("aapt.exe" if win else "aapt"), "dump", "badging", apk)
    match = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", meta)
    if not match or "application-debuggable" in meta:
        raise ValueError("Not a non-debuggable application")
    app, code, version = match.groups()
    if app not in SIGNERS or len(digests) != 1 or digests[0].lower() != SIGNERS[app]:
        raise ValueError("Unexpected package name or signing identity")
    run(tools / ("zipalign.exe" if win else "zipalign"), "-c", "-P", "16", "4", apk)
    return app, int(code), version


MIN_REUSE = 64 * 1024
MAX_ENTRIES = 48
MANIFEST_LIMIT = 16384  # Legacy clients read no more than this.


def reusable_entries(data):
    """Locate stored payloads in the final signed APK, excluding headers, padding and signatures."""
    entries = []
    with ZipFile(BytesIO(data)) as apk:
        used = set()
        for item in apk.infolist():
            name = item.filename
            if (item.compress_type != ZIP_STORED or item.file_size < MIN_REUSE or
                    item.compress_size != item.file_size or item.flag_bits & 1 or
                    not re.fullmatch(r"(assets|res|lib)/[a-zA-Z0-9._/-]{1,144}", name) or
                    any(p in ("", ".", "..") for p in name.split("/"))):
                continue
            if name in used:
                raise ValueError("Duplicate APK payload")
            used.add(name)
            pos = item.header_offset
            if pos < 0 or data[pos:pos+4] != b"PK\x03\x04":
                raise ValueError("Invalid ZIP header")
            count, extra = struct.unpack_from("<HH", data, pos+26)
            start = pos + 30 + count + extra
            end = start + item.file_size
            if (data[pos+30:pos+30+count] != name.encode("ascii") or end > apk.start_dir or
                    struct.unpack_from("<H", data, pos+8)[0] != ZIP_STORED):
                raise ValueError("Invalid APK payload offset")
            digest = hashlib.sha256(memoryview(data)[start:end]).hexdigest()
            entries.append(dict(entry=name, offset=start, size=item.file_size, sha256=digest))
    selected = sorted(entries, key=lambda x: -x["size"])[:MAX_ENTRIES]
    selected.sort(key=lambda x: x["offset"])
    if any(a["offset"]+a["size"] > b["offset"] for a, b in zip(selected, selected[1:])):
        raise ValueError("Overlapping APK payloads")
    return selected


def add_reuse_index(release, data):
    entries = reusable_entries(data)
    while entries:
        candidate = dict(release, reuse=entries)
        if len(encode(candidate)) <= MANIFEST_LIMIT:
            return candidate
        entries.remove(min(entries, key=lambda x: x["size"]))
    if len(encode(release)) > MANIFEST_LIMIT:
        raise ValueError("Manifest exceeds legacy client limit")
    return release


def publish(root, apk, tools, notes):
    if not 0 < apk.stat().st_size <= 268435456 or len(notes) > 1500:
        raise ValueError("Invalid size or release notes")
    with lock(root):
        data = apk.read_bytes()
        fingerprint = hashlib.sha256(data).hexdigest()
        app, code, version = inspect(apk, tools)
        if hashlib.sha256(apk.read_bytes()).hexdigest() != fingerprint:
            raise ValueError("APK changed while being checked")
        path = root / "public" / ("update-" + app + ".json")
        prev = read(path)
        if prev.get("versionCode", 0) > code or (
                prev.get("versionCode") == code and prev.get("sha256") != fingerprint):
            raise ValueError("Increase versionCode before replacing the published application")
        name = f"{app}-{code}-{fingerprint[:12]}.apk"
        release = dict(packageName=app, versionCode=code, versionName=version, file=name,
                       size=len(data), sha256=fingerprint, notes=notes)
        release = add_reuse_index(release, data)
        atomic(path.parent / name, data, public=True)
        atomic(path, encode(release), public=True)
        return release


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("apk", type=Path)
    parser.add_argument("--root", required=True, type=Path)
    parser.add_argument("--build-tools", type=Path)
    parser.add_argument("--notes", default="")
    args = parser.parse_args()
    tools = args.build_tools or Path(os.environ["ANDROID_HOME"]) / "build-tools" / "35.0.0"
    print(encode(publish(args.root, args.apk, tools, args.notes)).decode("utf8"))
