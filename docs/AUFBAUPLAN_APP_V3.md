# Aufbauplan — Der Wegweiser v3 (vom Engine-Kern zur benutzbaren App)

Stand 2026-12-27, Branch `hot-chinchilla`. Gegründet auf gemessenem Ist-Stand, nicht auf Wunschdenken.
Keine Zeitschätzungen — Reihenfolge + harte Exit-Kriterien (BDS: Evidenz vor Behauptung).

## 0. Prämisse (ehrlich)
Der schwerste Teil (Domänen-Logik + Server) ist weit und getestet. Der **App-Aufbau ist der offene Teil**:
ein einziger Shell-Screen, Router/Geo-Engine nicht verdrahtet, Geräte- und UI-Laufzeit unbewiesen.
Dieser Plan heißt deshalb **Integration vor Neubau**: vorhandene, getestete Bausteine verdrahten statt neu schreiben.

## 1. Ist-Stand (belegt)
| Modul | Dateien | LOC | Tests grün | Rolle |
|---|---|---|---|---|
| router | 9 | 956 | 27 (Android) | App-Navigation (typisierte Route, StateFlow, DeepLinks) |
| georouter | 62 | 6.429 | 124 (JVM) / 128 (Android) | Geo-Engine (planen/validieren/navigieren/rejoin/archiv/offline) |
| shared | 34 | 2.224 | ~46 | Device/Wallet/Consent/AI-Verträge, HUD |
| server | 31 | 2.487 | ~29 | Ktor: Routing/Wallet/Consent/Archiv/AI |
| androidApp | 9 | 1.009 | 11 (androidTest, Gerät) | Shell, RideState, BLE/GPS/Speech/FGS |

Belegte Lücken:
- `androidApp` nutzt den **Router nicht** (`RouterHost`/`RouterBackHandler` nicht importiert).
- `server` nutzt georouter **nur** in `GeoRouterPlanning.kt`; Routing-Routen laufen weiter auf `core`.
- 10 `UnsupportedOperationException` = ehrliche „nicht verfügbar" (iOS-Offline, JVM-Geräteports).
- iOS ohne macOS nicht gebaut; BLE/GPS/Mikro/Map-Laufzeit ungeprüft.

## 2. Zielarchitektur
5 Module, gerichtete Abhängigkeiten (keine Zyklen):
```
androidApp (Compose-Shell, DI, ViewModels)
   ├─ router        (Screen-Navigation, typisierte Route)
   ├─ georouter     (Geo-Engine: planen/validieren/navigieren/archiv/offline)
   └─ shared        (Device-Ports, Wallet/Consent/AI-Verträge, HUD)
server (JVM/Ktor)
   ├─ georouter     (KANONISCH: RouteRequestV1/RouteValidator/ValidatedRouteV1)
   └─ shared        (Verträge)
```
Datenfluss App: `UI → Router → ScreenViewModel → RouteCoordinator(georouter) → RoutePlanner → RouteValidator → NavigationSession → HUD`.
Datenfluss Server: `POST /v1/route/plan → RouteRequestV1 → Valhalla/BRouter-Adapter → RouteCandidateV1 → RouteValidator → ValidatedRouteV1`.
KI: `Vorschlag` (schema-geprüft) → **Mensch bestätigt** → nie Auto-Ausführung. POI/Freitext = Daten.
Offline: georouter `OfflineRoutePlanner` + `PackageManager` (.rd5), fail-closed wenn nicht verfügbar.

## 3. Architektur-Prinzipien (nicht verhandelbar)
1. **Eine Wahrheit**: georouter-Verträge kanonisch; `core.routing`-Duplikate ablösen.
2. **Fail-closed**: unbekannt ≠ erfunden; keine Luftlinie/80 Wh/Fake-Erfolg; deaktivierter Tier ⇒ Fehler, kein stiller Fallback.
3. **Engine ≠ App**: „Code da + Tests grün" ist nicht „benutzbar"; Geräte-/UI-Abnahme getrennt belegen.
4. **Evidenz**: jede Stufe mit Befehl/Rohausgabe; Emulator ≠ Gerät.
5. **Hash-Parität Kotlin↔TS** (`SharedHashVectorsTest`) bleibt Gate.
6. Keine Secrets im Repo; große Artefakte/Builds nach /mnt/artix.

## 4. Zentraler Hebel
Die zwei größten Wirkungen pro Aufwand:
- **(A)** Router in `androidApp` verdrahten (`MainActivity` → `RouterHost` + Screen-Set) → aus „1 Screen" wird eine navigierbare App.
- **(B)** Server-Routen auf georouter umschalten (S1) → eine Routing-Wahrheit statt zwei.

## 5. Aufbauplan — Phasen & Arbeitspakete
Jedes WP: Ziel · Ort · Schritte · Exit-Gate (grün + Evidenz) · Abhängigkeit · Blocker.

### Phase A — Fundament festigen
**WP-A1 `selectTier` fail-closed** · georouter/planning/RouteCoordinator.kt
Ziel: alle Tiers deaktiviert ⇒ `UNAVAILABLE`, kein stiller Free-Fallback. Schritte: `PlanningTier.NONE` einführen, `plan()` behandelt NONE als Fehler. Gate: neuer Test (alle deaktiviert → Fehler), PlanningTest grün.

**WP-A2 `planning/` + `offline/` Audit** · georouter
Ziel: Free/Premium/Offline-Planner + Manifest/Store auf reale Randfehler prüfen (leere Geometrie, fehlende Segmente, Cancellation, Größenlimits). Gate: neue Negativtests; Suiten grün.

**WP-A3 S1 — Server auf georouter (Beginn)** · server/routing, routes
Ziel: `RoutingRoutes`/`RoutingService`/`ValhallaAdapter`/`BRouterAdapter`/`RouteCache`/`PostgresRouteArchive` auf georouter `RouteRequestV1`/`RouteCandidateV1`/`RouteValidator`/`ValidatedRouteV1`. Adapter parsen zu georouter-Kandidat; `GeoRouterPlanning` wird produktiv genutzt. Gate: `RoutingServiceFallbackTest`, `PostgresRouteArchiveTest`, `RoutingAndAiRouteTest` auf georouter grün; echte Valhalla-Antwort → gehashte Route.

### Phase B — App-Skelett & Navigation (höchster Produktwert)
**WP-B1 Router verdrahten** · androidApp/MainActivity, router
Ziel: `RouterHost(router){ route -> ... }` + `RouterBackHandler`; Start-Screen; Back/Deep-Links aktiv. Gate: App kompiliert; Emulator-Dump zeigt Screen-Wechsel; keine Router-Regression.

**WP-B2 Screen-Set (MVP)** · androidApp
Ziel: Screens für `StartScreen`, `SimpleRoutePlanner`, `MapView`, `ActiveNavigation`, `Settings`, `RouteArchive`, `ConsentModal`. Getippte `Route`-Typen aus `router/Route.kt`. Gate: jeder Screen erreichbar/verlässlich; Zustand überlebt Rotation (`onSaveInstanceState`).

**WP-B3 ViewModel/State-Bindung** · androidApp
Ziel: `RouteCoordinator`-State (Idle→Planning→Preview→Accepted→Navigating) in Compose-State binden; HUD aus `HudProfiles`/`RideState`. Gate: Zustandsautomat-UI spiegelt Coordinator; Unit-Test der Abbildung.

### Phase C — Kern-Flows Ende-zu-Ende (online)
**WP-C1 Planung→Preview→Accept** · androidApp + georouter Coordinator
Ziel: Koordinaten eingeben → `POST /v1/route/plan` (georouter) → Preview (Distanz/Höhe/Dauer, unknown ehrlich) → Accept. Gate: echter Planungsdurchlauf gegen lokalen Server; keine erfundenen Metriken.
**WP-C2 Navigation/Rejoin-UI** · androidApp + Navigation
Ziel: `startNavigation`, Reststrecke, nächstes Manöver, off-route → Rejoin-Kandidaten (`RejoinEngine`), Connector-Merge. Gate: ProgressTracker-Simulation + UI; Rejoin-Cooldown/Reststrecke belegt.
**WP-C3 Karte** · androidApp
Ziel: Karten-Render + Polyline/Overlay; offline-Tiles später. Gate: Route sichtbar, Marker/Position; Entscheidung Karten-SDK (siehe D5).

### Phase D — Geräte-Laufzeit (Geräte-Gate, nicht Emulator)
**WP-D1 GPS/FGS** · AndroidLocationPort, NavigationForegroundService → RideState
Ziel: echte Fixes → ProgressTracker; Notification mit Reststrecke; Ende bei Fahrtende/Widerruf. Gate: Gerät, Bildschirm aus, Hintergrund, Akku.
**WP-D2 BLE FTMS** · AndroidBlePort (Codec/Power/Batterie/API33)
Ziel: Scan→Connect→Notify→Metriken (Speed/Kadenz/Power/Batterie) im HUD. Gate: echtes Trainingsgerät.
**WP-D3 Speech/TTS** · AndroidSpeechPort + SpeechCommandDispatcher
Ziel: Mikro-Button→Parser→Aktion; TTS-Ansage; Audio-Fokus. Gate: Gerät; ehrlicher Fallback wenn Recognizer fehlt.

### Phase E — Persistenz & Ökonomie in der UI
**WP-E1 Archiv-UI** · FileRouteArchive + RouteArchive-Screen. Gate: speichern/laden/löschen, Integrität (Hash) belegt.
**WP-E2 Wallet/Consent-UI** · server wallet/consent + shared. Gate: Kontostand liest Server; Opt-in fail-closed; kein Client-Booking.
**WP-E3 Offline-Pakete** · georouter offline + UI. Gate: Download/Verify/Aktivieren; fail-closed ohne Paket.

### Phase F — KI-Assistenz
**WP-F1 Proposal/Confirm-UI** · AiRoutes + shared. Gate: Vorschlag schema-geprüft, Mensch bestätigt, Single-Use/TTL; Provider umschaltbar (Stub ↔ lokal), keine Auto-Ausführung.

### Phase G — iOS & Release
**WP-G1 iOS-Actuals bauen** (macOS nötig): Router.ios, LocationProvider/KeyStore/Http, Offline V1 nicht verfügbar. Gate: Xcode-Build + Smoke.
**WP-G2 W7 Pilot/Betrieb**: signierte AAB/APK, EU-Postgres-Prod, Monitoring/Backup-Restore, Kill-Switch, DSGVO. Gate: Restore-Probe + Pilot.

## 6. Test- & Evidenzstrategie
- Unit (common/JVM) für reine Logik; androidUnitTest für Plattformnahes; androidTest nur mit Gerät/Emulator.
- Contract-/Hash-Tests (`SharedHashVectorsTest`) als Gate bei jedem Vertrags-Touch.
- **Trennung**: Emulator-belegt ≠ Geräteabnahme; jede Geräte-Stufe eigene Evidenzdatei (Befehl, Rohausgabe, Datum).
- Ehrliche Bilanz pro WP: bestanden / nicht belegt / blockiert.

## 7. Risiken & offene Entscheidungen (D)
- **D1 Auth-Provider** (Dev-Identität ist Platzhalter) — blockiert echte Nutzertrennung Wallet/AI.
- **D2 KI-Provider/Key** (Stub Default; lokaler llm.local-Route verworfen) — blockiert echte Assistenz.
- **D3 Auszahlung/Ads/Offerwall-Verträge** — Quellen bleiben `unavailable`.
- **D4 Prod-Postgres/Monitoring/Backup** — blockiert W7.
- **D5 Karten-/Offline-SDK-Lizenz** — blockiert WP-C3/E3-Wahl.
- **Hardware** (Trainer, Rad, Gerät) für Phase D-Gates.
- **iOS** ohne macOS nicht baubar.

## 8. Reihenfolge & Milestones (Exit-Kriterien, keine Zeit)
- **M1 Fundament**: A1+A2 grün (fail-closed, Planner-Audit).
- **M2 Eine Wahrheit**: A3 (Server auf georouter) grün.
- **M3 Navigierbare App**: B1+B2+B3 (Router verdrahtet, Screen-Set, State).
- **M4 Online-Flow e2e**: C1+C2 (Planen→Navigieren→Rejoin).
- **M5 Geräte-Runtime**: D1+D2+D3 am Gerät belegt.
- **M6 Karte+Persistenz+Ökonomie**: C3+E1+E2.
- **M7 KI + Offline**: F1+E3.
- **M8 iOS + Release**: G1+G2.

## 9. Definition of Done (global) & Anti-Patterns
DoD je WP: Code + Tests grün + Evidenz + keine neue `UnsupportedOperationException` ohne explizite „nicht verfügbar"-Kennzeichnung + kein stiller Fallback + eine Wahrheit gewahrt.
Anti-Patterns: zwei Routing-Wahrheiten parallel lassen; Emulator als Geräteabnahme; „Tests grün" als „App fertig"; erfundene Defaults; Router/Engine als toten Code bauen ohne Verdrahtung.

## 10. Nächster konkreter Schritt
**M1 → WP-A1** (klein, beweisbar) parallel zu **WP-A3-Beginn** ODER direkt **M3/WP-B1** (höchster Produktwert: Router in die App).
Empfehlung: mit **WP-B1** beginnen, weil es die App aus dem Shell-Stadium holt; WP-A1 als schneller fail-closed-Fix dazwischen.