"""Package the pinned JA -> ZH Marian checkpoint for MianYu. See TRANSLATION.md."""
import argparse
import hashlib
import json
import struct
from pathlib import Path

import numpy as np
import torch


DIGESTS = {
    "pytorch_model.bin": "9378b7a9f8b727fb6c501a6e6772c4634d73d8b529c5d4397689a1f7a1fed9f7",
    "config.json": "84bd79faf353cf3233c42ed718f41060afe1ad5e2087488724c023577b7b6b31",
    "vocab.json": "c85719669d5888c2ff300bf97c33168bc2e9e1821bbf1fa52f912eea07e69e58",
}


def verify(folder):
    for name, expected in DIGESTS.items():
        with (folder / name).open("rb") as f:
            if hashlib.file_digest(f, "sha256").hexdigest() != expected:
                raise ValueError("Unexpected source file " + name)


def export(folder, target):
    verify(folder)
    weights = torch.load(folder / "pytorch_model.bin", map_location="cpu", weights_only=True)
    vocab = json.loads((folder / "vocab.json").read_bytes())
    pieces = sorted(vocab, key=vocab.get)
    if len(vocab) != 65001 or [vocab[k] for k in pieces] != list(range(65001)):
        raise ValueError("Incorrect vocabulary")
    if any("\n" in s or "\r" in s for s in pieces):
        raise ValueError("Unexpected vocabulary line break")
    target.mkdir(parents=True, exist_ok=True)
    (target / "ja_zh.vocab").write_bytes(("\n".join(pieces) + "\n").encode("utf-8"))
    table = weights["model.shared.weight"]
    if not all(torch.equal(weights[name], table) for name in
               ["lm_head.weight", "model.encoder.embed_tokens.weight", "model.decoder.embed_tokens.weight"]):
        raise ValueError("Expected tied embeddings")

    path = target / "ja_zh.mym"
    with path.open("wb") as dest:
        dest.write(struct.pack("<8sIIII", b"MYJAZH01", 65001, 512, 2048, 6))

        def floats(x):
            a = np.asarray(x, dtype="<f4")
            if not np.isfinite(a).all():
                raise ValueError("Invalid value")
            dest.write(a.tobytes())

        def matrix(name, rows, columns):
            a = weights[name].numpy()
            if a.shape != (rows, columns):
                raise ValueError(name)
            scale = np.maximum(np.max(np.abs(a), axis=1), 1e-10) / np.float32(127)
            floats(scale)
            for i in range(0, rows, 512):
                data = np.rint(a[i:i+512] / scale[i:i+512, None])
                dest.write(np.clip(data, -127, 127).astype(np.int8).tobytes())

        def linear(key, rows=512, columns=512):
            matrix(key + ".weight", rows, columns)
            floats(weights[key + ".bias"])

        def norm(key):
            floats(weights[key + ".weight"])
            floats(weights[key + ".bias"])

        matrix("model.shared.weight", 65001, 512)
        floats(weights["final_logits_bias"])
        for component in ("encoder", "decoder"):
            for layer in range(6):
                base = f"model.{component}.layers.{layer}."
                for name in ("self_attn", "encoder_attn"):
                    if name == "encoder_attn" and component == "encoder":
                        continue
                    for part in ("q_proj", "k_proj", "v_proj", "out_proj"):
                        linear(base + name + "." + part)
                    norm(base + name + "_layer_norm")
                linear(base + "fc1", 2048, 512)
                linear(base + "fc2", 512, 2048)
                norm(base + "final_layer_norm")
    for asset in ("ja_zh.mym", "ja_zh.vocab"):
        f = target / asset
        print(asset, f.stat().st_size, hashlib.sha256(f.read_bytes()).hexdigest())


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("checkpoint", type=Path)
    parser.add_argument("assets", type=Path)
    args = parser.parse_args()
    export(args.checkpoint, args.assets)
