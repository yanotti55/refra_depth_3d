#!/usr/bin/env python3
"""Make the pinned export's positional-embedding Resize consume runtime shape."""
import argparse
import hashlib
from pathlib import Path


EXPECTED_POSITIONAL_RESIZE = "node_upsample_bicubic2d"
PATCH_SIZE = 14.0
POSITION_GRID_SIZE = 37.0
INTERPOLATE_OFFSET = 0.1


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(64 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", type=Path, required=True)
    parser.add_argument("--input-sha256", required=True)
    parser.add_argument("--output", type=Path, required=True)
    arguments = parser.parse_args()
    if sha256(arguments.input) != arguments.input_sha256.lower():
        raise ValueError("Input ONNX SHA-256 does not match the supplied verified value.")

    import numpy as np
    import onnx
    from onnx import TensorProto, helper, numpy_helper

    model = onnx.load(arguments.input)
    image = model.graph.input[0].name
    resize_index, resize = next(
        (
            (index, node)
            for index, node in enumerate(model.graph.node)
            if node.name == EXPECTED_POSITIONAL_RESIZE
        ),
        (None, None),
    )
    if resize is None or len(resize.input) != 3 or resize.input[1] != "":
        raise ValueError("Expected positional bicubic Resize shape was not found.")

    prefix = "depth_photo_positional_scale"
    initializers = (
        numpy_helper.from_array(np.array([2, 3], dtype=np.int64), name=f"{prefix}_axes"),
        numpy_helper.from_array(np.array([1.0, 1.0], dtype=np.float32), name=f"{prefix}_leading"),
        numpy_helper.from_array(np.array(PATCH_SIZE, dtype=np.float32), name=f"{prefix}_patch"),
        numpy_helper.from_array(np.array(INTERPOLATE_OFFSET, dtype=np.float32), name=f"{prefix}_offset"),
        numpy_helper.from_array(np.array(POSITION_GRID_SIZE, dtype=np.float32), name=f"{prefix}_grid"),
    )
    existing_names = {value.name for value in model.graph.initializer}
    if existing_names.intersection(value.name for value in initializers):
        raise ValueError("Output already contains positional-resize patch tensors.")
    model.graph.initializer.extend(initializers)

    nodes = (
        helper.make_node("Shape", [image], [f"{prefix}_shape"], name=f"{prefix}_shape"),
        helper.make_node("Gather", [f"{prefix}_shape", f"{prefix}_axes"], [f"{prefix}_spatial_int"], axis=0, name=f"{prefix}_gather"),
        helper.make_node("Cast", [f"{prefix}_spatial_int"], [f"{prefix}_spatial_float"], to=TensorProto.FLOAT, name=f"{prefix}_cast"),
        helper.make_node("Div", [f"{prefix}_spatial_float", f"{prefix}_patch"], [f"{prefix}_grid_input"], name=f"{prefix}_divide_patch"),
        helper.make_node("Add", [f"{prefix}_grid_input", f"{prefix}_offset"], [f"{prefix}_offset_grid"], name=f"{prefix}_add_offset"),
        helper.make_node("Div", [f"{prefix}_offset_grid", f"{prefix}_grid"], [f"{prefix}_spatial_scale"], name=f"{prefix}_divide_grid"),
        helper.make_node("Concat", [f"{prefix}_leading", f"{prefix}_spatial_scale"], [f"{prefix}_scales"], axis=0, name=f"{prefix}_concat"),
    )
    resize.input[2] = f"{prefix}_scales"
    for node in reversed(nodes):
        model.graph.node.insert(resize_index, node)
    onnx.checker.check_model(model)
    arguments.output.parent.mkdir(parents=True, exist_ok=True)
    onnx.save(model, arguments.output)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
