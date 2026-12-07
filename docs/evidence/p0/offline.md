# P0-09 Offline/Flugmodus Negativtests

Datum: 2026-12-06  
Commit: b13de6c  
Tester: Antigravity (kein Browser-/Emulator-Flugmodus-Lauf in dieser Session)  
Umgebung: Statische Prüfung; Browser-DevTools / Android-Emulator ausstehend

## Testfälle

| # | Aktion | Erwartung | Ergebnis | Evidenz |
|---|---|---|---:|---|
| 1 | Flugmodus + „Route planen" | Klare Meldung, kein Crash | nicht geprüft | — |
| 2 | Flugmodus + Karte laden | Fallback/Fehler, kein Crash | nicht geprüft | — |
| 3 | Flugmodus + Premium/3D | Deaktiviert/Fallback, kein Crash | nicht geprüft | — |
| 4 | Flugmodus + ElevationRibbon | Keine Fake-Werte, „keine Daten" | nicht geprüft | — |
| 5 | Flugmodus + Lounge-Aktion | Klare Meldung, kein Crash | nicht geprüft | — |

## Beobachtungen

- Ungefangene Exceptions in der Console: nicht geprüft (Browser/Emulator-Lauf erforderlich)
- Fake-Werte trotz Offline: nicht geprüft
- UI-Fallback-Zustände sichtbar: nicht geprüft

## Ergebnis

- Bestanden: nicht geprüft
- Blocker: Manueller Offline-/Flugmodus-Lauf in Chrome DevTools / Android-Emulator erforderlich.
