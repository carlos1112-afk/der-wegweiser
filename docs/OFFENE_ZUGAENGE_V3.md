# Offene Zugänge & Konditionen (Welle 0) — ohne Secrets

Stand: 2026-12-09. Keine Keys, Tokens oder Passwörter in dieses Dokument.  
Nur Status: `offen` | `geklärt (lokal)` | `nicht nötig jetzt`.

## KI / Sprache

| Thema | Status | Notiz |
|---|---|---|
| Cloud-KI-Provider (Gemini/Claude/OpenAI o. ä.) | offen | Region EU bevorzugen; Modell-/SDK-Freigabe vor Nutzung |
| Self-host-/lokaler LLM-Pfad | teilweise | Owner hat lokales LLM-Setup (mistral.rs / llama.cpp) — Anbindung an Wegweiser-Orchestrator noch nicht spezifiziert |
| System-Speech/TTS (Android) | nicht nötig jetzt | Plattform-APIs, später |
| Porcupine / openWakeWord Lizenz | offen | Free-Tier vs. kommerziell vor Wake-Word-Welle klären |
| Neuronale Premium-TTS | offen | Späte Welle |

## Routing / Karten / Geo

| Thema | Status | Notiz |
|---|---|---|
| Self-host Valhalla (Server) | offen | VPS + Tile-Pipeline |
| valhalla-mobile Spike | offen | Bindings/Reife/Tiles messen |
| BRouter (Server/Android) | teilweise | Legacy Functions/freeRoute existiert; Neubau-Adapter offen |
| Nominatim / Geocoding | offen | Self-host vs. öffentlicher Dienst + Policy |
| Höhen/DEM-Quelle | offen | Keine Fake-Wh/Prozent-Fallbacks |
| Wetter/Wind-API | offen | |
| Mapbox / HERE / TomTom Offline (Fallback-Kaufoption) | offen | Offizielle Konditionen/Rad/Offline — nur wenn Eigenbau scheitert oder zu teuer in Zeit |

## Backend / Betrieb

| Thema | Status | Notiz |
|---|---|---|
| Firebase-Projekt (Start-Adapter) | teilweise | Legacy-Projekt `der-wegweiser` existiert; Neubau kapseln |
| EU-VPS / Domain | offen | Docker/Compose-Ziel |
| Postgres/PostGIS Backups | offen | Mit VPS |
| Monitoring / Kill-Switch | offen | Späte Welle, Konzept früh mitdenken |

## Stores / Recht / Partner (später)

| Thema | Status | Notiz |
|---|---|---|
| Play/App-Store Accounts, Signing | teilweise | Legacy-Doku vorhanden; Neubau-Release eigene Welle |
| Partner-Gutscheine / Ads / IAP | offen | Erst nach Sandbox-/Vertrags-Nachweis |

## Erledigt in der Planungsphase

- Architektur-Richtung (20 Entscheidungen)
- SearXNG-Kernrecherche Valhalla-mobil, Router-Vergleich, Wake-Word, Ktor/KMP, Agent-Security
