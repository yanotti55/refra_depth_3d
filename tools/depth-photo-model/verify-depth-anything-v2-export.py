#!/usr/bin/env python3
"""Check source-versus-ONNX numerical agreement at required input geometries."""
import argparse
import hashlib
import json
import subprocess
import sys
from pathlib import Path

import numpy as np

OFFICIAL_SOURCE_REVISION = "a561b849ebae10a6f5ef49e26c83cbbcd36c71bf"
CHECKPOINT_SHA256 = "715fade13be8f229f8a70cc02066f656f2423a59effd0579197bbf57860e1378"
MAX_ABSOLUTE_ERROR = 1e-3
MAX_MEAN_ABSOLUTE_ERROR = 1e-4
INPUT_SIZES = ((518, 518), (686, 518))


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(64 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def source_revision(source_root: Path) -> str:
    return subprocess.check_output(
        ["git", "-C", str(source_root), "rev-parse", "HEAD"], text=True
    ).strip()


def input_tensor(width: int, height: int) -> np.ndarray:
    sample_count = 3 * width * height
    return np.linspace(-1.0, 1.0, sample_count, dtype=np.float32).reshape(1, 3, height, width)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source-root", type=Path, required=True)
    parser.add_argument("--checkpoint", type=Path, required=True)
    parser.add_argument("--onnx", type=Path, required=True)
    parser.add_argument("--onnx-sha256", required=True)
    parser.add_argument("--report", type=Path, required=True)
    arguments = parser.parse_args()
    if source_revision(arguments.source_root) != OFFICIAL_SOURCE_REVISION:
        raise ValueError("Official source checkout does not match the pinned revision.")
    if sha256(arguments.checkpoint) != CHECKPOINT_SHA256:
        raise ValueError("Checkpoint SHA-256 does not match the recorded artifact.")
    if sha256(arguments.onnx) != arguments.onnx_sha256.lower():
        raise ValueError("ONNX SHA-256 does not match the recorded artifact.")

    sys.path.insert(0, str(arguments.source_root))
    import onnxruntime as ort
    import torch
    from depth_anything_v2.dpt import DepthAnythingV2

    model = DepthAnythingV2(encoder="vits", features=64, out_channels=[48, 96, 192, 384])
    model.load_state_dict(torch.load(arguments.checkpoint, map_location="cpu"))
    model.eval()
    session = ort.InferenceSession(arguments.onnx, providers=["CPUExecutionProvider"])
    results = []
    failures = []
    with torch.no_grad():
        for width, height in INPUT_SIZES:
            tensor = input_tensor(width, height)
            expected = model(torch.from_numpy(tensor)).numpy()
            try:
                actual = session.run(["relative_depth"], {"image": tensor})[0]
            except Exception as error:
                message = f"{width}x{height}: ONNX Runtime execution failed: {error}"
                failures.append(message)
                results.append({
                    "width": width,
                    "height": height,
                    "error": str(error),
                })
                continue
            difference = np.abs(expected - actual)
            maximum = float(difference.max())
            mean = float(difference.mean())
            value_range = float(expected.max() - expected.min())
            relative_maximum = maximum / value_range if value_range > 0 else float("inf")
            if maximum > MAX_ABSOLUTE_ERROR or mean > MAX_MEAN_ABSOLUTE_ERROR:
                failures.append(f"{width}x{height}: max={maximum}, mean={mean}")
            results.append({
                "width": width,
                "height": height,
                "maxAbsoluteError": maximum,
                "meanAbsoluteError": mean,
                "sourceValueRange": value_range,
                "maxRelativeToSourceRange": relative_maximum,
            })
    arguments.report.parent.mkdir(parents=True, exist_ok=True)
    arguments.report.write_text(json.dumps({
        "sourceRevision": OFFICIAL_SOURCE_REVISION,
        "checkpointSha256": CHECKPOINT_SHA256,
        "onnxSha256": arguments.onnx_sha256.lower(),
        "limits": {"maxAbsoluteError": MAX_ABSOLUTE_ERROR, "maxMeanAbsoluteError": MAX_MEAN_ABSOLUTE_ERROR},
        "accepted": not failures,
        "failures": failures,
        "results": results,
    }, indent=2) + "\n", encoding="utf-8")
    if failures:
        raise AssertionError("ONNX mismatch: " + "; ".join(failures))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
