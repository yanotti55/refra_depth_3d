# Depth-photo model tools

`export-depth-anything-v2.py` is the accepted initial export path for the Depth
Anything V2 Small candidate. It intentionally does not download or install a model.

## Preconditions

- Clone the official source at `a561b849ebae10a6f5ef49e26c83cbbcd36c71bf`.
- Obtain `depth_anything_v2_vits.pth` only from the official Hugging Face model
  repository at revision `03876f8651c73a60fe4c2c48294e09fcb6838fcf`.
- Independently record the checkpoint byte size and SHA-256 before export.
- Use a clean Python environment with the pinned source's `requirements.txt`
  plus ONNX export support. Do not place environments, checkpoints, or exports
  in Git.

## Export

```powershell
python tools/depth-photo-model/export-depth-anything-v2.py `
  --source-root C:\path\to\Depth-Anything-V2 `
  --checkpoint C:\secure-staging\depth_anything_v2_vits.pth `
  --checkpoint-sha256 <recorded-checkpoint-sha256> `
  --output C:\secure-staging\depth_anything_v2_vits.onnx
```

The script rejects a non-pinned source checkout and an unchecked checkpoint. It
uses PyTorch's symbolic (`dynamo`) exporter with dynamic height/width ranges and
writes `<output>.provenance.json`; it rejects and removes an artifact whose
ONNX input metadata is still static. Review the sidecar before creating a
`ModelArtifactSpec` and using `ModelArtifactVerifier.installAtomically` in a
future Android adapter. Export equivalence and Android CPU/R8/device tests are
still mandatory before a release artifact is accepted.

For a controlled exporter comparison, pass `--exporter legacy`. It uses the
same pinned-source and checkpoint checks plus ONNX dynamic axes; it is an
experimental path and remains subject to the same runtime-equivalence gate.

## Export equivalence

Use the same isolated environment with `onnxruntime` installed:

```powershell
python tools/depth-photo-model/verify-depth-anything-v2-export.py `
  --source-root C:\path\to\Depth-Anything-V2 `
  --checkpoint C:\secure-staging\depth_anything_v2_vits.pth `
  --onnx C:\secure-staging\depth_anything_v2_vits.onnx `
  --onnx-sha256 <recorded-onnx-sha256> `
  --report C:\secure-staging\depth_anything_v2_vits.equivalence.json
```

It checks source/ONNX output at the 518 × 518 export size and the 686 × 518
landscape input required by the local reference fixture. Both model hashes and
the source revision are checked before inference. The current limits are
maximum absolute error ≤ 0.001 and mean absolute error ≤ 0.0001.

At the currently pinned source and PyTorch exporter, the symbolic export still
specializes both spatial axes to 518. This is a documented failure, so there is
no eligible ONNX artifact yet. Do not replace the source preprocessing with a
distorting square resize merely to bypass this gate.

The current exporter produces no eligible artifact: the initial candidate had
static axes, while the scale-factor-preserving candidate exposes symbolic input
axes but fails the required landscape input with a fixed positional-token
length. The verifier writes runtime failures to its JSON report, not only
numeric mismatches. Do not use square distortion to bypass this gate.

## Output direction review

`verify-depth-direction.py` runs the pinned PyTorch source model against an RGB
fixture and compares raw output with a visual reference whose white values are
reviewed as nearer. It emits Pearson correlation and a suggested direction;
this is a review signal, not pixel-level ground truth.

## Symbolic export diagnosis

`compare-symbolic-patch.py` compares original PyTorch output with the export-only
symbolic patch at 686 × 518. Run it before changing equivalence thresholds: it
separates patch-induced error from ONNX Runtime conversion error.

`patch-depth-anything-v2-positional-resize.py` is a diagnostic-only experiment
that replaces the positional bicubic Resize scale constant with values derived
from the ONNX input shape. It demonstrated that the current exporter also
specializes downstream Transformer reshapes, so its output is not eligible for
integration.
