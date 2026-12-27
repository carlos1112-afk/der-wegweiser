# Auftrag Phase A — Fundament festigen

Branch `hot-chinchilla`. Bezug: `docs/AUFBAUPLAN_APP_V3.md` (Phasen A–G, M1–M8).
Phase A = M1 (fail-closed + Planner-Audit) und M2 (eine Routing-Wahrheit im Server).
**Kein** UI-Aufbau (das ist Phase B). Kein iOS. Keine Hardware-Läufe.

## Globale Regeln (gelten für alle WPs)
- Kein Commit ohne ausdrückliche Anforderung. Ein Schreiber pro Worktree.
- Keine Secrets im Repo. Keine großen Artefakte/Logs im Projekt (nach `/mnt/artix`).
- Hash-Parität Kotlin↔TS (`SharedHashVectorsTest`) bleibt Gate.
- Fail-closed: unbekannt ≠ erfunden; deaktivierter Tier ⇒ Fehler, kein stiller Fallback.
- Jedes WP endet mit: Tests grün + Evidenz (Befehl + Rohausgabe/Datei) + „belegt/nicht belegt".
- Umgebung: `JAVA_HOME=~/.local/jdk/temurin-21`, `ANDROID_HOME=~/.local/android-sdk`,
  `GRADLE_USER_HOME=…/.gradle-sandbox`.

---

## WP-A1 — `selectTier` fail-closed  [Größe: S]  [zuerst, schnell]
Datei: `native/georouter/src/commonMain/kotlin/der/wegweiser/georouter/planning/RouteCoordinator.kt`

Problem (belegt): Sind alle Tiers deaktiviert (`freeEnabled=false`, kein Offline-Planer),
liefert `selectTier` `FREE` und `plan()` nutzt then den Free-Planner — stiller Fallback trotz Deaktivierung.

Auftrag:
1. `PlanningTier.NONE` einführen.
2. `selectTier`:
   - `requested==AI` → `PREMIUM` wenn `premiumEnabled && premiumPlanner!=null`, sonst `NONE`.
   - sonst `freeEnabled` → `FREE`; sonst `offlineEnabled && offlinePlanner!=null` → `OFFLINE`; sonst `NONE`.
3. `plan()`: `planner==null` → Fehlercode
   `PREMIUM_UNAVAILABLE` (bei AI) bzw. `UNAVAILABLE` (bei NONE), Zustand `Error`. Kein Free-Fallback.
4. `reset()`/`stateName`/`currentAs` um `NONE` konsistent halten (kein `when`-Loch).

Exit-Gate:
- Neuer Test: „alle Tiers deaktiviert, STANDARD ⇒ Failure `UNAVAILABLE`, kein Planner-Aufruf".
- Neuer/angepasster Test: „AI ohne Premium ⇒ `PREMIUM_UNAVAILABLE`".
- `:georouter:jvmTest` und `:georouter:testDebugUnitTest` grün (PlanningTest unverändert grün oder bewusst angepasst mit Begründung).

Nicht-Ziel: Planner-Logik selbst ändern; UI.

---

## WP-A2 — `planning/` + `offline/` Randfall-Audit  [Größe: M]  [parallel zu A1 möglich]
Dateien (georouter commonMain): `planning/{FreeRoutePlanner,PremiumRoutePlanner,OfflineRoutePlanner,RoutePlannerFactory}.kt`,
`offline/{PackageManager,PackageManifest,CoverageChecker}.kt`, `validation/{RequestParser,Validator}.kt` (Schnittstellen).

Auftrag: gezielt reale Randfälle prüfen und, wo belegt fehlerhaft, korrigieren + Test:
1. Leere/kurze Geometrie, fehlende Segmente, `MAX_POINTS`/`MAX_DISTANCE_M`-Grenzen.
2. Cancellation/Timeout im Planner (kein hängender Zustand, `Result.failure` statt Throw-Leak).
3. Manifest: Signatur-/Größen-/Versionsprüfung; `isCovered`-Grenzfälle (Punkt außerhalb, Antimeridian).
4. Path-Traversal-/ID-Grenzen im Offline-Store (sofern implementiert; JVM = ehrlich nicht verfügbar).
5. Keine erfundenen Metriken/Fallbacks.

Exit-Gate: je behobener Fehlerklasse ein Test; `:georouter:jvmTest` + `:georouter:testDebugUnitTest` grün; Kurzbefund je Prüfpunkt (geprüft/ok/behoben/blockiert).

Nicht-Ziel: neue Features; offline auf JVM real implementieren (bleibt fail-closed).

---

## WP-A3 — S1: Server-Routing auf georouter (eine Wahrheit)  [Größe: L]  [Hauptarbeit]
Ziel: Die Server-Routen nutzen die georouter-Verträge kanonisch; `core.routing`-Duplikate werden für den Serverpfad abgelöst.
`GeoRouterPlanning` (bereits vorhanden, JVM-belegt) wird produktiv.

Dateien:
- `native/server/src/main/kotlin/de/wegweiser/server/routing/{GeoRouterPlanning,RoutingService}.kt`
- `native/server/src/main/kotlin/de/wegweiser/server/routing/{ValhallaAdapter,BRouterAdapter}.kt`
- `native/server/src/main/kotlin/de/wegweiser/server/routes/RoutingRoutes.kt`
- `native/server/src/main/kotlin/de/wegweiser/server/adapters/PostgresRouteArchive.kt`
- `native/shared/src/commonMain/kotlin/de/wegweiser/core/routing/{RouteCache,RoutingContracts,RouteValidation}.kt` (Nutzung im Serverpfad)
- Tests: `RoutingServiceFallbackTest`, `PostgresRouteArchiveTest`, `RoutingAndAiRouteTest`, `GeoRouterPlanningTest`, `ValhallaAdapterTest`.

Auftrag (Reihenfolge):
1. **Request**: `RoutingRoutes` baut via `GeoRouterPlanning.buildDestinationRequest(...)` ein `RouteRequestV1.Destination`
   (Start = MANUAL, `confirmed=true`, keine erfundene Genauigkeit; Criteria neutral dokumentiert; Profil `bicycle`, Akku unbekannt).
2. **Adapter**: `ValhallaAdapter`/`BRouterAdapter` parsen zu georouter `RouteCandidateV1`
   (Geometrie `Coordinate`, Distanz/Dauer als `MetricV1`, `ManeuverV1`, `RouteProvenance(Engine.VALHALLA|BROUTER)`).
   `Engine.VALHALLA` ist ergänzt. Keine Luftlinie/erfundene Metriken.
3. **Validierung**: `RouteValidator.validate(request, candidate)` liefert `ValidatedRouteV1` (SHA-256-Hashes).
   Die bisherige `RouteValidation` (core) wird im Serverpfad nicht mehr genutzt.
4. **Cache**: `RouteCache` auf georouter `ValidatedRouteV1` (TTL bleibt); nur validierte Routen cachen.
5. **Archiv**: `PostgresRouteArchive` speichert/liest georouter `ValidatedRouteV1` via `RoutingJson`/
   `ValidatedRouteSerializer`; Re-Validierung + Luftlinien-Schutz bleiben.
6. **Routes**: `RoutingRoutes` antwortet mit georouter `ValidatedRouteV1` (serialisierbar). Fehlerfail-closed.
7. **Fallback**: `RoutingService` Valhalla→BRouter fan-out bleibt; beide Fehler ⇒ `all_engines_failed`.

Exit-Gate:
- `:server:test` grün (alle betroffenen Tests auf georouter umgestellt).
- Reale Valhalla-Fixture (`LiveValhallaFixtureTest`-Muster) ⇒ `ValidatedRouteV1` mit 64-Hex-RequestHash.
- Luftlinie/fehlende Provenienz ⇒ Validator-Reject (Test).
- `GeoRouterPlanningTest` bleibt grün.

Nicht-Ziel: `core.routing` physisch löschen (das ist S2/Phase B-Nähe); UI; Auth.

Risiken: semantische Lücken (Criteria/Profil/Akku) — durch neutrale, dokumentierte Defaults schließen, keine Messwerte erfinden. `ValidatedRouteV1`-Serialisierung über `ValidatedRouteSerializer` beachten.

---

## Phase-A-Abschluss (Definition of Done)
- A1 + A2 grün; A3 grün (Server nutzt georouter).
- Suiten: `:georouter:jvmTest`, `:georouter:testDebugUnitTest`, `:server:test`, `:shared:jvmTest` grün.
- Evidenzdatei `docs/evidence/phase-a-<datum>/` mit Befehlen + Rohausgaben je WP.
- Kurzbericht: je WP belegt/nicht belegt; explizit was noch `core`-Pfad nutzt.
- Kein Commit ohne Anforderung.

## Reihenfolge
A1 (schnell) → A3 (Hauptarbeit), A2 parallel zu A3. Danach Phase B (Router in die App).