# Richtungsentscheidungen v3 — 20 Fragen (CommandCode 2026-12-09)

Quelle: interaktive TUI-Blöcke in Session `178892e5-d977-4913-871d-35610ff7f6e0`.  
Ausformuliert im `docs/GESAMTFAHRPLAN_V3.md`.

## Block 1 — Vision & Fundament

1. **Kern der App:** Navigation & Sprach-Assistenz  
2. **Zielgruppe/Region:** Pendler + Tour, Berlin/Brandenburg  
3. **Erster echter Erfolg:** Solider Kern + echte Evidence  
4. **Technisches Fundament:** KMP-Kern + native UIs (Compose Android / SwiftUI iOS)

## Block 2 — Plattform, Offline, Hardware

5. **iOS-Zeitpunkt:** Android komplett zuerst, iOS später  
6. **Offline-Routing-Strategie:** Valhalla C++ geteilt einbetten (strategisch); mit online-first pragmatisch gestaffelt  
7. **Offline-Grad:** Online-first, Offline nur Notfall  
8. **Hardware-Tests:** Eigenes Android-Handy am Lenker, E-Bike BLE-Motoren/Sensoren, iOS-Testgerät später

## Block 3 — Backend & Daten

9. **Firebase-Unabhängigkeit:** Austauschbare Adapter + eigene Verträge  
10. **Ziel-Stack:** Ktor / modularer Monolith + PostgreSQL/PostGIS  
11. **Betrieb:** Eigener EU-VPS, Docker, Owner als Admin  
12. **Datenumfang:** Linie der bestehenden Architektur-Dokumente (Opt-in, lokal zuerst, klare Lösch-/Exportregeln)

## Block 4 — KI & Sprache

13. **KI-Umfang:** Volles Paket (Planung, proaktive Assistenz, Dialog + Wake-Word, Personas)  
14. **KI-Betrieb:** Flexible Cloud-Schicht mit Self-host-Pfad  
15. **Autonomie:** KI nur Vorschlag/Validierung — Mensch bestätigt  
16. **Sprache:** System-Speech/TTS zuerst; Wake-Word später als natives Modul

## Block 5 — Gamification, GUI, Release

17. **Gamification:** Alle Quellen von Anfang an einplanen (Aktivierung nur mit Nachweis)  
18. **Gewohnheiten:** Opt-in, lokal zuerst + Sync  
19. **GUI:** Umschaltbare Profile Beeline + Cockpit  
20. **Release/Community:** Kern zuerst, Community/Store gestaffelt

## Verbindliche Auflösungen der Zielkonflikte

- commonMain von Tag 1, UI/Geräte zuerst Android  
- Valhalla serverseitig + Cache jetzt; mobiler Offline-Eigenbau später  
- Gamification-Verträge offen, externe Earn/Auszahlung fail-closed bis Nachweis  
