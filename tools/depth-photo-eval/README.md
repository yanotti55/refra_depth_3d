# Depth Photo evaluation

Generated runs write only to the gitignored directory
`artifacts/depth-photo-eval/<run-id>/`. Each run retains `config.json`,
`manifest.json`, center/left/right PNGs, 81 lossless/intermediate frames,
`sweep.gif`, `metrics.json`, `experiment.json`, and `report.md`.

For Gate 1 device verification, launch the fixed synthetic fixture without
reading user media:

```text
adb shell am start -a com.dot.gallery.action.DEPTH_PHOTO_PROTOTYPE
```

The complete reusable validation loop uses the shared tools in
`C:\dev\android-emulator-tools` and writes only gitignored artifacts:

```powershell
powershell -ExecutionPolicy Bypass -File tools\depth-photo-eval\device-verify.ps1 -BuildAndInstall
```

It builds `UniversalNoMLDebug`, installs it on the running emulator, starts the
fixture, waits for the settled screen, then captures the deterministic
`center`, left-swipe `left`, and right-swipe `right` states. Each directory
contains `screen.png`, `window.xml`, `app-logcat.txt` (when the process is
alive), and `logcat.txt`.

The command also writes `sweep/frame-00.png` through `sweep/frame-80.png`.
Those frames use explicit activity camera-position extras rather than a sensor
or timing-dependent gesture, and follow the same 81-frame center-left-center-
right-center path as `result.gif`. Use `-SkipSweep` only for a quick local
smoke check. `-SweepOnly -LaunchWaitSeconds 3` is provided for constrained
automation runners after a normal fixture-transfer run has installed the APK.

Before launch it transfers the local read-only fixtures `image.jpg`,
`image_depth.jpg`, and the 81-frame expected-motion reference `result.gif` to
the debug app's private files directory. `device-fixtures.txt` records the
resulting device file names and sizes. The JPEG depth fixture is only a visual relative
inverse-depth input (white is near), not model ground truth.

The 81-frame camera path is deterministic and sensor-independent: 0..20
center-to-left, 21..40 left-to-center, 41..60 center-to-right, 61..80
right-to-center. Metrics fields for center-view difference, disocclusion holes,
alpha halos, temporal warp energy, frame P50/P95/P99, and repeated-lifecycle
resource delta will remain absent/`not measured` until a renderer actually
measures them; no placeholder values are treated as results.

Human-readable operational records are kept separately in the gitignored
`logs/depth-photo/` directory. Do not place generated captures or logcat files
in the checked-in `docs/depth-photo/` directory.
