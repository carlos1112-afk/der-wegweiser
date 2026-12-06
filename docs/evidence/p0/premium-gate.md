# P0-10 Premium/3D-Gate Negativtests

Datum: 2026-12-06  
Commit: b13de6c  
Tester: Antigravity (Unit-Tests + statische `rg`-Prüfung; kein Live-Functions-Emulator-Lauf)  
Umgebung: Vitest (`CesiumKeyService.test.ts`, `CesiumPremiumCanvas.test.tsx`) + `rg`

## Testfälle

| # | Testfall | Erwartung | Ergebnis | Evidenz |
|---|---|---|---:|---|
| 1 | issueCesiumIonToken ohne Auth | HttpsError unauthenticated | Unit-Test ok (gemockt); Live-Emulator nicht geprüft | `src/services/CesiumKeyService.test.ts` |
| 2 | issueCesiumIonToken ohne Premium | HttpsError permission-denied | Unit-Test ok (gemockt); Live-Emulator nicht geprüft | `src/services/CesiumKeyService.test.ts` |
| 3 | Token abgelaufen/invalid | UI fällt auf 2D zurück oder Fehler | Unit-Test ok (`network down` / rejection); Live nicht geprüft | `src/components/Map/CesiumPremiumCanvas.test.tsx` |
| 4 | 3D-Karten-Aufruf ohne Token | 3D wird nicht geladen, 2D aktiv | `maps3d` in `src/config/features.ts` auf `disabled` (fail-closed) | `src/config/features.ts` |
| 5 | Statischer Cesium-Key im Client | Darf nicht vorhanden sein (rg-Prüfung) | Bestanden: kein hartcodierter Key in `src/` | `rg -n -i "cesium.*key\|ion.*token" src` |

## Beobachtungen

- Fail-closed umgesetzt: ja (`maps3d` ist `disabled`; `CesiumKeyService.ts` nutzt `httpsCallable('issueCesiumIonToken')`)
- Token-Leak im Client-Bundle: nein (nur `VITE_CESIUM_ION_TOKEN` als Dev-Env-Fallback)
- Fallback auf 2D funktioniert: im Unit-Test geprüft, Live-Gerätetest ausstehend

## Ergebnis

- Bestanden: teilweise (Code/Unit-Tests/rg-Prüfung bestanden; Live-Functions-Emulator-Lauf noch offen)
- Blocker: Live-Negativtest gegen Functions-Emulator für Fälle 1–2 nachholen.
