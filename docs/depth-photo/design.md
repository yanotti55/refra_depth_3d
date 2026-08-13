# Depth Photo design

## Documentation boundary

This file describes the checked-in prototype. Operational build, model, and
device-verification records are local-only under `logs/depth-photo/`; generated
evaluation captures are local-only under `artifacts/depth-photo-eval/`. Both
locations are ignored by Git. The records are intentionally separated so a
prototype backup contains source and design decisions without workstation logs
or user-media-derived artifacts.

## Gate 5 sensor input

The renderer receives a bounded camera translation from `RotationInputSource`.
Android selects Game Rotation Vector before Rotation Vector, remaps for display
rotation, computes a reference-relative quaternion, and filters on the sensor
thread. A thread-safe buffer is read once per render frame, so sensor delivery
does not drive Compose recomposition. Drag interaction owns the camera pose,
then blends back to sensor pose after release. Motion may be disabled and
devices without either sensor stay touch-operable.

## Scope

This feature is a bounded, single-image 2.5D photo viewer. It does not claim
physical 3D reconstruction. Gate 1 is deliberately package-independent: it
accepts an in-memory RGB image and a synthetic inverse-depth map, and has no ML
or inpainting dependency.

## Stable contract

Future generation emits a versioned Layered Depth Image (LDI) package. Rendering
only consumes the validated package contract and must not know the selected ML
model. Canonical coordinates are EXIF-oriented image coordinates. Depth is
named `inverseDepth`, where larger values are nearer; it is relative, never
meters. RGB is sRGB; alpha and depth are linear; compositing uses premultiplied
alpha.

## Planned modules

The implemented boundary is `feature_node/depthphoto/pipeline` for
renderer-independent generation stages and
`feature_node/depthphoto/renderer` for Android/Filament ownership.
`DepthEstimator`, `DepthRefiner`, `LayerDecomposer`, `BackgroundInpainter`,
`LayerDepthCompleter`, `DepthPhotoRenderer`, and `RotationInputSource` are
replaceable interfaces or adapters there. Gallery integration lives in
`feature_node/depthphoto/presentation` and the existing media viewer routes to
it. Filament resources are explicitly released in reverse dependency order.

## Gate 1 renderer contract

The first renderer input is a fixed RGB bitmap plus a finite synthetic
inverse-depth grid. A regular grid is generated in code and rendered unlit with
bounded X/Y camera translation. Center, left, and right poses are deterministic;
the 81-frame sequence is center-to-left (0..20), left-to-center (21..40),
center-to-right (41..60), and right-to-center (61..80). Evaluation output is
gitignored under `artifacts/depth-photo-eval/<run-id>/` and reserves fields for
the required future metrics without inventing measurements.

## Deferred decisions

Filament is pinned in the Gradle catalog and the runtime material is compiled
through the matching Filamat Android dependency. Preview uses the pinned static
518×518 Depth Anything V2 Small ONNX artifact, validated by byte length and
SHA-256 before installation and inference. The model's operational provenance
and licence/admission notes are local records in `logs/depth-photo/model-card.md`.
This test-distribution integration is not a public-release licence decision.

## Gate 2 pipeline boundary

`pipeline/DepthEstimator.kt` is renderer-independent and accepts only
EXIF-oriented `NormalizedImage` input. It returns raw relative depth plus
optional confidence, while `DepthNormalization` produces bounded canonical
`inverseDepth` separately. The normalizer rejects non-finite and degenerate
model output rather than silently producing an unusable package. Model-specific
resize/export/runtime code remains outside the renderer and is not implemented
until the official artifact is independently verified.

`DepthVisualization` creates deterministic evaluation-only opaque sRGB previews
from that canonical data: inverse depth is white-near and confidence is
white-high. It never substitutes for the linear depth or confidence data used
by package storage and rendering, and rejects values outside the validated
0..1 range.

`DepthQualityMetrics.edgeAlignment` records RGB luminance-edge support weighted
by inverse-depth discontinuities. It reports the score separately from depth
edge energy and returns no score for flat depth, rather than presenting an
uninformative value as a quality result.

`DepthRefiner` is a replaceable stage. `EdgeAwareDepthRefiner` is the Preview
classical fallback: a small joint-bilateral RGB/depth filter that preserves
confidence unchanged and falls back to the original depth when all neighbor
weights are zero. It rejects High and Ultra rather than silently downgrading
them, and is not represented as their refinement path.

`LayerDecomposer` is now the separate adaptive-decomposition boundary.
`DepthLayer` keeps observed-pixel ownership, inverse depth, confidence, bounds,
and explicit z-order before completion. `OcclusionGraph` records only declared
foreground-to-background relationships and rejects cycles; a future decomposer
must resolve a cycle by lowering or removing the least-confident relation before
it constructs this contract.

`PreviewLayerDecomposer` is the initial deterministic implementation. It creates
4-connected regions only where both normalized inverse depth is continuous and
the RGB difference stays below a fixed edge threshold. If there are more than
three regions, it merges the smallest region into the closest adjacent region
using mean depth and mean RGB distance, then emits near-to-far layers with a
chain-shaped acyclic occlusion graph only for meaningfully separated layers. It
rejects High and Ultra explicitly.
This is a Preview-only classical baseline; completion and visual artifacts are
still required before Gate 3 can be claimed.

## Layered-depth package draft

`LayeredDepthManifest` schema v1 records source/model provenance, pipeline
configuration hash, requested profile, EXIF-oriented dimensions and coordinate
convention, normalized inverse-depth convention, layer metadata, camera limits,
asset sizes/hashes, timings, peak memory, and warnings. `LayeredDepthPackageValidator`
accepts only relative paths and validates every declared asset's byte count and
SHA-256 before a renderer or cache consumer can use it. `LayeredDepthCacheKey`
includes the source, model and model hash, every generation-stage version,
schema version, and quality profile. `LayeredDepthPackagePublisher` validates a
`.tmp-` directory and uses same-parent `ATOMIC_MOVE`; it refuses replacement or
non-atomic publication. Its cleanup operation touches only expired canonical
direct-child `.tmp-` packages, never a published package or a path resolving
outside the cache parent.

`LayeredDepthScalarAssetCodec` fixes the initial binary scalar encodings:
normalized inverse depth is little-endian IEEE 754 binary16 (`.r16f`), while
confidence and observed alpha are unsigned normalized 8-bit (`.r8`). The codec
rejects non-finite or out-of-range values, and is separate from opaque sRGB
evaluation previews.

`LayeredDepthScalarPackageStager` writes global depth/confidence plus each
layer's depth, confidence, and observed alpha into a fresh `.tmp-` package and
validates it immediately. Its manifest is marked `SCALAR_ONLY`; the publisher
rejects it until a future RGB/alpha-completion stage produces a `RENDERABLE`
package. This prevents the renderer or cache from mistaking an incomplete scene
for a usable LDI asset.

`BackgroundInpainter` now forms the RGB/depth completion boundary. The initial
`NearestObservedBackgroundInpainter` is a deterministic Preview-only fallback:
it fills each required but unobserved pixel from the nearest observed source,
writes alpha and depth at the same time, clamps generated inverse depth to the
caller-supplied occlusion ceiling, and lowers generated confidence. It is not a
High/Ultra substitute or a claim of learned inpainting quality.

`DisocclusionMaskCalculator` derives required background coverage from the
maximum supported normalized X/Y translation and local foreground/background
inverse-depth separation. The Preview implementation converts this to a
conservative pixel-space expansion with a configurable safety margin. Pixels
whose proposed foreground is not actually nearer request no completion. This
mask is intended as the `requiredMask` input to background completion, rather
than inferring work from holes visible at the center view.

`LayerDepthCompleter` now connects a layer's observed ownership and its
disocclusion requirement to a completion backend. `PreviewLayerDepthCompleter`
unions those masks before invoking `BackgroundInpainter`, producing a completed
RGB/alpha/depth/confidence layer while leaving unrelated pixels transparent. It
rejects High and Ultra explicitly.

`LayeredDepthRenderablePackageFinalizer` replaces per-layer scalar draft assets
with completion-aware depth/confidence, then writes premultiplied sRGB
`color.rgb8` and linear `alpha.r8`. It marks the manifest `RENDERABLE` only
after validator success, allowing atomic publication. `color.rgb8` is an
interim, explicitly named raw package format; a Filament package reader and
KTX2 transcode path remain future work, so this does not yet connect to the
isolated renderer.

`LayeredDepthPackageReader` is the renderer-independent admission boundary for
published packages. It revalidates the manifest and all asset hashes, rejects
`SCALAR_ONLY` drafts, checks exact raw byte layouts for global depth/confidence
and every layer's RGB/alpha/depth/confidence assets, then returns immutable file
references ordered by z-order. A future Filament adapter consumes this reader,
not generation-stage objects.

`LayeredDepthPrototypeAdapter` is the first renderer-side consumer. It reads a
validated package through that reader, composites its premultiplied layers
far-to-near for the center image, decodes global `r16f` inverse depth, and feeds
the existing isolated Gate 1 single-mesh input. `FilamentDepthPhotoRenderer`
owns the resulting bitmap and releases it on replacement/close. This proves the
package boundary without claiming independent layer meshes or full LDI
parallax; those remain the next renderer milestone.

`LayeredDepthMeshPlanner` is the CPU-side preparation for that milestone. It
creates a regular mesh only across each layer's expanded bounds, samples its
depth and alpha, and discards triangles crossing transparent pixels or a
configured depth discontinuity. The resulting independent plans can be uploaded
to separate Filament renderables without coupling the renderer to model output.

`LayeredDepthRawAssetDecoder` centralizes binary16 depth and R8 decoding, while
`LayeredDepthPackageMeshPlanner` bridges a validated package reader result to
far-to-near independent mesh plans. This is the last CPU-only step before
Filament vertex/index/texture allocation, and keeps raw asset interpretation
outside UI code.

`ModelArtifactVerifier` makes source revision, exact byte length, and SHA-256
mandatory before a candidate model can be copied to its final app-visible name.
It verifies both the candidate and the temporary copy, then requires an atomic
rename; it refuses platforms where that rename cannot be guaranteed. Acquisition
and ONNX export remain deliberately outside this helper so no unverified URL or
conversion is silently embedded in app code.

`OnnxModelProvenanceValidator` is the corresponding Android-side admission
gate. An adapter must extract the ONNX graph input shape and supply provenance
before it creates a session; NCHW batch/channel values must be 1/3 and both
spatial axes must be symbolic. This deliberately rejects the currently observed
518 × 518 static candidate.

`DepthAnythingV2SmallCandidate` records selected-source provenance only. Its
artifact hash remains unavailable, so no adapter can turn model output into a
packaged inverse depth until an eligible artifact is verified. Its raw output
direction is recorded as larger-is-nearer from the local visual-reference
review; the reference is not treated as pixel-level ground truth.

The first candidate's exact preprocessing geometry is copied from its pinned
official source: lower-bound, aspect-preserving cubic resize toward 518 with
dimensions constrained to multiples of 14. `tools/depth-photo-model/` contains
the source-revision-checked ONNX export command and writes a provenance sidecar;
the tool does not download or publish a model.

The static-candidate rejection described above is retained as export history.
The checked-in Preview path now accepts one separately hash-pinned static
518×518 artifact through `OnnxDepthAnythingV2PreviewEstimator`; dynamic spatial
dimensions remain mandatory for any future High or Ultra artifact.

## Historical implementation notes (superseded)

The following notes record early gate work. They are retained as development
history; the current implementation status below overrides them where they
conflict.

The project now pins `filament-android` and `filamat-android` 1.71.6, and owns a
Filament material source at `app/src/main/assets/depth-photo/depth_photo_unlit.mat`.
`LayerMeshFactory`, `ParallaxCameraController`, and `FilamentResourceRegistry`
are CPU-testable renderer primitives. The material has not been compiled and no
surface renderer is wired into the media viewer until the matching `matc` tool
and the pre-existing CMake 3.31.6 Android build prerequisite are available.

`DepthPhotoPrototypeSurface` now hosts the Gate 1 renderer in a Compose
`AndroidView` / `SurfaceView`, with bounded touch-drag translation. It remains
an isolated preview and is not exposed from the gallery viewer before the
generation/package contract is ready.

`FilamentLayeredPackageResources` is the native ownership boundary for the
first independent-layer package path. It allocates one entity, grid mesh, RGB8
texture, R8 alpha texture, and material instance per validated layer; resources
are released in reverse order before the engine. `setLayeredDepthLayers` on the
isolated renderer replaces the older compatibility mesh only after package
validation and mesh planning succeeds. The transparent material converts the
raw sRGB-premultiplied package color to Filament's linear-premultiplied input
before blending. Native device rendering and lifecycle verification are still
required; this path is not yet connected to gallery navigation.

The first ONNX Runtime integration is `OnnxDepthAnythingV2PreviewEstimator`.
It accepts only the exact locally installed 518 x 518 Depth Anything V2 Small
artifact and checks the model file's size/hash before session creation. A
letterbox transform preserves the oriented image aspect ratio and maps model
depth back to source coordinates. Because this export is static, the adapter
supports Preview only and rejects High/Ultra; it is not a substitute for the
dynamic ONNX provenance gate for future full-resolution artifacts.

`PreviewDepthPhotoGenerator` now connects the renderer-independent stages:
Preview estimation, robust inverse-depth normalization, refinement, adaptive
decomposition, maximum-view disocclusion masks, RGB/depth completion, scalar
staging, manifest validation, and atomic publication. It checks cancellation
between stages and deletes an unpublished temporary package on failure or
cancellation. It remains an internal generator until persistent scheduling,
cache lookup, and gallery UI integration are added.

`LayeredDepthPackageCache` is the cache read/cleanup boundary. It accepts only
SHA-256 cache keys, opens packages solely through the validating reader, reports
corruption without exposing it to a renderer, and removes only stale direct
`.tmp-` children of its owned cache directory. It does not delete a corrupt
published package automatically, preserving it for diagnosis and safe recovery.

`DepthPhotoGenerationWorkData` is the process-recreation-safe WorkManager
payload boundary. It serializes only a media URI, source fingerprint, cache key,
pipeline hash, and requested quality; malformed persisted data is rejected. Its
unique name deduplicates concurrent Preview requests for the same cache key.

## Product path status

`MediaViewAppBar` exposes the 3D-photo action for images and navigates to
`DepthPhotoScreen` with the encoded MediaStore URI. `DepthPhotoViewModel`
derives a cache request, observes unique WorkManager generation, and renders
only a hash-validated published package. `DepthPhotoLayeredSurface` owns the
Filament lifecycle and receives sensor poses through `RotationInputSource` at
render-frame cadence; touch drag takes priority and blends back to the sensor
after release. A persistent setting disables device motion, while recentering
captures a fresh quaternion reference.

The local pinned ONNX model is an ignored debug-only build input. Debug APK
assembly copies it into generated assets and the runtime validates it before
app-private installation. It is intentionally excluded from release APKs and
from Git until the model's release-admission work is complete. In non-debug
builds the same screen offers a SAF document picker, but rejects every file
except the pinned descriptor and installs the accepted file atomically.

## Current implementation status

`filament-android` and `filamat-android` 1.71.6 are integrated. The active
`FilamentDepthPhotoRenderer` compiles its unlit material at runtime, uploads a
validated center composite and inverse-depth mesh, and owns the Engine, swap
chain, scene, camera, textures, buffers, material, and entities. The gallery
path intentionally uses the continuous compatibility mesh from
`LayeredDepthPrototypeAdapter`; independent per-layer renderables remain a
future quality path.

`PreviewDepthPhotoGenerator` is product-wired through unique WorkManager work:
it performs estimation, normalization, refinement, connected-component layer
decomposition, maximum-view completion, package validation, and atomic cache
publication. `LayeredDepthPackageCache` admits only validated packages and
retains corrupt published packages for diagnosis.

`MediaViewAppBar` exposes the cube-shaped 3D action for still images and opens
`DepthPhotoScreen` with a MediaStore URI. It starts Preview preparation on the
first tap. `DepthPhotoLayeredSurface` owns the renderer and motion source. Each
navigation entry carries a unique viewer session and builds a fresh
`FrameLayout` containing a fresh `SurfaceView`; this prevents a detached native
window from being restored on subsequent 3D entries. Long press recenters the
sensor reference and clears touch displacement.

Debug builds and the local `WithML` test-distribution flavor package the pinned
Preview ONNX asset from an ignored local staging file. The AI Model Manager
registers it as **3D Photo Depth** alongside search, cutout, and face models.
It reports the pinned source revision, code/weight licenses, model file size,
full SHA-256, and verification status. Deleting the group removes only
`files/models/depth_photo/`; selecting Install in a WithML build restores the
same verified bundled asset without contacting an unverified mirror. `NoML
Release` remains model-free; it can install only a user-selected file that
passes the same pinned hash verification. The local WithML Release is for
physical-device testing and does not change the unresolved public-distribution
model licence decision.

Current Preview limits: static 518×518 inference, Preview profile only, up to
three connected-component layers, and bounded 20% camera translation. It is a
limited-view 2.5D effect; independent LDI layer rendering, High/Ultra quality,
and public model admission remain future work.
