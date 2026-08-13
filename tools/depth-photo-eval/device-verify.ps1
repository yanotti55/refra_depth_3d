param(
    [string]$SharedToolsRoot = 'C:\dev\android-emulator-tools',
    [string]$ArtifactDirectory = (Join-Path $PSScriptRoot '..\..\artifacts\depth-photo-eval\device-prototype'),
    [string]$FixtureRoot = 'C:\dev\refra_depth_3d_design_2',
    [int]$LaunchWaitSeconds = 8,
    [switch]$BuildAndInstall,
    [switch]$SkipSweep,
    [switch]$SweepOnly
)
$ErrorActionPreference = 'Stop'
$shared = (Resolve-Path $SharedToolsRoot).Path
Import-Module "$shared\AndroidTools.psm1" -Force
Initialize-AndroidEnvironment
$fixtureFiles = @('image.jpg', 'image_depth.jpg', 'result.gif') | ForEach-Object { Join-Path $FixtureRoot $_ }
foreach ($file in $fixtureFiles) { if (-not (Test-Path -LiteralPath $file)) { throw "Fixture is missing: $file" } }
if ($BuildAndInstall) {
    & "$shared\build-install-run.ps1" -ProjectRoot (Resolve-Path "$PSScriptRoot\..\..").Path -GradleTask ':app:assembleUniversalNoMLDebug' -PackageName 'com.dot.gallery.debug' -IntentAction 'com.dot.gallery.action.DEPTH_PHOTO_PROTOTYPE'
}
if ($SweepOnly) {
    if ($BuildAndInstall) { throw 'SweepOnly requires a previously installed fixture APK and transferred fixtures.' }
    Invoke-Adb -Arguments @('shell', 'am', 'force-stop', 'com.dot.gallery.debug')
    Invoke-Adb -Arguments @('shell', 'am', 'start', '-a', 'com.dot.gallery.action.DEPTH_PHOTO_PROTOTYPE')
    Start-Sleep -Seconds $LaunchWaitSeconds
} else {
    Invoke-Adb -Arguments @('shell', 'run-as', 'com.dot.gallery.debug', 'mkdir', '-p', 'files/depth-photo-fixtures')
    foreach ($file in $fixtureFiles) {
        $adb = Get-AdbPath
        $name = [System.IO.Path]::GetFileName($file)
        & cmd.exe /c "`"$adb`" exec-in run-as com.dot.gallery.debug sh -c `"cat > files/depth-photo-fixtures/$name`" < `"$file`""
        if ($LASTEXITCODE -ne 0) { throw "Fixture transfer failed: $file" }
    }
    Invoke-Adb -Arguments @('shell', 'am', 'force-stop', 'com.dot.gallery.debug')
    Invoke-Adb -Arguments @('shell', 'am', 'start', '-a', 'com.dot.gallery.action.DEPTH_PHOTO_PROTOTYPE')
    Start-Sleep -Seconds $LaunchWaitSeconds
    $centerDirectory = Join-Path $ArtifactDirectory 'center'
    & "$shared\capture-state.ps1" -OutputDirectory $centerDirectory -PackageName 'com.dot.gallery.debug' -RequireRunningPackage

    # The prototype maps a horizontal swipe to a bounded parallax camera translation.
    # Capture both directions from a newly launched, deterministic center position.
    Invoke-Adb -Arguments @('shell', 'input', 'swipe', '540', '1200', '240', '1200', '250')
    Start-Sleep -Milliseconds 500
    & "$shared\capture-state.ps1" -OutputDirectory (Join-Path $ArtifactDirectory 'left') -PackageName 'com.dot.gallery.debug' -RequireRunningPackage

    Invoke-Adb -Arguments @('shell', 'am', 'force-stop', 'com.dot.gallery.debug')
    Invoke-Adb -Arguments @('shell', 'am', 'start', '-a', 'com.dot.gallery.action.DEPTH_PHOTO_PROTOTYPE')
    Start-Sleep -Seconds $LaunchWaitSeconds
    Invoke-Adb -Arguments @('shell', 'input', 'swipe', '540', '1200', '840', '1200', '250')
    Start-Sleep -Milliseconds 500
    & "$shared\capture-state.ps1" -OutputDirectory (Join-Path $ArtifactDirectory 'right') -PackageName 'com.dot.gallery.debug' -RequireRunningPackage
}

if (-not $SkipSweep) {
    $sweepDirectory = Join-Path $ArtifactDirectory 'sweep'
    New-Item -ItemType Directory -Force -Path $sweepDirectory | Out-Null
    $sweepConfiguration = [ordered]@{
        frameCount = 81
        path = 'center-left-center-right-center'
        maxTranslation = 0.02
        fixture = 'image.jpg + image_depth.jpg'
        referenceMotion = 'result.gif'
        metrics = 'not measured'
    }
    $sweepConfiguration | ConvertTo-Json | Set-Content -Encoding utf8 -Path (Join-Path $sweepDirectory 'config.json')
    $adb = Get-AdbPath
    for ($frame = 0; $frame -lt 81; $frame++) {
        $translation = if ($frame -le 20) {
            -0.02 * $frame / 20
        } elseif ($frame -le 40) {
            -0.02 + 0.02 * ($frame - 20) / 20
        } elseif ($frame -le 60) {
            0.02 * ($frame - 40) / 20
        } else {
            0.02 - 0.02 * ($frame - 60) / 20
        }
        # Update only the already-running debug fixture. This avoids a window
        # transition or process restart for every deterministic sweep frame.
        Invoke-Adb -Arguments @('shell', 'am', 'broadcast', '-a', 'com.dot.gallery.action.DEPTH_PHOTO_SET_SWEEP_POSE', '-p', 'com.dot.gallery.debug', '--ef', 'depth_photo_translation_x', $translation.ToString([Globalization.CultureInfo]::InvariantCulture)) | Out-Null
        Start-Sleep -Milliseconds 120
        $framePath = Join-Path $sweepDirectory ('frame-{0:D2}.png' -f $frame)
        & cmd.exe /c "`"$adb`" exec-out screencap -p > `"$framePath`""
        if ($LASTEXITCODE -ne 0) { throw "Sweep screenshot failed for frame $frame" }
    }
}
Invoke-Adb -Arguments @('shell', 'run-as', 'com.dot.gallery.debug', 'ls', '-l', 'files/depth-photo-fixtures') |
    Set-Content -Encoding utf8 -Path (Join-Path $ArtifactDirectory 'device-fixtures.txt')
