# M1 Android Kaltstart-Abnahme

Datum: 2026-12-06  
Commit: 6503a67  
Tester:  
Gerät/Emulator: (Modell / API-Level)  
Android-Version:  
Build-Typ: Debug / Release  
App-ID / Version:  
Node/npm: siehe `docs/evidence/baseline/`

## Vorbereitung

- [ ] `adb devices` zeigt Gerät/Emulator
- [ ] `adb logcat -c` ausgeführt (Logbuffer geleert)
- [ ] Flugmodus-Test vorbereitet
- [ ] logcat-Mitschnitt gestartet: `adb logcat | tee docs/evidence/m1/android-start.log`

## 5 Kaltstarts

| Start | Splash sichtbar | Hauptmenü erreicht | 2D-Karte geladen | Burger-Menü öffnet | Crash? | Stacktrace / Anmerkung |
|---:|---|---|---|---|---|---|
| 1 |  |  |  |  |  |  |
| 2 |  |  |  |  |  |  |
| 3 |  |  |  |  |  |  |
| 4 |  |  |  |  |  |  |
| 5 |  |  |  |  |  |  |

## Feature-Status-Sichtbarkeit (P0-11 Klicktest)

| Einstieg | Erwartet | Ist | Reaktion |
|---|---|---|---|
| Route planen | `(Demo)` |  |  |
| Lade-Lounge | `(Beta)` |  |  |
| Premium-Routing | disabled (unsichtbar/gesperrt) |  |  |
| 3D-Karte | disabled |  |  |

## Offline-Verhalten (P0-09 Live-Test)

| Aktion | Erwartet | Ist | Console-Exceptions |
|---|---|---|---|
| Flugmodus + Route planen | klare Meldung, kein Crash |  |  |
| Flugmodus + Karte | Fallback/Fehler, kein Crash |  |  |
| Flugmodus + ElevationRibbon | `—` / „keine Daten", keine Fake-Werte |  |  |

## Premium-Gate (P0-10 Live-Test)

- [ ] 3D ohne Login → deaktiviert / Meldung
- [ ] 3D ohne Premium → deaktiviert / Meldung
- [ ] Kein Token-Leak in Network-Tab / Logs

## Ergebnis

- **Bestanden:** nicht geprüft
- **Blocker:**
- **Commits mit Fixes (falls nötig):**
