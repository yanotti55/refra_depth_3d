# Depth Photo decision log

## 2026-08-13 — Register the verified depth model with AI Model Manager

- Decision: model management uses the existing `ModelManager` group mechanism
  with `DEPTH_PHOTO` (`depth_anything_v2_vits.onnx`) stored in
  `files/models/depth_photo/`.
- User behavior: the AI Model Manager shows the 3D Photo Depth model name,
  purpose, pinned source revision and licenses, official source link, installed
  file size, full SHA-256, verification state, and a delete/install action.
- Distribution boundary: the exact pinned artifact has no approved public
  download endpoint. WithML builds restore the hash-pinned bundled copy after a
  user deletes it. NoML builds retain the existing SAF installation path and
  reject every file except the pinned hash; no third-party mirror is used.
- Rationale: this gives the model the same lifecycle controls as the other AI
  features without weakening provenance or license controls.

## 2026-08-13 — Viewer-native resources are session-owned

- Symptom: reopening the cached 3D viewer could leave a permanently black Surface.
- Root cause: Compose disposal, `SurfaceView` native-window detachment, and the Filament frame loop had independent lifetimes. A queued/in-flight frame could outlive the old window, and the old host retained gesture, sensor, and renderer references until AndroidView cleanup.
- Decision: each navigation `viewerSession` owns a new `DepthPhotoSurfaceHost`. System back explicitly closes the session before popping navigation. `AndroidView.onRelease` and view detachment are idempotent fallback close paths.
- Destruction order: stop Choreographer callback; clear pose provider; finish queued GPU work while the window is valid; detach `UiHelper`; clear its callback; destroy renderable resources, SwapChain, layered resources, Renderer, View, Scene, Camera component/entity, and Engine; recycle the package bitmap; clear source references.
- Exception: Filament/filamat process-global initialization remains process-owned. Shutting it down per viewer previously made subsequent renderer creation unsafe.
- Evidence: `:app:compileUniversalWithMLDebugKotlin` passed. Emulator prototype entry/close was repeated five times; all five captures contained rendered output. Artifacts are under `artifacts/depth-photo-eval/lifecycle-final/` (gitignored).
