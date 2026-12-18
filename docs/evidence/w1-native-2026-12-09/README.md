# Evidence — Welle 1 Native Gerüst (2026-12-09 Europe/Berlin)

## Befehle & Ergebnisse

| Check | Befehl / Ort | Ergebnis |
|---|---|---|
| KMP + Ledger/Validation Tests | `cd native && ./gradlew :shared:jvmTest` | 7 tests, 0 fail (4 RouteValidation + 3 Ledger) |
| Server Health Tests | `./gradlew :server:test` | 2 tests, 0 fail |
| Android APK | `./gradlew :androidApp:assembleDebug` | SUCCESS, `androidApp-debug.apk` ~9.5 MB |
| APK SHA-256 | `apk.sha256` | `96d0d488c82e4229cedd33257fbd0dfbbb0073a7bb25c89b5411b856670c1f7a` |
| PostGIS | `docker compose -f native/docker-compose.yml up -d` | healthy, `PostGIS 3.4` |
| Server + DB | `PORT=18080 DATABASE_URL=… ./gradlew :server:run` + `curl /health` | `status=ok`, `database.status=up`, postgis 3.4 |
| Emulator Start | AVD `Wegweiser_API34` (API 34 google_apis x86_64) | `sys.boot_completed=1` |
| Install + Launch | `adb install -r …apk` ; `am start …MainActivity` | Success; `topResumedActivity=…MainActivity` |
| Screenshot | `shell-screenshot.png` | 1080×2400 PNG, Compose Shell sichtbar |
| FATAL logcat | `adb logcat` | keine FATAL EXCEPTION für App-Prozess |

## Toolchain

- JDK: Temurin 21 (`~/.local/jdk/temurin-21`) — System OpenJDK 27 bewusst **nicht** für AGP
- Android SDK: `~/Android/Sdk`
- Gradle Wrapper: 8.14.3 (aus Legacy-android kopiert)

## Rückroll

- Code: `native/` löschen / git revert
- DB: `docker compose -f native/docker-compose.yml down -v`
- AVD: `avdmanager delete avd -n Wegweiser_API34` (optional)
- Emulator beenden: `adb emu kill` / qemu stoppen

## Bewusst offen (nicht W1-fertig behaupten)

- Echte Karte/GPS/Permissions
- Valhalla/BRouter-Adapter (Welle 2)
- Firebase-Adapter-Implementierung
- iOS
- Production-Secrets/Provider
