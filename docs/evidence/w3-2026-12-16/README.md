# Welle 3 Acceptance Evidence — 2026-12-16

## Ergebnis

**Status: teilweise erreicht.** AVD booted, the known APK was installed, `MainActivity` is observed resumed in `dumpsys`, and the location FGS was started in the emulator and observed foreground with its notification. This is emulator smoke evidence only; it does **not** satisfy Welle 3's real-device, handlebar, screen-off, airplane-mode, BLE-hardware, or voice acceptance gate. No Alma plan block was changed.

## APK and emulator

- APK: `native/androidApp/build/outputs/apk/debug/androidApp-debug.apk`
- SHA-256 observed: `ef763d37044e635ef235e6d9cb8dc9235beb2f237d2f2d9be87552db67509ff` (matches supplied hash)
- Emulator: `sdk_gphone64_x86_64`, Android 17 / API 37, x86_64; `sys.boot_completed=1`
- Image: installed `android-37.0/google_apis_playstore/x86_64`
- `emulator -list-avds` and `adb devices -l` initially showed no configured AVD/device. KVM check succeeded (`KVM ... installed and usable`).

## Commands and outcomes

Environment used:

```sh
export ANDROID_HOME=/mnt/artix/home/carlos/Android/Sdk
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export JAVA_HOME=/home/first199/.local/jdk/temurin-21
```

AVD launch command (temporary AVD config was created under this evidence directory and removed after testing):

```sh
emulator -avd w3_native_api37 -no-window -no-audio -no-snapshot \
  -gpu swiftshader_indirect -port 5554
```

- First attempt put the temporary AVD under `/tmp` and failed exactly: `FATAL | Not enough space to create userdata partition. Available: 6741.81 MB at /tmp/wegweiser_w3_api37.avd, need 7372.80 MB.` The AVD was relocated to the workspace filesystem; retry booted and `sys.boot_completed=1`.
- `adb install -r native/androidApp/build/outputs/apk/debug/androidApp-debug.apk` → `Success`.
- `adb shell am start -n de.wegweiser.app.debug/de.wegweiser.app.MainActivity` → started; `activity-dumpsys.txt` has `topResumedActivity=...de.wegweiser.app.MainActivity` and `ResumedActivity`.
- To exercise the non-exported FGS, emulator-only runtime permissions for coarse location, fine location, and notifications were granted with `pm grant`. A direct shell `am start-foreground-service` was rejected because the service is non-exported; starting via `run-as de.wegweiser.app.debug /system/bin/am start-foreground-service --user 0 -n de.wegweiser.app.debug/de.wegweiser.app.device.NavigationForegroundService` succeeded. `fgs-services-dumpsys.txt` records `startForegroundCount=1`, `isForeground=true`, `foregroundId=4211`, and location type `0x00000008`.
- `notification-dumpsys-noredact.txt` shows the actual FGS notification title `Der Wegweiser – Navigation` and text `Warte auf Standort` (not a tracking claim).
- No `adb emu geo fix` was run. Important caveat: after requesting location, the emulator reported its own default virtual coordinate (`39.237255,-123.150032`, satellites=0); this is **not real GPS evidence** and is not reported as a product metric. The notification still read `Warte auf Standort`. Do not infer physical GPS behavior from this emulator state.
- `mainactivity.png` is an actual emulator screenshot after launch; it shows the native shell and the explicit map/GPS placeholder, not Welle 3 UI functionality.

## Welle-3 evidence and gaps

- **FGS:** emulator-only runtime start and foreground-service dumpsys evidence captured. No real device, screen-off, background, revocation, ride-end, or field-location test. The notification observation is only from this emulator session.
- **BLE:** source-level observation only (`component-source-observations.txt`, `AndroidBlePort.kt`). Scan/classification code exists; `readSupportedMetrics()` deliberately returns `null` pending real GATT reads. No BLE peripheral scan/connection, parser, or measured bike metrics were tested.
- **Speech foundation:** source-level observation only (`AndroidSpeechPort.kt`) for system TTS, SpeechRecognizer, and audio focus. It was not invoked on-device; recognition/TTS availability and audio behavior are unverified. No Wake-Word implementation was found in the Android source search.
- No Android `test` or `androidTest` source tree was found for these ports. The screenshot's UI still says “Native Shell · Welle 1” and “MAP PLACEHOLDER”.
- No code changes and no APK rebuild were made; nothing outside `docs/evidence/w3-2026-12-16/` was modified by this task. No commit was made.

## Evidence files

- `device-info.txt` — emulator identity, boot state, adb listing
- `install-launch.log`, `activity-dumpsys.txt`, `mainactivity.png` — APK hash/install/launch and actual resumed activity/screenshot
- `fgs-start.log`, `fgs-start-app-uid.log`, `fgs-services-dumpsys.txt` — attempted and successful FGS start, runtime service state
- `notification-dumpsys-noredact.txt`, `location-dumpsys-after-fgs.txt`, `runtime-summary.txt` — actual notification text and emulator location caveat
- `component-source-observations.txt` — BLE/Speech/manifest source observations, explicitly not runtime evidence
- `emulator-start.log`, `emulator-start-retry.log` — first AVD space failure and successful retry startup log

No screenshot was fabricated. The failed `/tmp` launch is retained as a log alongside the successful boot evidence.
