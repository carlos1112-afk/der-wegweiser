# P0-06 Stations-Upload Negativtests

Datum: 2026-12-06  
Commit: b13de6c  
Tester: Antigravity (Code-Audit; kein Live-Firestore-Emulator-Lauf)  
Umgebung: Statische Code-Prüfung (`src/components/ChargingScanner/ScannerModal.tsx`)

## Testfälle

| # | Testfall | Erwartung | Ergebnis | Evidenz (Log/Screenshot) |
|---|---|---|---:|---|
| 1 | Upload ohne photoUrl | Write ok, Feld fehlt | Code ok (`if (photoCaptured)` lässt Feld weg, kein `undefined`) | `ScannerModal.tsx#L108-L110` |
| 2 | photoUrl = leerer String | Write ok, Feld fehlt | Code ok (`""` ist falsy → Feld wird weggelassen) | `ScannerModal.tsx#L108-L110` |
| 3 | photoUrl = ungültige URL (z.B. "foo") | Write abgelehnt / UI-Fehler | nicht geprüft (keine explizite URL-Format-Prüfung im Client sichtbar) | `ScannerModal.tsx#L108-L110` |
| 4 | Upload ohne Auth/Berechtigung | Write abgelehnt | nicht geprüft (Firestore-Emulator-Lauf ausstehend) | — |
| 5 | Firestore-Write schlägt fehl (z.B. Quota) | UI zeigt Fehler, keinen Erfolg | Code ok (`catch` setzt `submitStatus='rejected'` + `submitError`, `return` vor Konfetti) | `ScannerModal.tsx#L112-L122` |

## Beobachtungen

- `photoUrl`-Validierung: Client lässt fehlende/leere `photoUrl` weg (`undefined` wird vermieden); explizite `http(s)://`-URL-Validierung fehlt noch, falls manuelle URLs möglich sind.
- UI-Erfolg erst nach bestätigtem Write: ja (`await onStationAdded(stationPayload)` vor `setSubmitStatus` und Konfetti).
- Undefined-Werte in Firestore: im Code ausgeschlossen; Live-/Emulator-Prüfung steht noch aus.

## Ergebnis

- Bestanden: teilweise (Code-Pfad ok; Live-/Emulator-Negativtests 3–5 noch offen)
- Blocker: Firestore-Emulator-Lauf für Fälle 3–5 nachholen.
