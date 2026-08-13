#!/usr/bin/env python3
"""Export the pinned official Depth Anything V2 Small checkpoint to ONNX."""
import argparse
import hashlib
import json
import subprocess
import sys
import types
from pathlib import Path

OFFICIAL_SOURCE_REVISION = "a561b849ebae10a6f5ef49e26c83cbbcd36c71bf"
INPUT_SIZE = 518
OPSET_VERSION = 18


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


def require_dynamic_spatial_input(path: Path) -> None:
    import onnx

    dimensions = path and onnx.load(path).graph.input[0].type.tensor_type.shape.dim
    if len(dimensions) != 4 or not dimensions[2].dim_param or not dimensions[3].dim_param:
        raise ValueError("Export did not retain dynamic height and width; rejecting static ONNX artifact.")


def enable_symbolic_spatial_export(model, torch) -> None:
    """Remove export-only Python shape coercions from the pinned model implementation."""
    functional = torch.nn.functional

    def interpolate_pos_encoding(self, x, height, width):
        previous_dtype = x.dtype
        pos_embed = self.pos_embed.float()
        class_pos_embed = pos_embed[:, 0]
        patch_pos_embed = pos_embed[:, 1:]
        dimension = x.shape[-1]
        grid_height = height // self.patch_size
        grid_width = width // self.patch_size
        square = int((self.pos_embed.shape[1] - 1) ** 0.5)
        # Preserve the upstream scale-factor path (including its offset), not
        # merely the resulting integer output dimensions.  Bicubic sampling
        # coordinates differ between ``size`` and ``scale_factor`` for a
        # non-square grid, which changes the model output materially.
        scale_height = (grid_height + self.interpolate_offset) / square
        scale_width = (grid_width + self.interpolate_offset) / square
        patch_pos_embed = functional.interpolate(
            patch_pos_embed.reshape(1, square, square, dimension).permute(0, 3, 1, 2),
            scale_factor=(scale_height, scale_width),
            mode="bicubic",
            antialias=self.interpolate_antialias,
        )
        patch_pos_embed = patch_pos_embed.permute(0, 2, 3, 1).reshape(1, -1, dimension)
        return torch.cat((class_pos_embed.unsqueeze(0), patch_pos_embed), dim=1).to(previous_dtype)

    def depth_head_forward(self, out_features, patch_height, patch_width):
        outputs = []
        for index, value in enumerate(out_features):
            value = value[0]
            value = value.permute(0, 2, 1).reshape((value.shape[0], value.shape[-1], patch_height, patch_width))
            outputs.append(self.resize_layers[index](self.projects[index](value)))
        layer_1, layer_2, layer_3, layer_4 = outputs
        layer_1_rn = self.scratch.layer1_rn(layer_1)
        layer_2_rn = self.scratch.layer2_rn(layer_2)
        layer_3_rn = self.scratch.layer3_rn(layer_3)
        layer_4_rn = self.scratch.layer4_rn(layer_4)
        path_4 = self.scratch.refinenet4(layer_4_rn, size=layer_3_rn.shape[2:])
        path_3 = self.scratch.refinenet3(path_4, layer_3_rn, size=layer_2_rn.shape[2:])
        path_2 = self.scratch.refinenet2(path_3, layer_2_rn, size=layer_1_rn.shape[2:])
        path_1 = self.scratch.refinenet1(path_2, layer_1_rn)
        result = self.scratch.output_conv1(path_1)
        result = functional.interpolate(result, size=(patch_height * 14, patch_width * 14), mode="bilinear", align_corners=True)
        return self.scratch.output_conv2(result)

    model.pretrained.interpolate_pos_encoding = types.MethodType(interpolate_pos_encoding, model.pretrained)
    model.depth_head.forward = types.MethodType(depth_head_forward, model.depth_head)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source-root", type=Path, required=True)
    parser.add_argument("--checkpoint", type=Path, required=True)
    parser.add_argument("--checkpoint-sha256", required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--exporter", choices=("dynamo", "legacy"), default="dynamo")
    arguments = parser.parse_args()

    if source_revision(arguments.source_root) != OFFICIAL_SOURCE_REVISION:
        raise ValueError("Official source checkout does not match the pinned revision.")
    if not arguments.checkpoint.is_file():
        raise FileNotFoundError(arguments.checkpoint)
    if sha256(arguments.checkpoint) != arguments.checkpoint_sha256.lower():
        raise ValueError("Checkpoint SHA-256 does not match the supplied verified value.")

    sys.path.insert(0, str(arguments.source_root))
    import torch
    from torch.export import Dim
    from depth_anything_v2.dpt import DepthAnythingV2

    model = DepthAnythingV2(
        encoder="vits", features=64, out_channels=[48, 96, 192, 384]
    )
    model.load_state_dict(torch.load(arguments.checkpoint, map_location="cpu"))
    model.eval()
    enable_symbolic_spatial_export(model, torch)
    arguments.output.parent.mkdir(parents=True, exist_ok=True)
    try:
        common_arguments = {
            "input_names": ["image"],
            "output_names": ["relative_depth"],
            "opset_version": OPSET_VERSION,
        }
        if arguments.exporter == "dynamo":
            torch.onnx.export(
                model,
                torch.zeros(1, 3, INPUT_SIZE, INPUT_SIZE),
                arguments.output,
                dynamic_shapes=({
                    2: Dim("height", min=14, max=2048),
                    3: Dim("width", min=14, max=2048),
                },),
                dynamo=True,
                external_data=False,
                **common_arguments,
            )
        else:
            torch.onnx.export(
                model,
                torch.zeros(1, 3, INPUT_SIZE, INPUT_SIZE),
                arguments.output,
                dynamic_axes={"image": {2: "height", 3: "width"}},
                **common_arguments,
            )
        require_dynamic_spatial_input(arguments.output)
    except BaseException:
        arguments.output.unlink(missing_ok=True)
        arguments.output.with_suffix(arguments.output.suffix + ".provenance.json").unlink(missing_ok=True)
        raise
    provenance = {
        "generator": "tools/depth-photo-model/export-depth-anything-v2.py",
        "exporter": arguments.exporter,
        "officialSourceRevision": OFFICIAL_SOURCE_REVISION,
        "checkpoint": {
            "fileName": arguments.checkpoint.name,
            "byteSize": arguments.checkpoint.stat().st_size,
            "sha256": sha256(arguments.checkpoint),
        },
        "onnx": {
            "fileName": arguments.output.name,
            "byteSize": arguments.output.stat().st_size,
            "sha256": sha256(arguments.output),
            "opset": OPSET_VERSION,
            "input": [1, 3, INPUT_SIZE, INPUT_SIZE],
            "output": "relative_depth",
        },
    }
    arguments.output.with_suffix(arguments.output.suffix + ".provenance.json").write_text(
        json.dumps(provenance, indent=2) + "\n", encoding="utf-8"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
