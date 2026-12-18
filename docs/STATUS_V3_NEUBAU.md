# Status v3 — Nativer Neubau (Alma-Übernahme)

Stand: **2026-12-09** (Europe/Berlin)  
Commit-Basis Worktree: `b102323` (`hot-chinchilla` → `origin/main`)  
Verbindlicher Fahrplan: [`GESAMTFAHRPLAN_V3.md`](./GESAMTFAHRPLAN_V3.md)  
Handoff: [`SESSION_HANDOFF_COMMANDCODE_2026-12-09.md`](./SESSION_HANDOFF_COMMANDCODE_2026-12-09.md)  
Legacy-Produktstatus (Web/Capacitor): [`STATUS.md`](./STATUS.md) — historisch/parallel, **nicht** mehr Zielarchitektur

## Aktueller Stand in einem Satz

Welle **0 Doku** und Welle **1 Gerüst** (KMP + Compose-Shell + Ktor/PostGIS) sind **belegt gebaut und getestet**; Karte/Routing/Firebase-Adapter und Features fehlen bewusst (Folge-Wellen).

## Gates

| Gate | Status | Evidence |
|---|---|---|
| 20 Richtungsfragen beantwortet | erledigt | Handoff + `RICHTUNGSENTSCHEIDUNGEN_V3_2026-12-09.md` |
| Gesamtfahrplan v3 | erledigt | `GESAMTFAHRPLAN_V3.md` |
| SearXNG-Recherche Kernfragen | erledigt | Plan §0.1 |
| Valhalla-mobil Prototyp gemessen | offen | — |
| Provider-/Lizenz-Konditionen | offen | `OFFENE_ZUGAENGE_V3.md` |
| Secrets/Keys/Budget geklärt (außerhalb Repo) | offen | — |
| Repo-/Doku-Konsolidierung | teilweise | v3-Docs im Worktree |
| KMP commonMain Gerüst | **erledigt (W1)** | `native/shared`, jvmTest 7/7 |
| Android Compose Shell | **erledigt (W1)** | APK + Emulator MainActivity + Screenshot |
| Karte/GPS real | offen | nur Placeholder in Shell |
| Ktor + Postgres/PostGIS Gerüst | **erledigt (W1)** | docker PostGIS healthy; `/health` up |
| Portable Ports (kein Firebase in commonMain) | **erledigt (Skizze)** | `RepositoryPorts`, `adapters/PortsSketch` |
| Core-Vertragstests | **erledigt** | RouteValidation + InMemoryLedger |

## Was als Nächstes gilt

1. Welle 2: Online-Routing-Adapter (Valhalla/BRouter), ehrliche Metriken  
2. Optional parallel: echte Karte in Compose-Shell, Zugänge klären  

Evidence: `docs/evidence/w1-native-2026-12-09/`. Keine Zeitschätzungen. Evidence vor Behauptung.
