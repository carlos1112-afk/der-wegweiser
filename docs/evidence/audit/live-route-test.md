# Live-Route-Test — 2026-12-07: NICHT DURCHGEFÜHRT

## Grund

Der Auftrag erlaubt den Live-Test nur „wenn Functions deployed sind".
Die Prüfung (`firebase-deploy-status.md`) hat ergeben:

- computeFreeRoute antwortet auf `europe-west3-der-wegweiser.cloudfunctions.net`
  und `us-central1-...` mit **HTTP 404** (nicht deployed).
- `firebase functions:list` nicht ausführbar (kein Login auf dieser Maschine:
  "Error: Failed to authenticate, have you run firebase login?").
- Kein CI-Workflow deployed Functions (deploy.yml = nur Hosting).

Damit ist die Vorbedingung nicht erfüllt. Ein Route-Versuch in der App würde
den Callables-Aufruf von `freeRouteService.ts` deterministic mit einem
Functions-Fehler (UNAVAILABLE/404-Pfad) enden lassen — das wäre kein Test des
Routings, sondern nur die Bestätigung des 404-Befunds, der bereits über den
direkten Endpoint-Vergleich dokumentiert ist.

## Geplanter Test (sobald deployed)

1. Emulator-App: StartScreen → EINFACHE ROUTENPLANUNG → Ziel einsammeln
2. Manueller Start (GPS im Emulator unzuverlässig): „Start manuell festlegen"
3. Koordinaten: Berlin Mitte Start 52.5200/13.4050 → Ziel 52.5100/13.4000
4. `adb logcat -d | grep -iE "computeFreeRoute|FreeRoute|routing"`
5. UI-Dump des Ergebnisscreens → `docs/evidence/audit/`
6. Erwartung: validierte Route (contentHash-Check), tokenCost === 0

## Status

- Function geantwortet: **Nein (nicht deployed)**
- Route berechnet: **Nein**
- 0 FATAL EXCEPTION: n/a (kein Test gefahren; App-Zustand vom Audit-Lauf: stabil, 0 FATAL)
