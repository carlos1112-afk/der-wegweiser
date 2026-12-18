# Migrationsplan B — georouter als kanonischer Routing-Kern

Stand 2026-12-18, Europe/Berlin. Worktree hot-chinchilla. Entscheidung Nutzer: **B** (georouter wird kanonischer Kern,
nicht zwei Wahrheiten). Quelle: sweet-sheep `feature/native-router-phase1` (uncommitted).

## Belegter Zwischenstand (Increment 1, done)
- `:router` + `:georouter` aus sweet-sheep nach `native/` kopiert, in `settings.gradle` eingetragen
  (`include(":router")`, `include(":georouter")`), `kotlin.native.ignoreDisabledTargets=true` (Android-first).
- Build + Tests **in hot-chinchilla**: georouter **119**, router **27** = **146 Tests, 0 Failures**,
  `SharedHashVectorsTest` (TS-Parität) grün. Kein Commit.
- Versionen kompatibel: AGP 8.7.3, Kotlin 2.1.10, Serialization 1.7.3.

## Kernproblem
Zwei parallele Vertragssysteme. Eine Wahrheit = georouter. Paket der Module bleibt `der.wegweiser.*`
(kein Massen-Rename; Hash über Daten, nicht Paket). hot-chinchilla-Kern = `de.wegweiser.core`.

### Typ-Mapping (core → georouter)
| core (`de.wegweiser.core`) | georouter (`der.wegweiser.georouter`) | Bemerkung |
|---|---|---|
| `geo/GeoPoint(lat,lon)` | `contracts/Coordinate(lat,lng)` | Feld `lng` statt `lon` |
| `routing/RoutePlanRequestV1(origin,dest,via,profileId,preferTurnByTurn)` | `contracts/RouteRequestV1` (**sealed**: PointToPoint/RoundTrip) | Semantisches Mapping nötig (Kriterien, Profil-Snapshot) |
| `routing/RouteCandidateV1(id,geometry,maneuvers,metrics,engineId,…)` | `contracts/RouteCandidateV1(version,id,requestId,execution,geometry,metricsV1,maneuversV1,provenance,criteriaFindings)` | viel reicher |
| `validation/RouteValidation` (Gate, kein Hash) | `validation/RouteValidator` (**SHA256-RequestHash**, TOCTOU-Snapshot) + `ValidatedRouteRegistry` | kanonisch |
| `routing/NavigationTracker` + `NavigationSessionV1` | `navigation/ProgressTracker` + `NavigationSession` | ersetzen |
| `routing/RouteCache` | (georouter hat kein Äquivalent) | auf georouter-Typ umstellen |
| `routing/RouteMetricsFactory`, `PolylineCodec`, `GpxTypes` | — | **Unikate behalten** |

### Unikate im Kern (NICHT georouter) — behalten
`core/speech`, `core/device` (BLE/FTMS), `core/wallet`, `core/ai`, `core/gamification`, `core/ui/HudProfiles`,
`PolylineCodec`, `GpxTypes`, `RouteMetricsFactory` (nur falls georouter `metricsV1` nicht abdeckt — sonst angleichen).

## Stufen (jede mit Verifikations-Gate, Build bleibt grün)
1. **S1 — Server-Routing auf georouter-Verträge** (größter Schritt):
   - `ValhallaAdapter`/`BRouterAdapter` liefern `RouteCandidateV1` (georouter) statt core.
   - `RoutingService`/`RoutingRoutes` nutzen `RouteRequestV1` + `RouteValidator` (suspend, Hash).
   - `RouteCache`, `PostgresRouteArchive` auf georouter `ValidatedRouteV1`.
   - Gate: `RoutingServiceFallbackTest`, `PostgresRouteArchiveTest`, `RoutingAndAiRouteTest` auf georouter grün.
2. **S2 — Duplikate ablösen:** core `RouteValidation`, `NavigationTracker`, `RoutingContracts` entfernen;
   `RideSessionController` auf georouter `ProgressTracker`/`NavigationSession` umstellen.
   Gate: `RideSessionControllerTest` + shared-Suite grün.
3. **S3 — App-Router in die Shell:** `MainActivity` auf typisierte `Route`-Screens + `RouterHost`.
   Gate: `RouterTest` grün, Shell kompiliert, Emulator-Smoke (kein Hardware-Gate).
4. **S4 — TS-Hash-Parität halten:** `functions/src/routing/validation.ts` + Vektoren bleiben maßgeblich;
   `SharedHashVectorsTest` muss grün bleiben.

## Harte Regeln
- Kein Commit ohne Anforderung; `package-lock.json`/`functions/package-lock.json` nicht blind mitnehmen.
- Ein Schreiber pro Worktree. Keine Secrets. Große Artefakte/Builds/Logs nach /mnt/artix.
- Hash-Parität Kotlin↔TS nicht brechen. Implementiert != fertig; fehlende Evidenz = nicht geprüft.
- Vor jeder Stufe: betroffene georouter-Verträge lesen; nach jeder Stufe: volle Tests fahren.

## Offen / Entscheidungen
- `RouteMetricsFactory` vs georouter `RouteMetricsV1`: bei S1 prüfen, ob Faktor-Logik (unknown vs fake) schon abgedeckt.
- iOS-Targets bleiben deaktiviert (Android-first); später wieder aktivieren.
- Ob/wann Increment 1 committed wird — auf Nutzeranforderung.