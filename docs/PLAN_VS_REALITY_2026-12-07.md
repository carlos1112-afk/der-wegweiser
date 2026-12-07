# Plan vs. Realität — vollständiger Abgleich, 2026-12-07

Auftrag: Wie war der Plan am Anfang, was ist erreicht, was ist offen. Ehrlich, akribisch, evidenzbasiert.
Alle Tests in diesem Dokument wurden **in dieser Session real ausgeführt**, nicht aus Doku übernommen.

---

## 0. Testergebnisse dieser Session (echt gelaufen)

| Prüfung | Befehl | Ergebnis |
|---|---|---|
| Frontend-Build | `npm run build` | ✅ Exit 0, `index-BCSXtZ3G.js`, 1.46 s |
| Frontend-Tests | `npm test` | ✅ **445 passed**, 1 skipped, 11 todo (43 Suiten passed, 2 skipped) |
| Szenario-Suite | `npm run test:scenarios` | ✅ 57 passed, 11 todo (7 Suiten, 1 skipped) |
| Firestore-Rules | `npm run test:rules` | ✅ **18 pass, 0 fail** |
| Lint | `npm run lint` | ✅ 0 Fehler, 2147 Warnungen |
| Functions-Build | `npm --prefix functions run build` | ✅ Exit 0 |
| **Functions-Tests** | `npm --prefix functions test -- --runInBand` | ✅ **170 passed, 0 failed** (18/18 Suiten) — nach Fix am 2026-12-07, vorher 2 rot |

### Die zwei roten Tests — am 2026-12-07 behoben (Commit 8322063)

Beide waren echt, nicht in der Doku vermerkt, und sind jetzt gefixt + grün:

1. **Ledger-Doppelbuchung in ** — /
   schreibt Wallet + idempotenten -Beleg bereits atomar;
    schrieb zusätzlich einen zweiten Eintrag per  ohne ID
   (). Der zweite Schreibzugriff wurde entfernt.
2. ** Job-Leak** — der private Löschjob blieb nach Erfolg als
    zurück. Jetzt  nach erfolgreicher Bereinigung;
   der Tombstone in  blockt weiterhin late Worker.

### Die zwei roten Tests (historisch, wie sie aussahen)

1. `tests/voucherLedger.test.ts` — **doppelte Ledger-Buchung**
   ```
   expect(mockDb.paths('token_ledger/')).toHaveLength(1);
   Expected length: 1  Received length: 2
   Received: ["token_ledger/0f38cc19…", "token_ledger/undefined"]
   ```
   Ursache belegt: `redeemVoucher` (functions/src/index.ts:140ff) ruft
   `prepareWalletMutation` auf — das schreibt **selbst** einen Beleg nach
   `token_ledger` (functions/src/wallet/firestoreLedger.ts:22) — und schreibt
   danach einen **zweiten** Eintrag per `db.collection("token_ledger").doc()`
   ohne ID (index.ts:199ff). Der zweite landet im Mock als `token_ledger/undefined`.
   → Doppelbuchung im Ledger. Das ist ein **Geld-/Token-Integritätsbefund**, kein Kosmetikfehler.

2. `tests/accountDeletion.test.ts` — Löschjob wird nicht entfernt
   ```
   expect(mockJobData.has(uid)).toBe(false);  Expected: false  Received: true
   ```
   Der private Löschjob bleibt nach erfolgreicher Kontolöschung zurück.

**Wichtig:** `docs/OPEN_POINTS_ROUTING_2026-10-31.md` behauptet „18 Suiten / 165 Tests bestanden".
Das ist heute **nicht mehr wahr** (181 Tests, 2 rot). Entweder Regression oder die Doku war nie
auf diesem Stand. Nicht geklärt — als offener Punkt geführt.

---

## 1. Die Pläne, die es gab (drei parallele Stränge)

### Plan A — Master-Entwicklungsplan (`docs/entwicklungsplan_der_wegweiser.md`)
Vision: KI + Akku-Management + Hands-Free-Sprache + Stimm-Personas + Gamification.
5 Phasen: OLED/Beeline-HUD → PWA+Capacitor Background-GPS → Voice AI + Personas →
Gamification (+5/+5 Tokens) → native APK + Praxistest am Lenker.

### Plan B — Implementierungsplan (`docs/implementierungsplan_naechste_schritte.md`, 16.08.2026)
5 Phasen: echtes GPS → echte Routing-Engine (BRouter/OSRM/Mapbox) → echte BLE-Telemetrie →
OSM-Ladesäulen-Import → OLED/WakeLock/PWA/GitHub-Push.
Eigene ehrliche Bestandsaufnahme damals: GPS statisch 🔴, Routing „mathematischer Kreis" 🟡,
BLE Simulation 🟡, 3 Demo-Stationen 🟡, APK nicht eingerichtet 🔴, Wake-Word 🔴.

### Plan C — Routing-/Premium-Gates (`ROUTING_AI_COMPLETION_MASTERPLAN`, `OPEN_POINTS_ROUTING`)
Betreiber-Router, KI-Anbieter, Cloud Tasks/IAM, Wallet, Suchindex, private Artefakte,
End-to-End-Abnahme. Alles explizit als „vor Cloud-Freigabe erforderlich" markiert.

### Plan D — Sprint „Ehrlichkeit und Startfähigkeit" (der aktuelle)
M0 Evidence-Baseline → M1 Android/iOS-Kaltstart → M2 Placeholder entfernen →
P0-Negativtests (Stations-Upload, Offline, Premium-Gates, Menü-Einstiege).

---

## 2. Abgleich Plan A (Master-Entwicklungsplan)

| Phase | Plan | Realität | Evidenz |
|---|---|---|---|
| 1 OLED/Beeline-HUD | OLED Black Mode, Wake Lock, Display-Profile | **Teilweise.** `OledBlackMode.tsx` existiert, `useScreenWakeLock.ts` existiert und ist in App.tsx:211 verdrahtet. **Aber:** `navigator.wakeLock` existiert in Android WebView nicht → auf dem Zielgerät wirkungslos. Beeline-Auto-Wake 200 m nicht nachgewiesen. | `src/components/DisplayModes/OledBlackMode.tsx`, `src/hooks/useScreenWakeLock.ts`, `docs/CODE_REVIEW_BLOCKERS.md` #1 |
| 2 PWA + Capacitor BG-GPS | manifest, sw.js, background-geolocation | **Teilweise.** PWA-Manifest/SW vorhanden, Capacitor + `@capacitor/geolocation` installiert. **Aber:** kein nativer Foreground-Service → Hintergrund-GPS wird gedrosselt. | `package.json`, `AndroidManifest.xml` (0 `<service>`-Elemente) |
| 3 Voice AI + Personas | Wake-Word, proaktive Vorschläge, Personas | **Personas: ja** (`voiceGuidanceService.ts`: anna/tom/ben/franz). **Wake-Word: nein.** **Spracherkennung: tot** — `webkitSpeechRecognition` fehlt in beiden WebViews; `FloatingMicButton.tsx` fällt auf „nicht verfügbar" zurück. | `src/services/voiceGuidanceService.ts:3`, `src/components/AiAssistant/FloatingMicButton.tsx:32` |
| 4 Gamification +5/+5 | Hindernis melden, Token-Belohnung, Firestore-Sync | **Server-Fundament ja, Belohnungspfade nein.** Quiz/Rad/Gutschein sind serverseitig (App Check + Auth). Aber: Ad-Service leer, keine Offerwall-Verifikation, keine Fahrt-/Melde-Boni. Und: **Ledger-Doppelbuchung offen** (s. o.). | `functions/src/tokenRewards.ts`, `src/services/adService.ts`, `tests/voucherLedger.test.ts` |
| 5 Native APK + Lenker-Praxistest | APK bauen, am Lenker testen | **APK baut** (Debug, verifiziert). **Release-AAB/APK existieren nicht.** Lenker-Praxistest: nie durchgeführt. | `android/app/build/outputs/apk/debug/app-debug.apk` vorhanden; `bundle/release/` und `apk/release/` **fehlen** |

---

## 3. Abgleich Plan B (Implementierungsplan)

| Phase | Plan | Realität | Evidenz |
|---|---|---|---|
| 1 GPS | `useGeolocation` Hook, watchPosition, echter Marker | ✅ **Erledigt.** `useGeolocation.ts` mit Capacitor- und Web-Watch, Accuracy/Heading, Consent-Gate. Statische Berlin-Koordinate aus App.tsx entfernt. | `src/hooks/useGeolocation.ts:78,115`; `grep 52.52 src/App.tsx` → leer |
| 2 Routing-Engine | BRouter/OSRM, echte Radwege, Höhenprofil | **Code fertig, Betrieb nicht.** `computeFreeRoute`-Callable, Validierung, ContentHash, `elevationService`. **Aber:** `BROUTER_BASE_URL` ist leer, `routing_config/current` nicht gesetzt → Live-Aufruf scheitert zwangsläufig. | `functions/.env.der-wegweiser` (BROUTER_BASE_URL=), `docs/ROUTING_LOCAL_OPERATIONS.md` |
| 3 BLE-Telemetrie | 7 Hersteller-Parser, Auto-Detect, Fallback | **Code vollständig, Hardware nie getestet.** Parser für bafang, boschLdi, mahle, shimano, specialized, standardSig vorhanden; `@capacitor-community/bluetooth-le` installiert. Kein Test mit echtem E-Bike. | `src/services/ble/parsers/` (6 Dateien), `package.json:25` |
| 4 OSM-Import | Overpass-API, Merge-Logik, VerificationBadge | **Teilweise.** Overpass-Fetch vorhanden (`chargingStationImportService.ts:34`). **VerificationBadge fehlt** (nur ScannerModal + StationReviewModal). | `src/components/ChargingScanner/` — kein VerificationBadge |
| 5 OLED/PWA/GitHub | WakeLock, OLED, SW-Hardening, Push | **Teilweise** (s. Plan A Phase 1). GitHub-Push: ✅ erledigt (origin/main existiert, CI läuft). | `git remote -v`, CI-Runs |

---

## 4. Abgleich Plan C (Routing/Premium-Gates)

Aus `OPEN_POINTS_ROUTING_2026-10-31.md`, Status heute:

| Punkt | Doku-Stand | Realität heute |
|---|---|---|
| Betreiber-Router | kein Endpunkt konfiguriert | ❌ **immer noch leer** (`BROUTER_BASE_URL=`) |
| KI-Anbieter/Modell | nicht bestätigt | ❌ **immer noch leer** (`ROUTE_AI_PROVIDER=`, `ROUTE_AI_MODEL=`) |
| Zusätzlicher Router (ORS) | Adapter da, Zugang ungeprüft | ❌ unverändert |
| Deployment | `result: []` (nichts deployed) | ✅ **behoben 2026-12-07**: Functions + Hosting deployed, Endpoints 404→400 |
| Cloud Tasks/IAM/Scheduler | Code da, ungeprüft | ⚠️ Functions deployed, Queue-Zustellung nicht geprüft |
| Firebase Auth/App Check | Handler prüfen, echte Tokens ungeprüft | ⚠️ **jetzt belegt:** Server erzwingt App Check, Client hat **keinen** `VITE_APPCHECK_SITE_KEY` → Live-Route endet in „Unauthenticated" |
| Wallet/Abo | implementiert, Cloud-Test offen | ❌ kein Testkonto; **Ledger-Doppelbuchung** neu gefunden |
| Suchindex | Eventtrigger, kein Backfill | ⚠️ Trigger deployed (indexPoiDestination etc.), Backfill nie gelaufen |
| Private Routenartefakte | Pfade da, Zugriffssperren ungeprüft | ❌ ungeprüft |
| Manuelle E2E-Abnahme | nicht geprüft | ❌ nie durchgeführt |

---

## 5. Abgleich Plan D (Sprint Ehrlichkeit/Startfähigkeit)

| Punkt | Status | Evidenz |
|---|---|---|
| M0 Evidence-Baseline | ✅ | `docs/evidence/baseline/` |
| M1 Android Kaltstart | ✅ **5/5 ohne Crash**, Burger-Menü + 3D-Gate live | `docs/evidence/m1/android-start.md`, `coldstarts.log` |
| M1 iOS Kaltstart | ❌ **leere Vorlage**, kein Gerät, kein Signing | `docs/evidence/m1/ios-start.md` (nur Checkboxen) |
| M2 Placeholder entfernt | ✅ Elevation/Akku-Fakes weg | `ElevationRibbon.tsx:156` zeigt „--- m"; kein `remainingWh \|\| 80` mehr |
| P0-06 Stations-Upload | ⚠️ **nur Code-Audit**, kein Emulator-Lauf; ungültige URL ungeprüft | `docs/evidence/p0/station-upload.md` |
| P0-09 Offline | ⚠️ Doku sagt „nicht geprüft" — **ich habe es live geprüft** (M1): kein Crash, Fehler abgefangen | `docs/evidence/m1/android-start.md` (Offline-Sektion) |
| P0-10 Premium/3D-Gate | ⚠️ Doku: nur Unit-Tests. **Live geprüft:** Gate greift („KI-Premium ist noch nicht freigegeben") | `docs/evidence/m1/3d-gate.png` |
| P0-11 Menü-Einstiege | ⚠️ Doku: nur Code-Prüfung. **Live geprüft:** „ROUTING (FREI) (DEMO)", „LOUNGE: GLÜCKSRAD (BETA)" | `docs/evidence/m1/menu-burger-final.png` |

---

## 6. Doku-Behauptungen, die die Realität nicht deckt

Das ist der Kern der „Ehrlichkeit"-Frage — drei Dokumente behaupten mehr, als belegbar ist:

1. **`docs/V2_REIFUNG_DOKUMENTATION.md`** behauptet „47/50 QA PASS (50/50 Host verified)"
   und verweist auf `docs/TEST_SUITE_50_REPORT.md`.
   → **Diese Datei existiert nicht.** Die 50 Testfälle sind nirgends aufgeführt. Unbelegbar.

2. **`docs/audits/MASTER_RELEASE_RECORD_1.0.md`** behauptet signierte Artefakte mit
   SHA-256-Prüfsummen (`app-release.aab` 4,6 MiB, `app-release.apk` 4,8 MiB).
   → **Beide Dateien existieren im Repo nicht.** `android/app/build/outputs/bundle/release/`
   und `.../apk/release/` sind leer. Die Prüfsummen sind nicht nachprüfbar.

3. **`docs/audits/final_release_readiness_audit.md`** vergibt „96/100 — RELEASE READY: JA"
   und „keine weiteren Code-Änderungen erforderlich".
   → Steht im direkten Widerspruch zu `CODE_REVIEW_BLOCKERS.md` (kein Foreground-Service,
   Web Bluetooth tot, Sprachsteuerung tot, Moderationsweg fehlt) und zu den 2 roten
   Functions-Tests von heute.

Diese drei Dateien sind historisch (Aug/Sep 2026) und laut `STATUS.md` ausdrücklich
„historisch und ersetzt". Sie sollten trotzdem nicht als Beleg zitiert werden — sie sind es nicht.

---

## 7. Was wirklich offen ist (priorisiert)

### Blocker für Betrieb/Store
1. **Ledger-Doppelbuchung** in `redeemVoucher` — Token-Integrität. 2 rote Tests.
2. **Kein Foreground-Service** — 0 `<service>`-Elemente im Manifest, kein nativer Code.
   Damit ist Hintergrund-Navigation (Kernversprechen + Play-FGS-Erklärung) nicht erfüllt.
3. **App Check im Client fehlt** (`VITE_APPCHECK_SITE_KEY`) → jedes Callable endet in
   „Unauthenticated". Betrifft Routing, Lounge, Key-Broker.
4. **Kein Betreiber-Router** (`BROUTER_BASE_URL` leer) → Free-Routing kann selbst mit
   App Check keine Route berechnen.
5. **iOS M1 komplett offen** — kein Gerätetest, kein Signing, leere Vorlage.

### Funktional unfertig
6. Web Bluetooth + Sprachsteuerung in beiden WebViews nicht verfügbar (toter Code).
7. Moderationsweg für gemeldete Inhalte nicht bedienbar (`content_reports` read:false).
8. VerificationBadge fehlt; OSM-Import ohne Merge-/Dedup-Nachweis.
9. 11 bekannte Lücken als `it.todo` (Telemetrie-Aggregator, Reichweiten-Vorhersage,
   Akku-Stufen, Stations-Filter, GPX-Höhen, Scanner-Position, Offline-Korridor u. a.).

### Doku-Schulden
10. `TEST_SUITE_50_REPORT.md` fehlt (verwiesen, nicht vorhanden).
11. Release-Record behauptet Artefakte, die es nicht gibt.
12. `OPEN_POINTS_ROUTING` behauptet 165 grüne Functions-Tests — heute 181 mit 2 rot.

---

## 8. Fazit

Der **Code** ist deutlich weiter als die drei „Release Ready"-Dokumente vermuten lassen
(GPS, BLE-Parser, Routing-Vertrag, Consent, Rules sind solide). Aber der **Betrieb** ist
es nicht: keine Betreiber-Konfiguration, kein App-Check-Client-Key, kein Foreground-Service,
kein iOS-Nachweis. Und die **Doku** ist an drei Stellen optimistischer als die Realität —
inklusive zwei roter Tests, die niemand vermerkt hat.

Ehrlich formuliert: Der Sprint „Ehrlichkeit und Startfähigkeit" hat genau das erreicht, was
sein Name sagt — die App startet ehrlich und zeigt keine Fake-Werte mehr. Was noch fehlt,
ist die **Betriebsreife**, nicht die Startfähigkeit.
