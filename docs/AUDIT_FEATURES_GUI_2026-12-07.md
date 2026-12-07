# Feature- und GUI-Audit — 2026-12-07

Repo: `der-wegweiser-pr116-coderabbit`, Branch `sprint/ehrlichkeit-startfaehigkeit` @ `96a1802`
Audit-Modus: nur lesen/prüfen/dokumentieren (Bibel der Schande). Jede Zeile mit Dateipfad oder Tool-Output belegt.

## 1. Zusammenfassung

Die App ist ein konsistent ehrlich gates System: Alle nicht freigeschalteten Features sind im Code fail-closed (Premium-Routing wirft explizit „not released", client-seitige Token-Vergabe ist deaktiviert, Ad-Service leer bis Provider existiert) und im UI mit „DERZEIT NOCH NICHT FREIGESCHALTET" gekennzeichnet. Die live tragfähigen Kernpfade sind Auth (Firebase, live bis Google-Signin verifiziert), 2D-Karte (MapLibre), Lounge (Firebase-Callables mit Server-Verifikation) und der Stations-Scanner. Die Hauptlücken liegen nicht im Client, sondern beim Deployment- und Backend-Stand: Functions-Deploystatus ungeprüft, Elevation-Backend liefert HTML, und der vollständige Auth-Loop (Konto-Redirect) ist nie mit einem echten Test-Konto gefahren.

## 2. GUI-Routing-Map

Kein react-router, kein URL-Routing: navigation ist reiner React-State in `src/App.tsx` (~30 `useState`-Flags, Zeilen 88–293) plus `UILayoutContext` für Drawer/Suche. Alle Screens sind Modals/Overlays über einem Karten-Hauptbildschirm.

```
Start (Consent-Modal, erster Lauf)          ConsentModal.tsx  [live verifiziert: M1]
 └─ Hauptmenü / StartScreen                 StartScreen/      [live: ui-hauptmenue-dump.xml]
     ├─ KI-Routenplanung „heute"   -> gesperrt (App.tsx handleRegenerateRoute -> Notice)
     ├─ Einfache Routenplanung     -> Suche + FreeRouteService (Demo)
     ├─ Erweiterte Routenplanung   -> AdvancedRoutePlanner, Premium-Gate
     ├─ Karte öffnen               -> MapView (MapLibre 2D)     [live: M1]
     │    ├─ 3D-Terrain-Toggle     -> Pitch/DEM (free) bzw. Cesium-Premium-Themes
     │    │                          Premium-Themes: gate „KI-Premium nicht freigegeben"
     │    │                          [live: M1 3d-gate.png]
     │    └─ ElevationRibbon       -> open-meteo (demo)
     ├─ Burger-Drawer (Settings-Trigger)    [live: menu-burger-final/lounge.png]
     │    ├─ ROUTING (FREI) (DEMO)  -> BurgerMenu.tsx:92
     │    ├─ GPX Import             -> GpxImportModal
     │    ├─ DEMO-FAHRT             -> Simulations-Route
     │    ├─ KI HEUTE-TOUR          -> gesperrt
     │    ├─ E-Bike verbinden       -> BLE (parsers: bosch/bafang)
     │    ├─ LADESÄULEN-SCANNER     -> ScannerModal   [live: ui-scanner-dump.xml]
     │    ├─ LOUNGE: GLÜCKSRAD (BETA) -> LoungeModal  [live: ui-lounge-dump.xml]
     │    ├─ Anticipation/Voice/Analytics/Bosch
     │    └─ AGB & Datenschutz      -> LegalModal
     ├─ Log in                     -> AuthModal (Google/Apple/MS/FB/X/Gast)
     │                               [live: bis Google-Signin-Seite, M1-Thread]
     └─ Cockpit-artige Fragmente   -> VoiceSettings/Analytics-Modals (einzeln, kein zentrales Cockpit)
```

## 3. Feature-Matrix (Code-Ebene, Stand 96a1802)

| Feature | Status | Evidenz | Bekannte Lücken |
|---|---|---|---|
| Auth (6 Provider + Logout) | **beta** | `src/services/authService.ts:57–171` (signInWithPopup ×5, signOut); live bis Google-Signin (M1-Evidenz `oauth-google.png`) | Voller Loop (Konto→Redirect→State) nie live; Apple/MS/FB/X-Provider nie live getestet |
| 2D-Karte (MapLibre) | **beta** | `src/components/Map/MapView.tsx` (vollständige MapLibre-Init, Themes, Layer); live M1 | Keine echten Geräte-Tests; Offline-Kacheln nur Cache-Limit-Logik |
| Routing Free | **demo** | `src/services/freeRouteService.ts:12` → Callable `computeFreeRoute`, Validierung + ContentHash; Functions-Implementierung `functions/src/` vorhanden | **Backend deployed 2026-12-07** (Endpoints 404 zu 400; `docs/evidence/deploy/`); Live-Test läuft bis zum Server, aber App-Check-Gate: `VITE_APPCHECK_SITE_KEY` fehlt im Client, Antwort 'Unauthenticated', fail-closed korrekt (`docs/evidence/deploy/live-route-verification.md`); beta erst nach Key-Setup |
| Routing Premium/KI | **disabled** | `functions/src/vertexRouting.js`: „Legacy routing is closed…premium jobs are not released"; UI-Gate App.tsx `handleRegenerateRoute` | Bewusst zu; Wallet/Refund-Pfade offen |
| Routing Offline | **disabled** | `src/config/features.ts:53–54` (`routingOffline` disabled); kein Offline-Router im Code | Fallback-Konzept fehlt komplett |
| 3D/Cesium Premium | **disabled** | `functions/src/issueCesiumIonToken.ts` existiert; Client-Gate fail-closed; live: „KI-Premium ist noch nicht freigegeben" (M1) | Premium-Themes ohne Freigabe; Cesium-Kosten/Nutzung ungeprüft |
| loungeWheel (Glücksrad) | **beta** | `src/components/ChargeAndEarn/LoungeModal.tsx:305–516`: 5 Callables (getTokenQuizChallenge, getTokenWheelStatus, spinTokenWheel, submitTokenQuizAnswer, redeemVoucher), alle `enforceAppCheck: true` serverseitig (`functions/src/tokenRewards.ts:205`); live UI lädt (ui-lounge-dump.xml) | Spins nie mit echtem User; Gutscheine-Partnerbestätigung offen |
| loungeQuests | **demo** | `features.ts:72` demo; UI-Texte lokal | Server-Integrität der Quests offen |
| loungeVouchers | **demo** | `features.ts:83` demo; redeemVoucher-Callable existiert | Partner Bestätigung offen |
| Token-Ledger | **production-fail-closed** | `dataRepository.ts` addTokens **wirft explizit** („client-issued rewards are disabled"), deductToken gibt false; getTokenAccount purged localStorage (`tokens_${userId}` wird entfernt) | Kein Risiko der Client-Manipulation — korrekt gelöst |
| Scanner / Stations-Upload | **beta** | `ScannerModal.tsx` (Formular, KI-Stecker, Foto optional); `dataRepository.addChargingStation` → Firestore `setDoc` (Zeile 185) + localStorage-Cache | photoUrl: lokaler Pfad ohne Storage-Upload-Sichtnachweis; Validierung nur clientseitig sichtbar |
| Elevation | **demo** | `elevationService.ts:29–40` open-meteo direct/proxy, Fehler abgefangen; Ribbon zeigt „--- m"/„unbekannt" ohne Fake-Werte (`ElevationRibbon.tsx:156`) | Backend lieferte im Test HTML statt JSON (M1-Log); Endpunkt-Konfiguration offen |
| Akku-Schätzung | **disabled** | `features.ts:94` disabled; `remainingWh || 80`-Fallback **entfernt** (grep: keine Treffer mehr); EmergencyRangeModal zeigt „Restenergie unbekannt" statt Fake | Bewusst deaktiviert |
| AdService (Rewarded Ads) | **disabled (fail-closed)** | `src/services/adService.ts:11–15`: `SPONSOR_ADS = []`, „Fail-closed until a real rewarded-ad provider" | Provider existiert nicht |
| Voice-Guidance | **beta** | `voiceGuidanceService.ts`: Web Speech Synthesis + localStorage-Settings | Keine Backend-Abhängigkeit; Geräte-Test offen |
| Weather | **beta** | `weatherService.ts:36` open-meteo direct | Key-Strategie „server-only" im Kommentar, aber direct-URL wird genutzt |
| Consent/DSGVO | **production** | `ConsentModal.tsx` + `consentService` (Revision-Check in freeRouteService, §25 TDDDG-Kommentare); live verifiziert (M1 start-1.png) | — |
| BLE Telemetrie | **demo** | `src/services/ble/parsers/` (boschLdiParser, bafangParser etc.), dokumentierte Specs | Keine echten Geräte-Tests |

## 4. State-Management-Befund

- **Keine State-Library** (kein zustand/redux/jotai in package.json): Zustand lebt in ~30 useState-Hooks in `App.tsx` + einem `UILayoutContext`. Für diese App-Größe vertretbar, aber die Modal-Flut (13+ Flags) ist die Wartungslast.
- **Sichere Server-Seiten:** Token (Firebound via Callables, client-addTokens wirft), Premium-Keys (Firebase Callables, enforceAppCheck), Routing (Callable + ContentHash-Verifikation).
- **Lokale Zwischenschichten mit Bedacht:** `dataRepository.ts` cached Stationen/Preferences/Memory in localStorage (Keys `der_wegweiser_stations`, `pref_${uid}`, `memory_${uid}`) **und** schreibt Firestore (`setDoc`, Zeile 185/243): lokale Kopie ist Cache, Server ist Source. Routes: `saveRoute` versucht lokal + Firestore.
- **IndexedDB** nur für Streckenarchiv (`indexedDbArchiveStore.ts`), wie dokumentiert.
- **Diskretions-Risiko (gering):** `createdByUserId: UserIdentity.getUserId()` als Client-ID im Stations-Payload: ohne server-seitige Verifikation nur ein Bezeichner, keine Autorität. Firestore-Rules (`firestore.rules`) nicht in diesem Audit geprüft.

## 5. Empfohlene nächste Schritte (priorisiert)

1. **Live-Route-Durchlauf (Free):** computeFreeRoute einmal real aufrufen (Emulator hat konsistente Firebase-Config), damit `routingFree` von demo → beta upgrading ist. Kleiner Aufwand, großer Ehrlichkeitsgewinn.
2. **Auth-Loop vollständig schließen:** Test-Google-Konto im Emulator, Redirect-Return verifizieren → Auth von beta → production-Kandidat.
3. ~~**Functions-Deploy-Status belegen**~~ → **erledigt 2026-12-07: Functions NICHT deployed** (Endpoints 404, kein CI-Deploy-Pfad, firebase-CLI ohne Login; Details `docs/evidence/audit/firebase-deploy-status.md`). Nächster Schritt: Firebase-Login/Service-Account bereitstellen, CI npm-ci-Fehler beheben, dann explizites Deploy durch den Fürsten.
4. **Elevation-Endpunkt klären:** open-meteo direct liefert im Testumfeld HTML: Proxy-Konfiguration oder bewusste Demo-Kennzeichnung.
5. **iOS M1 nachholen** (`ios-start.md` bleibt offene Vorlage).
6. **Settings-Cockpit konsolidieren** (optional): Voice/Analytics/Legal sind einzeln erreichbar; ein zentrales Cockpit wäre UX-Gewinn, kein Gate-Risiko.
7. **Firestore-Rules auditieren** (`firestore.rules` existiert, war nicht Gegenstand dieses Audits).

## 6. Geprüft vs. offen

**Geprüft (dieser Audit):** Routing-Struktur, Feature-Matrix im Code, alle Services mit Datenquellen, functions/src auf Implementierungen, State-Lagen, Live-UI (Hauptmenü, Drawer-Labels, Lounge, Scanner, Auth-Modal via uiautomator-Dumps in `docs/evidence/audit/`).

**Nicht geprüft:** ~~Deploy-Status der Firebase Functions~~ (geprüft: nicht deployed, `firebase-deploy-status.md`), firestore.rules-Inhalt, echte Geräte (nur Emulator), Backend-Responses unter Last, BLE mit Hardware, iOS komplett, vollständiger Auth-Konto-Loop.
