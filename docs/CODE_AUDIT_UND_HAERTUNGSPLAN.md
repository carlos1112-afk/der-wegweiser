# Code-Audit & Härtungsplan — Der Wegweiser v3

Stand 2026-12-18, Europe/Berlin. Worktree hot-chinchilla. Basis: vollständige Lesung aller 51 Kotlin-Dateien
unter native/ (commonMain, androidMain/jvmMain, androidApp, server) plus Tests. Keine Schätzung aus dem Gedächtnis.
Regeln: Implementiert != fertig, fehlende Evidenz = nicht geprüft, kein Commit ohne Anforderung, keine Secrets.

## 0. Kernbefund (ehrlich)

Mehrere Schichten sind als Code + Tests vorhanden, aber **nicht in die App bzw. die Server-Routen verdrahtet**:

- androidApp/src/main nutzt **weder** AndroidSpeechPort **noch** AndroidBlePort **noch** SpeechCommandParser
  **noch** NavigationTracker. MainActivity ist eine Shell mit drei Buttons; hasFix ist hart auf false.
- NavigationForegroundService ruft AndroidLocationPort.requestUpdates mit **leerem Callback { }** auf —
  Location-Fixes werden verworfen, nicht getrackt, nicht angezeigt.
- ConsentPort, WalletPort, RouteArchivePort, AuthPort haben **keinerlei Verwendung** außerhalb ihrer Definitionen
  und der NotConfigured-Skizzen. Die Skizzen werden in Application.kt nicht einmal instanziiert.
- PostgresLedgerRepository und ServerLedgerWriter werden **nur in Tests** benutzt, nie in einer Produktivroute.
- IndoorBikeDataCodec liefert powerWatts, aber BikeMetrics hat **kein Power-Feld**; AndroidBlePort verwirft die Leistung.

Das heißt: Der Plan-Zähler (11/13) misst Verträge/Belege, nicht die verdrahtete App. Diese Lücken sind der
eigentliche "inkonsistente Code", der gehärtet und harmonisiert werden muss.

## A. Sofort schließbar OHNE Hardware (Code + Tests)

### A1 — Power-Metrik harmonisieren  [S]
- Dateien: core/device/DevicePorts.kt (BikeMetrics), app/device/AndroidBlePort.kt.
- Defekt: Codec parst Leistung (W), BikeMetrics hat kein powerWatts; readSupportedMetrics mappt nur Kadenz/Speed/Batterie.
- Maßnahme: BikeMetrics.powerWatts: MetricValue (Default unknown) ergänzen; in readSupportedMetrics aus Measurement übernehmen.
- Abnahme: Unit-Test Codec->BikeMetrics erhält powerWatts known; allUnknown bleibt unknown.

### A2 — Batterie-Sentinel-Crash  [S]
- Datei: app/device/AndroidBlePort.kt (onServicesDiscovered / maybeFinish).
- Defekt: Fehlt die Battery-Characteristic, wird battery=-1 gesetzt und dann MetricValue.known(-1.0,"%") gebaut.
  BikeMetrics.init erzwingt 0..100 -> IllegalArgumentException statt "unknown".
- Maßnahme: Fehlende Battery -> MetricValue.unknown; Sentinel -1 entfernen; maybeFinish nur mit gültiger Batterie oder unknown.
- Abnahme: Unit-Test "fehlende Battery-Characteristic liefert unknown, kein Crash".

### A3 — GATT-Callbacks API 33+  [M]
- Datei: app/device/AndroidBlePort.kt.
- Defekt: Nur die deprecated Overloads onCharacteristicChanged(gatt,char) / onCharacteristicRead(gatt,char,status)
  überschrieben. Ab API 33 ruft das Framework die neuen Overloads (mit value/status-Param) -> Notifications/Reads
  werden auf modernen Geräten nie verarbeitet.
- Maßnahme: Beide Overloads implementieren und auf eine gemeinsame Parse-Logik führen; @Suppress gezielt.
- Abnahme: Logik-Test mit Fake-Gatt (beide Pfade), plus Emulator-Log sobald BLE-Strecke läuft.

### A4 — AI-Confirm härten  [M]
- Datei: server/routes/AiRoutes.kt (pendingProposals).
- Defekt: Prozesslokale ConcurrentHashMap ohne TTL, ohne Nutzerbindung, ohne Nonce. Neustart verliert Proposals;
  jobId ist nicht an einen Nutzer gebunden; kein Ablauf.
- Maßnahme: PendingProposalStore-Port + In-Memory-Impl mit Expiry (z.B. 5 min), User-Scoping, Single-Use (bereits remove).
  Confirm prüft Nutzer + Nicht-Abgelaufen + exakte Payload.
- Abnahme: Server-Tests: abgelaufenes Proposal -> forbidden; fremder Nutzer -> forbidden; Replay -> unknown_proposal.

### A5 — Prompt-Injection-Guard einordnen  [S]
- Datei: core/ai/SchemaSafeOrchestrator.kt (containsDangerousInstruction).
- Defekt: Naive Substring-Blacklist, trivial umgehbar (Leerzeichen/Unicode/Paraphrase). Scheinsicherheit.
- Maßnahme: Als Defense-in-D-depth dokumentieren; echte Grenze bleibt Schema-Validierung + keine Tool-Ausführung.
  Tests für Bypass-Fälle ergänzen, die zeigen, dass Schema trotzdem greift.
- Abnahme: Tests "umgangene Blacklist wird dennoch durch Schema/No-Tools gestoppt".

### A6 — Wallet verdrahten  [M]
- Dateien: server/Application.kt, neue server/routes/WalletRoutes.kt, db/PostgresLedgerRepository.kt.
- Defekt: WalletPort/PostgresLedgerRepository nicht in Routen; migrate() wird beim Start nie aufgerufen.
- Maßnahme: Bei konfigurierter DB migrate() starten; read-only GET /v1/wallet/balance?userId= über WalletPort->Ledger.
  Schreibpfad bleibt ServerLedgerWriter (fail-closed), keine Client-Buchung.
- Abnahme: Server-Test mit Postgres: balance liest geschriebene Zeile; not_configured -> 503.

### A7 — Consent/Opt-in implementieren  [M]
- Dateien: core/data/RepositoryPorts.kt (ConsentPort), neue Server-Impl + Tabelle, Gamification-Sync-Gate.
- Defekt: ConsentPort ohne Implementierung/Speicher/UI; Opt-in für rideHistory/personalization/communitySync/analytics fehlt.
- Maßnahme: Postgres-Consent-Adapter + GET/PUT /v1/consent; Sync nur bei hasOptIn=true (fail-closed).
- Abnahme: Server-Test: ohne Opt-in kein Sync; mit Opt-in Sync; Widerruf stoppt.

### A8 — Routen-Archiv + Cache-TTL  [M]
- Dateien: core/routing/RouteCache.kt, server/routing/RoutingService.kt, RouteArchivePort-Impl.
- Defekt: RouteCache ohne TTL (Funkloch-Cache kann veraltete Route ewig liefern); RouteArchivePort ohne Persistenz.
- Maßnahme: TTL im Cache; Postgres-Archiv für validierte Routen; nur validierte speichern (bestehende Regel).
- Abnahme: Tests: TTL-Ablauf entfernt Eintrag; Archiv speichert/liest validierte Route; Luftlinie wird nie archiviert.

### A9 — Mehr-Engine-Fallback-Test  [S]
- Datei: server/src/test/.../RoutingAndAiRouteTest.kt (oder neu).
- Defekt: Nur "no engines" getestet; Valhalla-Fehler -> BRouter-Erfolg nicht abgedeckt.
- Abnahme: Test mit zwei Fake-Engines: erste Failure, zweite Success -> Success; beide failure -> all_engines_failed.

### A10 — Fehlerleck in StatusPages  [S]
- Datei: server/Application.kt.
- Defekt: ErrorBody.message = cause.message kann interne Details (SQL, Pfade) leaken.
- Maßnahme: Generische Client-Meldung, Detail nur ins Log.
- Abnahme: Test: Exception -> Antwort enthält keinen internen Detailstring.

### A11 — TTS-Init-Race  [S]
- Datei: app/device/AndroidSpeechPort.kt (ensureTts/speak).
- Defekt: speak() liefert false, solange ttsReady noch nicht gesetzt (asynchrone Init) — erster Befehl stumm.
- Maßnahme: Init-Status abwarten oder speak queued bis ready; klarer Unavailable-Grund.
- Abnahme: Test/Emulator-Log: erster speak nach Init erfolgreich oder ehrlicher Grund.

### A12 — Auth-Seam + Identität  [M]
- Dateien: core/data/RepositoryPorts.kt (AuthPort), Application.kt, AI/Wallet-Routen.
- Defekt: Keine Nutzeridentität; AI-Confirm/Wallet nicht an Nutzer gebunden.
- Maßnahme: AuthPort-Seam mit klar markierter Dev-Identität; userId durch Confirm/Wallet reichen. Echter Provider = D2.
- Abnahme: Tests: Confirm/Wallet lehnen ohne/ mit falscher Identität korrekt ab.

## B. Logik schließbar, echte Abnahme hardware-/emulatorblockiert

### B1 — HUD-State echt verdrahten  [M]
- Datei: app/MainActivity.kt.
- Defekt: hasFix = false hartkodiert; rideStarted nicht an FGS-LifeCycle gekoppelt; HUD zeigt nie "navigating".
- Maßnahme: LocationPort -> SharedState (Fix vorhanden?) + FGS-Status -> HudProfiles.rideState.
- Schließbar: Verdrahtungslogik + Emulator-UI-Dump (geo fix). Echter GPS-Fix/Genauigkeit = C3.

### B2 — FGS verarbeitet Fixes  [M]
- Datei: app/device/NavigationForegroundService.kt.
- Defekt: requestUpdates { } verwirft Fixes; Notification-Text statisch "Warte auf Standort".
- Maßnahme: Fixes an NavigationTracker + SharedState; Notification zeigt Restdistanz/offRoute.
- Schließbar: Logik + Emulator. Feldgenauigkeit/Hintergrund = C3.

### B3 — Sprach-Dispatch verdrahten  [M]
- Dateien: app/MainActivity.kt, SpeechCommandParser (vorhanden).
- Defekt: SpeechPort nicht instanziiert; kein Mic-Button; Parser-Befehle (Start/Stopp/Zoom/Status/Cancel) ohne Aktion.
- Maßnahme: Mic-Button -> listenOnce -> Parser -> Aktionen (FGS start/stopp, Zoom, Statusanzeige).
- Schließbar: Dispatch-Logik unit-testbar. Erkennung selbst = C1.

### B4 — BLE im UI  [M]
- Dateien: app/MainActivity.kt, AndroidBlePort.
- Defekt: Trainer-Scan/Metriken nicht im UI nutzbar.
- Maßnahme: Scan-Button + Metrik-Anzeige (Speed/Kadenz/Power/Batterie) über AndroidBlePort.
- Schließbar: UI-Logik. Funk = C2.

## C. NICHT schließbar ohne Hardware/funktionierenden Emulator

- C1 Mikrofon-End-to-End: Emulator-Build hat kein Audiobackend (pa/alsa fehlen), injectAudio ohne Konsument, Crash.
- C2 BLE-Funk-End-to-End: Netsim-Advertisements erreichen den Gast-Scan nicht; kein GATT-Connect.
- C3 GPS-Feldgenauigkeit, Hintergrund/Screen-off/Berechtigungsentzug/Akku/Fahrtende.
- C4 Lenker-/Sonnenlicht-/Fahrtwind-/Accessibility-Usability (W6-Gate).
- C5 Wake-Word: WakeWordGate.AVAILABLE=false; Implementierung + Treffer-Test offen.

## D. Externe Entscheidung / Provider nötig (kein reiner Code)

- D1 Echter AI-Provider + Key + Region + Kostenlimit (Stub bleibt bis dahin).
- D2 Auth-Provider (Firebase -> eigener EU-VPS/Postgres).
- D3 Auszahlungs-/Ad-/Offerwall-/Partner-Verträge + Compliance (Quellen bleiben unavailable).
- D4 Postgres-Produktivdeployment, Monitoring, Backup-Restore-Probe, Kill-Switch, Kostenlimits (W7).
- D5 Karten-Tiles / Offline-SDK-Lizenzen (Mapbox/HERE/TomTom) + Valhalla-mobil-Reife.

## Testabdeckungs-Lücken (zusätzlich zu A9)

- NavigationTracker/RouteCache: durch W2RoutingCoreTest abgedeckt (offRoute, cache). Gut.
- RoutingService Mehr-Engine-Fallback: fehlt (A9).
- AndroidBlePort GATT-Logik (Batterie/Notify/API33): keine Tests (A2/A3).
- Consent/Wallet/Archive/Auth: keine Tests, da nicht implementiert (A6/A7/A8/A12).
- AndroidSpeechPort Dispatch/TTS-Init: keine Tests (A11/B3).

## Reihenfolge (Commitment = Reihenfolge, keine Zeit)

1. A1,A2,A3 (BLE-Konsistenz, crash-frei) -> 2. A4,A5,A10,A12 (Server-Härtung) ->
3. A6,A7,A8,A9 (Wallet/Consent/Archiv/Routing) -> 4. A11,B1,B2,B3,B4 (UI-Verdrahtung) ->
5. C/D erst mit Hardware/Provider/Entscheidung. Jeder Schritt mit Test + ehrlichem Report (Befehl/Rohausgabe/belegt/nicht belegt).

## Was dieser Plan NICHT tut

- Keine C-Punkte als erledigt markieren. Keine D-Punkte ohne Vertrag/Key. Kein Commit ohne Anforderung.
- package-lock.json und vorbestehende .gitignore nicht blind mitcommitten. Keine Secrets ins Repo.
