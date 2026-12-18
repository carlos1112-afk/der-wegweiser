# W6 emulator slice 2026-12-16

Befehl: `./gradlew :androidApp:assembleDebug` then `adb -s emulator-5554 install -r` and `uiautomator dump`.
APK sha256: `506448d6154a5d7e7745e06a1f61184ada70648a273bcc93bbaff0d1ecedccfe`
Gerät: emulator-5554, sdk_gphone64_x86_64, density 420.

Rohausgabe:
- `ui-before.xml`: `HUD beeline · idle`. Profil-Button bounds [63,498][277,624] = 126 px = 48 dp bei 420 dpi.
- Nach Tap 170,561: `ui-after-profile.xml` enthält `HUD cockpit · idle`.
- Nach Tap „Navigation starten“ ohne Fix: `ui-ride-no-fix.xml` enthält `HUD cockpit · waiting_for_fix`. Nicht `navigating`.

Was das belegt: Profilwechsel und der Satz „kein navigating ohne Fix“ sind auf diesem Emulator sichtbar. Tap-Höhe der drei Buttons ist 48 dp.

Was es nicht belegt: Lenker, Sonnenlicht, Fahrtwind, Accessibility, physisches Gerät. W6:B1 bleibt in_progress. Nicht submitted.
