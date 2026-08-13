# Depth Photo verification log

## 2026-08-13 — repeated viewer lifecycle fix

- `./gradlew.bat :app:compileUniversalWithMLDebugKotlin --no-daemon --console=plain`: PASS.
- `./gradlew.bat :app:assembleUniversalNoMLDebug --no-daemon --console=plain`: PASS.
- `./gradlew.bat :app:testUniversalWithMLDebugUnitTest --tests 'com.dot.gallery.feature_node.depthphoto.*'`: 69 PASS, 2 pre-existing expectation failures (`LayeredDepthMeshPlannerTest.plansMeshInsideExpandedLayerBounds`, `RelativeRotationControllerTest.relativeYawIsBoundedAndDoesNotUseEulerSubtraction`).
- Emulator: `Codex_Pixel_8_API_35`; five consecutive prototype entry/back cycles produced non-black captures.
- The production navigation path additionally closes the session synchronously before `popBackStack`, which the standalone prototype activity does not model.
