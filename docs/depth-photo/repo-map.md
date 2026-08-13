# Depth Photo repository map

Snapshot: upstream `7c972483 fix: keep RAW develop navigation enum` was cloned
on 2026-08-04. The active prototype adds the depth-photo source tree described
below. Operational records are local-only in `logs/depth-photo/`; the checked-in
design documentation remains in `docs/depth-photo/`.

## Application architecture

- Android application module: `app`; Kotlin/Jetpack Compose, minSdk 29,
  compile/target SDK 37. Product dimensions are ABI (`universal`, device ABIs)
  and ML (`WithML`, `NoML`); build types are `debug`, `release`, `staging`, and
  `gplay`.
- DI is Hilt. `GalleryApp` is `@HiltAndroidApp` and provides a Hilt-backed
  WorkManager configuration. `injection/AppModule.kt` binds repositories and
  platform services.
- Persistent background work uses WorkManager, including unique work scheduled
  from `GalleryApp`; depth generation should use that path rather than a
  composable-owned job.
- Depth-photo Preview inference uses ONNX Runtime with a separately pinned,
  hash-verified artifact. Debug and local WithML test APKs package the generated
  asset; NoML Release does not.

## Media and viewer path

- Navigation and app composition begin in
  `feature_node/presentation/main/MainActivity.kt`; screen route definitions
  are in `feature_node/presentation/util/Screen.kt`. The depth-photo route adds
  a unique `viewerSession` for every entry so a detached native Surface is not
  restored on a later viewer entry.
- The image detail screen is
  `feature_node/presentation/mediaview/MediaViewScreen.kt`, coordinated by
  `MediaViewViewModel.kt`. Image rendering components live below
  `components/media/`, notably `MediaPreviewComponent.kt` and
  `ZoomablePagerImage.kt`; cutout overlays already coexist here.
- Local media queries are implemented in
  `feature_node/data/data_source/mediastore/`; MediaStore-facing repository
  behavior is `feature_node/data/repository/MediaRepositoryImpl.kt`.
- Orientation/metadata utilities are in `core/util/ext/ExifInterfaceExt.kt`,
  `core/util/SafeExif.kt`, and presentation EXIF utilities. The future pipeline
  must apply orientation before depth processing.
- Decode support is centralized under `core/decoder/` and `injection/GlideModule.kt`.
  Sketch has an application disk cache (150 MiB) configured in `GalleryApp`.
  A depth-photo package cache must be separate from this eviction-oriented image
  cache and have its own validated cleanup.

## Rendering and test baseline

- Depth-photo source is under `feature_node/depthphoto/`: `pipeline/` owns
  generation/package/cache work, `presentation/DepthPhotoScreen.kt` owns UI
  state, and `renderer/` owns Filament and sensor/touch interaction. Filament
  1.71.6 is integrated; `libs/panoramaviewer` remains separate.
- Unit tests are in `app/src/test/java`; device/instrumentation tests and a
  MediaStore benchmark are in `app/src/androidTest/java`; `baselineprofile/`
  provides macro/baseline-profile infrastructure. No screenshot test task was
  identified from source inspection.
- Gradle wrapper: 9.4.1. Verified representative tasks include
  `assembleUniversalNoMLDebug`, `testUniversalNoMLDebugUnitTest`, and
  `assembleUniversalWithMLRelease`. The latter is a locally signed physical
  device test artifact and requires externally supplied signing environment
  variables. Detailed command output belongs in `logs/depth-photo/baseline.md`.
