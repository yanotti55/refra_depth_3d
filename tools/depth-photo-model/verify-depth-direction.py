#!/usr/bin/env python3
"""Measure candidate raw-depth direction against a local visual reference only."""
import argparse
import hashlib
import json
import subprocess
import sys
from pathlib import Path

import cv2
import numpy as np

SOURCE_REVISION = "a561b849ebae10a6f5ef49e26c83cbbcd36c71bf"
CHECKPOINT_SHA256 = "715fade13be8f229f8a70cc02066f656f2423a59effd0579197bbf57860e1378"


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(64 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def revision(root: Path) -> str:
    return subprocess.check_output(["git", "-C", str(root), "rev-parse", "HEAD"], text=True).strip()


def pearson(left: np.ndarray, right: np.ndarray) -> float:
    left = left.astype(np.float64).ravel()
    right = right.astype(np.float64).ravel()
    return float(np.corrcoef(left, right)[0, 1])


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source-root", type=Path, required=True)
    parser.add_argument("--checkpoint", type=Path, required=True)
    parser.add_argument("--image", type=Path, required=True)
    parser.add_argument("--visual-depth", type=Path, required=True)
    parser.add_argument("--report", type=Path, required=True)
    arguments = parser.parse_args()
    if revision(arguments.source_root) != SOURCE_REVISION or sha256(arguments.checkpoint) != CHECKPOINT_SHA256:
        raise ValueError("Pinned source or checkpoint verification failed.")
    image = cv2.imread(str(arguments.image))
    reference = cv2.imread(str(arguments.visual_depth), cv2.IMREAD_GRAYSCALE)
    if image is None or reference is None:
        raise ValueError("Input image or visual-depth reference could not be decoded.")

    sys.path.insert(0, str(arguments.source_root))
    import torch
    from depth_anything_v2.dpt import DepthAnythingV2

    model = DepthAnythingV2(encoder="vits", features=64, out_channels=[48, 96, 192, 384])
    model.load_state_dict(torch.load(arguments.checkpoint, map_location="cpu"))
    model.eval()
    with torch.no_grad():
        raw = model.infer_image(image, 518)
    reference = cv2.resize(reference, (raw.shape[1], raw.shape[0]), interpolation=cv2.INTER_CUBIC)
    correlation = pearson(raw, reference)
    arguments.report.parent.mkdir(parents=True, exist_ok=True)
    arguments.report.write_text(json.dumps({
        "sourceRevision": SOURCE_REVISION,
        "checkpointSha256": CHECKPOINT_SHA256,
        "inputSize": [int(raw.shape[1]), int(raw.shape[0])],
        "rawToWhiteNearPearson": correlation,
        "suggestedDirection": "LARGER_IS_NEARER" if correlation > 0 else "LARGER_IS_FARTHER",
        "warning": "Visual depth is a direction-review reference, not pixel ground truth.",
    }, indent=2) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
