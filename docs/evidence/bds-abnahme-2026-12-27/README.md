# BDS-Abnahme (frische Augen, ohne Subagenten) — 2026-12-27

Reviewer: Hauptthread (kein Subagent). Basis: gemessene Belege im Worktree `hot-chinchilla`.

## Belege (gemessen)
- LOC/Dateien: router 9/956, georouter 62/6450, shared 34/2224, androidApp 14/1531, server 40/3035.
- Tests (letzte Läufe): georouter-jvm 125, georouter-android 129, router 27, server 38, androidApp compile OK — 0 Failures.
- Wiring: `MainActivity` nutzt `RouterHost`/`RouterBackHandler` (Beleg grep). `PostgresRouteArchive`/`GeoBRouterAdapter` nutzen georouter-`RouteValidator`.
- Alte `ValhallaAdapter`/`BRouterAdapter` (core) existieren weiter kompiliert (S2 offen), werden von `/v1/route/plan` aber nicht mehr genutzt (Application → `GeoRoutingService`).
- `UnsupportedOperationException` (ehrliche „nicht verfügbar"-Stubs): 10.
- Secrets-Scan: keine offensichtlichen Treffer.
- Commits diszipliniert (alle auf Anforderung): 35f845f, e925baf, 634eda7, 731eb85, 1642b5c, c1b7d41.

## Urteil pro Phase
| Phase | Urteil | Beleg / Begründung |
|---|---|---|
| A (fail-closed, Server auf georouter, Archiv) | **PASS** | `PlanningTier.NONE` fail-closed; Adapter→`RouteValidator`→gehashte Route; Cache TTL; Archiv georouter + Integrität. Server 38/0. |
| B (Router-Wiring, echte Screens, Coordinator) | **PARTIAL** | Router verdrahtet + echte Inhalte, aber UI-Laufzeit unbewiesen; Consent nur lokal. |
| C (Karte + Navigation) | **PARTIAL** | Canvas-Shape-Vorschau statt Tile-Map (D5 offen); Rejoin nur Hinweis. |
| **Gesamt** | **PARTIAL** | Solide, getestete Engine/App; Produkt-Laufzeit, DB, Tile-Map, Geräte-Gates unbewiesen. |

## BDS-konforme Stärken
Fail-closed (keine stillen Fallbacks), unknown≠erfunden (keine Luftlinie/80 Wh), SHA-256-Integrität (Route + Archiv + Track), atomare Writes, lokale Revalidierung, keine Secrets, disziplinierte Commits.

## Offene Lücken (NICHT verifiziert / offen)
1. **Laufzeit**: Screen-Wechsel/Back, Planner→Preview→Navigation, Canvas-Render — kein Emulator/Gerät auf diesem Host.
2. **DB**: Archiv/Ledger/Wallet-Roundtrip — Postgres/Docker nicht verfügbar; nur Serialisierung belegt.
3. **Tile-Map** (D5) statt Shape-Vorschau.
4. **Interaktive Rejoin-Auswahl** fehlt (nur Off-route-Hinweis).
5. **Zwei Implementierungen**: alte core-Adapter kompiliert (S2 — Entfernung offen).
6. **via** (`via_not_supported`) und Profil `bicycle` = bewusste Grenzen.
7. **Hardware-Gates** (GPS/BLE/Speech/Offline-Pakete) unbewiesen.

## Fazit
Phase A = PASS. B/C = PARTIAL (Implementierung + Tests, aber Produktverhalten unbewiesen).
Kein BDS-Verstoß gegen fail-closed/keine Fakes/keine Secrets. Die wichtigsten offenen Beweise sind Laufzeit, DB und Tile-Map.