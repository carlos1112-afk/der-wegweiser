# Produktstatus

Stand: 2026-12-07  
Commit: wird in docs/evidence/ referenziert; Baseline siehe docs/evidence/baseline/commit.txt  
Statusquelle: Dieses Dokument ist die einzige aktuelle Statusquelle. Ältere Statusberichte sind historisch.

## Legende

- `disabled`: Funktion ist deaktiviert oder nicht freigeschaltet.
- `demo`: Funktion ist sichtbar, aber ausdrücklich nicht produktionsreif.
- `beta`: Funktion ist eingeschränkt nutzbar, aber nicht vollständig abgenommen.
- `production`: Funktion ist abgenommen, geprüft und dokumentiert.

## Verbindliche Abnahmeregeln

- Implementiert ≠ fertig.
- UI sichtbar ≠ funktionierend.
- Emulator gesehen ≠ Geräteabnahme.
- Erfolgsmeldung ≠ erfolgreicher Backend-Write.
- Demo ≠ Produktion.
- Fehlende Evidenz bedeutet „nicht geprüft“, nicht „kein Problem“.
- Premium-, Token- und Wallet-Funktionen bleiben fail-closed, bis die Negativtests dokumentiert sind.

## Kernbereiche

| Bereich | Feature-Key | Status | Begründung | Evidence | Offen |
|---|---|---:|---|---|---|
| Kostenloses Routing | `routingFree` | demo | Code vorhanden, Betreiber-/Pilotabnahme und Fehlerpfade offen | nicht geprüft | Pilotkorridor, Negativtests |
| Premium-/KI-Routing | `routingPremium` | disabled | Jobs/Services vorhanden, Wallet-/Freigabe-/Fehlerpfade nicht abgenommen | nicht geprüft | Wallet-Gates, Refund, Timeout |
| Offline-Routing | `routingOffline` | disabled | Kein verlässlicher Offline-Korridor; Exceptions müssen vermieden werden | nicht geprüft | Fallback-Konzept |
| 2D-Karte | `maps2d` | beta | Ladend beschrieben, aber Geräteabnahme offen | nicht geprüft | Geräte-/Offline-Test |
| 3D-Karte Premium | `maps3d` | disabled | Cesium-Token, Auth, Entitlement und Fail-closed nicht abgenommen | nicht geprüft | Token-Gate, Fallback |
| Lounge Quests | `loungeQuests` | demo | Demo/lokal, keine sichere Tokenquelle | nicht geprüft | Server-Integrität |
| Lounge Glücksrad | `loungeWheel` | beta | Serverseitig vorhanden, aber Rate-Limit-/Idempotenz-Tests offen | nicht geprüft | Negativtests |
| Lounge Gutscheine | `loungeVouchers` | demo | Backend vorhanden, Partner oft nicht extern bestätigt | nicht geprüft | Partnerbestätigung |
| Höhenprofil | `elevation` | demo | UI vorhanden, aber keine durchgängig echte Datenquelle; Backend liefert im Test HTML statt JSON (abgefangen, `android-start.md`) | nicht geprüft | Elevation-API/Route |
| Akku-Schätzung | `batteryEstimate` | disabled | Keine echte Quelle; Fallback-Werte wie 80 Wh sind unzulässig | nicht geprüft | Manuelle Konfiguration oder deaktivieren |

## Bekannte Fake-/Demo-Stellen

- Platzhalterwerte im ElevationRibbon: `385`, `420`, `1.2 %`
- `remainingWh || 80` als Akku-Fallback
- mögliche Demo-/Fake-Daten bei Straßennamen, GPX-Höhen, Scanner-Position
- Stations-Upload kann bei `photoUrl: undefined` Firestore-Fehler erzeugen

## Blocker / Gates

Diese Punkte blockieren jede weitergehende Produktions- oder Freigabebehauptung:

1. **iOS Release-IPA**
   - Muss auf echtem Gerät oder sauber signiert getestet werden.
   - Ohne funktionierendes Signing: Status bleibt `nicht geprüft` und wird als Blocker geführt.

2. **Android-Minimalmeilenstein** — ⚠️ teilweise (Stand 2026-12-07, Emulator API 34; Evidenz `docs/evidence/m1/`)
   - 5 dokumentierte Kaltstarts ohne Crash: **5/5 Prozessstarts ohne Crash** (PID + topResumedActivity verifiziert, 0 FATAL EXCEPTION; `android-start.log`, `coldstarts.log`). UI-Zustand (Hauptmenü/Karte) nur **einmal** nach Consent verifiziert — nicht je Kaltstart.
   - Hauptmenü: ✅ geprüft (Hauptmenü-Routenplanung sichtbar).
   - Burger-Menü: ❌ **nicht geprüft** — Eingriff im Live-Test unerreichbar (Swipe öffnete OAuth-Screen; `featureUiLabel` wird in BurgerMenu.tsx:92/141 gerendert, im UI-Dump aber nicht angetroffen).
   - 2D-Karte: ✅ geprüft (rendert, inkl. Offline-Fallback).
   - Feature-Statusanzeige (P0-11): **nicht vollständig geprüft** — (Demo)/(Beta)-Label-Code ist im Bundle belegt, aber die erwarteten Labels wurden im UI **nicht bestätigt**.
   - 3D-Gate: **offener Befund** — P0-10 war als Live-Test nie durchgeführt; die Negativtests (Commit a5ff7b5) sind Code-Tests, kein Geräte-/UI-Nachweis.
   - Offline-Fehlerpfad: ✅ geprüft (kein Crash, Fehler abgefangen).
   - Anmerkung: Emulator-Abnahme ersetzt kein echtes Gerät.

3. **Reproduzierbare Builds**
   - `npm ci && npm run build` im Root muss fehlerfrei laufen.
   - `npm ci && npm run build` in `functions/` muss fehlerfrei laufen.
   - Insbesondere `premiumRoute` darf den Functions-Build nicht blockieren.

4. **Ehrliche Daten**
   - Keine produktiven Platzhalterwerte wie `385`, `420`, `1.2 %` oder `remainingWh || 80`.
   - Wenn keine echte Quelle existiert, muss die UI `—`, „keine Daten“, Skeleton oder Fehlerzustand anzeigen.

5. **Kritische P0-Negativtests**
   - Stations-Upload mit fehlender, leerer und ungültiger `photoUrl`.
   - Offline-/Flugmodus ohne ungefangene Exception.
   - Premium-/3D-Zugriff ohne Auth/Entitlement muss abgelehnt werden.
   - Unverbundene Menüeinstiege müssen verbunden, deaktiviert oder klar als Demo markiert sein.

## Nächste Abnahme

- M0: Evidence-Baseline erstellt ✅
- M1 (Android): Kaltstart-Protokoll 2026-12-07 teilweise — 5/5 Prozessstarts ohne Crash; Burger-Menü/P0-11/3D-Gate offen (Evidenz `docs/evidence/m1/`, Korrektur 2026-12-07)
- M1 (iOS): ausstehend (`docs/evidence/m1/ios-start.md`)
- M2: Placeholder entfernt oder als Demo gekennzeichnet ✅ (Commit 6503a67-Umfeld)
- P0: Stations-Upload, Offline-Fallback, Premium-Gates, Menü-Einstiege

## Historische Dokumente

Alle älteren Statusberichte mit Aussagen wie „100 % bereit“, „fertig“, „produktionsreif“ oder „vollständig abgenommen“ sind historisch und werden durch dieses Dokument ersetzt.
