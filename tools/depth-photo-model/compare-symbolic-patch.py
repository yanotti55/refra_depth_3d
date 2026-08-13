#!/usr/bin/env python3
"""Separate export-patch error from ONNX Runtime error at a landscape shape."""
import argparse
import hashlib
import importlib.util
import json
import subprocess
import sys
from pathlib import Path

import numpy as np

SOURCE_REVISION = "a561b849ebae10a6f5ef49e26c83cbbcd36c71bf"
CHECKPOINT_SHA256 = "715fade13be8f229f8a70cc02066f656f2423a59effd0579197bbf57860e1378"


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(64 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source-root", type=Path, required=True)
    parser.add_argument("--checkpoint", type=Path, required=True)
    parser.add_argument("--export-script", type=Path, required=True)
    parser.add_argument("--report", type=Path, required=True)
    arguments = parser.parse_args()
    revision = subprocess.check_output(["git", "-C", str(arguments.source_root), "rev-parse", "HEAD"], text=True).strip()
    if revision != SOURCE_REVISION or sha256(arguments.checkpoint) != CHECKPOINT_SHA256:
        raise ValueError("Pinned source or checkpoint verification failed.")
    spec = importlib.util.spec_from_file_location("depth_export", arguments.export_script)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    sys.path.insert(0, str(arguments.source_root))
    import torch
    from depth_anything_v2.dpt import DepthAnythingV2

    original = DepthAnythingV2(encoder="vits", features=64, out_channels=[48, 96, 192, 384])
    patched = DepthAnythingV2(encoder="vits", features=64, out_channels=[48, 96, 192, 384])
    weights = torch.load(arguments.checkpoint, map_location="cpu")
    original.load_state_dict(weights)
    patched.load_state_dict(weights)
    original.eval()
    patched.eval()
    module.enable_symbolic_spatial_export(patched, torch)
    tensor = torch.linspace(-1.0, 1.0, 3 * 518 * 686, dtype=torch.float32).reshape(1, 3, 518, 686)
    with torch.no_grad():
        expected = original(tensor).numpy()
        actual = patched(tensor).numpy()
    difference = np.abs(expected - actual)
    value_range = float(expected.max() - expected.min())
    arguments.report.parent.mkdir(parents=True, exist_ok=True)
    arguments.report.write_text(json.dumps({
        "input": [686, 518],
        "maxAbsoluteError": float(difference.max()),
        "meanAbsoluteError": float(difference.mean()),
        "sourceValueRange": value_range,
        "maxRelativeToSourceRange": float(difference.max()) / value_range,
    }, indent=2) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
