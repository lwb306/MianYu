"""Publish immutable files before exposing their release manifest."""
import json
import os
import tempfile
from contextlib import contextmanager
from pathlib import Path


def encode(data):
    return (json.dumps(data, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf8")


def atomic(path, data, public=False):
    path.parent.mkdir(exist_ok=True, parents=True)
    fd, temp = tempfile.mkstemp(dir=path.parent, prefix=".tmp-")
    try:
        with os.fdopen(fd, "wb") as stream:
            stream.write(data)
            stream.flush()
            os.fsync(stream.fileno())
        os.chmod(temp, 0o644 if public else 0o600)
        os.replace(temp, path)
    finally:
        Path(temp).unlink(missing_ok=True)


def read(path):
    try:
        return json.loads(path.read_text("utf8"))
    except FileNotFoundError:
        return {}


@contextmanager
def lock(root):
    (root / "state").mkdir(exist_ok=True, parents=True)
    with (root / "state" / "publish.lock").open("a+b") as file:
        if os.name == "nt":
            import msvcrt
            file.seek(0)
            msvcrt.locking(file.fileno(), msvcrt.LK_NBLCK, 1)
        else:
            import fcntl
            fcntl.flock(file, fcntl.LOCK_EX | fcntl.LOCK_NB)
        yield


