"""Verify a signed APK and stage an atomic update. Run on the build host, never copy signing keys."""
import argparse
import hashlib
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
