# Session-Handoff: CommandCode → Alma

**Quelle:** CommandCode-Session `178892e5-d977-4913-871d-35610ff7f6e0`  
**Endpoint/Session-Messages:** `9bb0e43a-9f10-4ee8-8ce5-a71039f11da9`  
**CWD der Session:** `/home/first199`  
**Plan-Datei (CommandCode):** `~/.commandcode/plans/wegweiser-vision-gesamtfahrplan.md`  
**Übernommen nach:** `docs/GESAMTFAHRPLAN_V3.md` (dieses Repo/Worktree)  
**Übernahme:** 2026-12-09 Europe/Berlin (Alma-Thread `mxfzj1px41jqar44sjd`, Worktree `hot-chinchilla`)  
**Letzter CommandCode-Stand:** idle nach Plan-Feinschliff; letzte Aktion `edit_file` am Gesamtfahrplan; **kein Code-Neubau begonnen**.

---

## Was in der Session passiert ist

1. **Bestandsaufnahme / Review** der bisherigen Web-/Capacitor-App und Doku (`docs/STATUS.md`, Plan-vs-Reality, Routing-/Gamification-Pläne).
2. **Richtungswechsel beschlossen:** weg von WebView/Capacitor-Hybrid hin zu **nativem Neubau** (hart, vollständig, evidence-getrieben; Winter-Zeitrahmen, keine Zeitschätzungen).
3. **20 Richtungsfragen** interaktiv über die TUI beantwortet (5 Blöcke à 4).
4. **Gesamtfahrplan v3** geschrieben und nach den Antworten geschärft.
5. **SearXNG-Recherche** (10 Fachsuchen) zu Offline-Routing, Valhalla mobil, kommerziellen SDKs, Wake-Word, KI-Agenten/Sicherheit, Ktor/KMP/Postgres — Ergebnisse als **Abschnitt 0.1** im Plan.
6. Session endete mit Angebot: nächster Schritt **Welle 1 (Gerüst)** oder Valhalla-mobil-Prototyp / Provider-Konditionen. **Nutzer hat Umsetzung noch nicht gestartet.**

---

## Beschlossene Richtung (Kurz)

| Thema | Entscheidung |
|---|---|
| Kern | Navigation + proaktive Sprach-Assistenz am Lenker |
| Zielgruppe | E-Bike-/Pedelec-Pendler + Tour, Berlin/Brandenburg |
| Erfolg | Solider Kern + echte Geräte-/Emulator-Evidence |
| App | **KMP-commonMain** + **native UIs** (Android/Compose zuerst, iOS/SwiftUI später) — **kein Capacitor/WebView-Ziel** |
| iOS-Zeitpunkt | Android komplett zuerst, iOS später (Kern trotzdem von Tag 1 plattformneutral) |
| Offline | Online-first, Offline nur Notfall; **Valhalla** serverseitig + später mobiler Pfad (`Rallista/valhalla-mobile`); Android-Offline ggf. BRouter-Java |
| Backend-Start | Firebase/Google Cloud mit **austauschbaren Adaptern + eigenen Verträgen** |
| Backend-Ziel | **Ktor modularer Monolith + PostgreSQL/PostGIS**, EU-VPS, Docker, du als Admin |
| Daten | Linie der bestehenden Architektur-Doku: Opt-in, lokal zuerst, keine Dauer-Rohstandort-Protokollierung |
| KI | Volles Paket (Planung, proaktive Assistenz, Dialog, Personas); Cloud-Start + Self-host-Pfad; **nur Vorschläge, Mensch bestätigt** |
| Sprache | System-Speech/TTS zuerst; Wake-Word/neuronale Stimmen später (Porcupine kommerziell / openWakeWord frei) |
| Gamification | Alle Quellen architektonisch einplanen; Aktivierung erst nach Provider-/Compliance-Nachweis; Ledger fail-closed |
| Gewohnheiten | Opt-in, lokal zuerst + Sync |
| GUI | Umschaltbar Beeline/OLED-HUD ↔ Cockpit |
| Release | Kern zuerst, Community/Store gestaffelt; echte Artefakte, keine Release-Legenden |

### Aufgelöste Zielkonflikte (im Plan festgehalten)

1. **KMP-Kern vs. Android-zuerst:** commonMain von Anfang an; UI/Geräte-Adapter zuerst Android.
2. **Valhalla offline vs. online-first:** Server jetzt + Cache; mobiler C++/Tile-Eigenbau später (Welle 2/3), nicht früh getrieben.
3. **Alle Gamification-Quellen vs. Nachweise:** Datenmodell/Verträge offen; Auszahlung/Ads/Shop erst nach Beleg.

---

## Wellen (Fahrplan) — Status

| Welle | Inhalt | Stand 2026-12-09 |
|---|---|---|
| 0 | Recherche-Vertiefung, Architektur-Verifikation, Fundament | **Recherche-Kern erledigt** (0.1 im Plan). Offen: echte Konten/Keys, Valhalla-mobil-Prototyp-Messung, Provider-Konditionen, Repo-Konsolidierung, nativer Android-Prototyp + KMP/Ktor-Gerüst-Start |
| 1 | Native Kernplattform + gemeinsamer Core | **nicht begonnen** |
| 2 | Intelligente Navigation & Daten | nicht begonnen |
| 3 | Gerätenahe Unique-Fähigkeiten (Android) | nicht begonnen |
| 4 | KI-Assistenz & Sprache | nicht begonnen |
| 5 | Gamification 2.0 / Community / Gewohnheiten | nicht begonnen |
| 6 | Innovatives natives GUI/UX | nicht begonnen (parallel denkbar) |
| 7 | Release, Pilot & Betrieb | nicht begonnen |

---

## Legacy-Ist (Web/Capacitor) — nicht verwerfen, aber nicht mehr Zielarchitektur

Quelle: `docs/STATUS.md`, `docs/PLAN_VS_REALITY_2026-12-07.md`, Commit `b102323` (Worktree `hot-chinchilla` = `origin/main`).

- Stack bisher: Vite/React + Capacitor (Android/iOS) + Firebase (Auth/Firestore/Functions).
- Tests (2026-12-07): Frontend 445 passed; Functions 170 passed nach Fix `8322063` (redeemVoucher Doppelbuchung, Deletion-Job-Leak).
- M1 Android Emulator-Abnahme: bestanden für dokumentierte Gates; **kein Ersatz für Gerät**.
- Viele Features `demo`/`disabled`/`beta`; Fake-Werte (Elevation 385/420, `remainingWh \|\| 80`) explizit verboten in Abnahme.
- Fachliche Blaupausen (Routing-Verträge, Ledger, Gamification-Roadmap, Datenschutz) bleiben gültig und werden in den nativen/Ktor-Neubau **übernommen**, nicht neu erfunden.

---

## Repo- / Arbeitskopien-Lage

| Pfad | Rolle |
|---|---|
| `/home/first199/REICHSGEBIET/REPOS/der-wegweiser-pr116-coderabbit` | Main-Checkout (`main` @ `b102323`) |
| `/home/first199/alma/worktrees/der-wegweiser-pr116-coderabbit/hot-chinchilla` | **Aktiver Alma-Worktree** (dieser Thread) |
| `~/Dokumente/ChatGPT/Der Wegweiser/` | Ältere Auftragskopien (`ARBEITSAUFTRAG_ANDROID.md` u. a.) |
| `~/.commandcode/plans/wegweiser-vision-gesamtfahrplan.md` | CommandCode-Originalplan (Quelle der Übernahme) |

**Eine STATUS-/Doku-Quelle im Worktree:** `docs/STATUS.md` (Legacy-Produktstatus) + `docs/GESAMTFAHRPLAN_V3.md` (neue Richtung) + dieses Handoff.

---

## Nächster sinnvoller Schritt (noch nicht freigegeben/gestartet)

Laut Plan und Session-Ende:

1. **Welle 0 abschließen:** Repo-Konsolidierung, Secrets/Keys/Budget klären (außerhalb Repo), optional Valhalla-mobil Spike / Provider-Konditionen.
2. **Welle 1 starten:** KMP-`commonMain` + Android Compose Shell + Ktor/Postgres-Gerüst + portable Firebase-Adapter-Schnittstellen + gemeinsame Verträge/Datenmodelle aus den bestehenden Docs.

Abnahmeregeln unverändert: *Implementiert ≠ fertig; UI sichtbar ≠ funktionierend; Emulator ≠ Gerät; Erfolgsmeldung ≠ Backend-Write; Demo ≠ Produktion; fehlende Evidenz = nicht geprüft.*

---

## Alma-Einrichtung (dieser Handoff)

- Plan-Datei im Repo: `docs/GESAMTFAHRPLAN_V3.md`
- Entscheidungen: `docs/RICHTUNGSENTSCHEIDUNGEN_V3_2026-12-09.md`
- Alma Task-Graph: Workspace-Plan (Wellen 0–1 ausführbar, 2–7 als Folge-Tasks)
- Thread: `mxfzj1px41jqar44sjd` im Projekt `der-wegweiser-pr116-coderabbit (hot-chinchilla)`
