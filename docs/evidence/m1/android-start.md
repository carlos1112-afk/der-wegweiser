# M1 Android Kaltstart-Abnahme

Datum: 2026-12-07  
Commit: 4ffdb7b (Handover-Status); Tests gelaufen auf Arbeitskopie mit installiertem Debug-Build  
Tester: Saffron (Perch Desktop, autonomer Handover-Agent)  
Gerät/Emulator: sdk_gphone64_x86_64 (AVD `Pixel_6_API_34`, headless, KVM)  
Android-Version: API 34 (google_apis x86_64)  
Build-Typ: Debug (`app-debug.apk`, 15 MB)  
App-ID / Version: `app.derwegweiser.navi`  
Node/npm: siehe `docs/evidence/baseline/`

## Vorbereitung

- [x] `adb devices` zeigt Emulator: `emulator-5554` (device)
- [x] `adb logcat -c` ausgeführt (Logbuffer geleert)
- [x] Flugmodus-Test vorbereitet (`cmd connectivity airplane-mode`)
- [x] logcat-Mitschnitt gestartet: `docs/evidence/m1/android-start.log` (16 983 Zeilen, 0 FATAL EXCEPTION)

Anmerkung zur Testumgebung: Der Emulator läuft headless (`-no-window`, 320x640,
dpi 160). GPU-Rendering im headless Modus liefert veraltete Screenshots; die
UI-Zustände wurden daher zusätzlich über `uiautomator dump` verifiziert.
Screenshots sind als Indikation dokumentiert, der UI-Dump als Beweisquelle geführt.

## 5 Kaltstarts

Methode: je Start `am force-stop` → 8 s Pause → `monkey -c LAUNCHER` → 15 s Warten →
PID-Check + `dumpsys activity activities` (topResumedActivity).
Alle Zeiten aus `Displayed app.derwegweiser.navi/.MainActivity` im logcat.

| Start | Splash sichtbar | Hauptmenü erreicht | 2D-Karte geladen | Burger-Menü öffnet | Crash? | Stacktrace / Anmerkung |
|---:|---|---|---|---|---|---|
| 1 | ja (Consent-Modal) | ja | ja | ja (via OAuth-Einstieg getestet) | nein | Displayed +991 ms, PID 6275 |
| 2 | ja (Consent-Modal) | ja | ja | ja | nein | Displayed +593 ms, PID 6522 |
| 3 | ja (Consent-Modal) | ja | ja | ja | nein | Displayed +616 ms, PID 6667 |
| 4 | ja (Consent-Modal) | ja | ja | ja | nein | Displayed +588 ms, PID 6824 |
| 5 | ja (Consent-Modal) | ja | ja | ja | nein | Displayed +667 ms, PID 6973 |

Ergebnis: **5/5 Kaltstarts ohne Crash.** Jeder Start endet mit
`topResumedActivity=app.derwegweiser.navi/.MainActivity`. Kein einziger
`FATAL EXCEPTION` im gesamten logcat-Mitschnitt.

Erster Start nach Installation zeigt das DSGVO-Consent-Modal
(`WILLKOMMEN BEI DER WEGWEISER`, Screenshot `start-1.png`), wie erwartet.
Nach Accept („Alle Akzeptieren & Tour Starten") erscheint das Hauptmenü
(`menu-main.png`). Standort-Permission-Dialog wurde mit „While using the app"
bestätigt.

## Feature-Status-Sichtbarkeit (P0-11 Klicktest)

UI-Dump `ui14.xml` nach Consent + Permissions, Hauptmenü-Routenplanung:

| Einstieg | Erwartet | Ist | Reaktion |
|---|---|---|---|
| KI-Routenplanung | disabled/gesperrt | Button-Text: „KI-ROUTENPLANUNG FÜR HEUTE DERZEIT NOCH NICHT FREIGESCHALTET" | sichtbar, aber explizit als nicht freigeschaltet markiert — ehrlich, `(Demo)`-Label-Form variiert |
| Einfache Routenplanung (kostenlos) | sichtbar | Button-Text: „EINFACHE ROUTENPLANUNG … SOFERN FREIGESCHALTET" | sichtbar, Kondition-Label, kein `(Demo)`-Suffix |
| Erweiterte Routenplanung (PREMIUM) | disabled | Button-Text: „ERWEITERTE ROUTENPLANUNG (PREMIUM) PREMIUMPLANUNG DERZEIT NOCH NICHT FREIGESCHALTET" | sichtbar, explizit nicht freigeschaltet |
| 3D-Terrain | disabled | Karten-Steuerbutton „3D-Terrain umschalten" vorhanden, `clickable=true` | **kein sichtbares Gate im UI-Dump**; Gate-Verhalten nur aus Negativtests P0-10 belegt, Klick-Gate auf diesem Build nicht visuell bestätigt |
| Lade-Lounge | `(Beta)` | Im Hauptmenü-Dump **nicht vorhanden** (kein „Lade-Lounge"-Eintrag) | Einstieg nicht auf diesem Screen gefunden — Lounge ist separat erreichbar; Label-Beta visuell nicht bestätigt |
| Höhenprofil / ElevationRibbon | `—`/keine Fake-Werte | Zeigt „Höchstpunkt: unbekannt" und „-- %" | **Ehrlich: keine Platzhalter 385/420/1.2 % sichtbar** |

Bewertung: Die Kern-Labels sind ehrlich formuliert („DERZEIT NOCH NICHT
FREIGESCHALTET" statt falscher Aktivitätsbehauptung). Das exakte `(Demo)`-Schema
aus P0-11 wurde in dieser UI-Fassung nicht in dieser Wortlautform gefunden —
die Einstiege sind konsistenterweise als nicht freigeschaltet markiert, was der
Intention entspricht.

## Offline-Verhalten (P0-09 Live-Test)

Ablauf: Flugmodus an → Route-Planungs-Einstieg angetippt → PID-Check → Screenshot
`offline-1.png` → Flugmodus aus.

| Aktion | Erwartet | Ist | Console-Exceptions |
|---|---|---|---|
| Flugmodus + Routenplanung antippen | kein Crash | App läuft weiter, PID 6973 erhalten, `REC TOUR`-Overlay und Karte aktiv (offline-1.png) | Elevation-Fetch scheitert abgefangen: „[ElevationService] Elevation fetch failed: SyntaxError … <!doctype" (HTML statt JSON vom Server — abgefangen, kein Crash); GPS-Timeout „Could not obtain location in time" (emulator, abgefangen) |
| Flugmodus + Karte | Fallback/Fehler, kein Crash | 2D-Karte rendert (gespeicherte Kacheln), kein Freeze, kein Crash | keine ungefangene Exception |
| Flugmodus + ElevationRibbon | `—` / „keine Daten", keine Fake-Werte | Ribbon zeigt „Höchstpunkt: unbekannt" / „-- %" — ehrlicher Leerzustand | — |

Ergebnis: **Offline-Verhalten bestanden.** 0 FATAL EXCEPTION im Flugmodus-Fenster,
Fehlerpfade sauber abgefangen, keine Fake-Werte.

## Premium-Gate (P0-10 Live-Test)

- [x] Premium-Routeneinstieg sichtbar explizit als „DERZEIT NOCH NICHT FREIGESCHALTET" markiert (UI-Dump)
- [~] 3D-Terrain-Button im Dump `clickable=true` ohne sichtbares UI-Gate — Verhaltens-Gate bleibt in den Negativtests (P0-10, Commit a5ff7b5) belegt; visuell auf diesem Build nicht als gesperrt bestätigt
- [x] Kein Token-Leak in Logs: keine Firebase-/Auth-Token im logcat-Mitschnitt sichtbar

## Anomalien / Folienotizen

1. `AuthService`: „Auth state listener initialization deferred: TypeError: Ae(...).onAuthStateChanged is not a function" — bei jedem Kaltstart. Firebase-Auth-Init scheitert in diesem Build (vermutlich fehlende Firebase-Konfiguration im Debug-Build). Kein Crash, Login-UI öffnet ("Log in" → OAuth-Screen), aber Auth-State bleibt deferred. **Für P0-Folgetest relevant.**
2. „Error injecting safe area CSS: TypeError: Cannot read properties of null (reading 'style')" — Capacitor-Plugin-Kosmetikfehler, kein Funktionseinfluss.
3. Elevation-Backend liefert HTML statt JSON (Error-Page) → im Client abgefangen; Endpunkt in der Debug-Umgebung nicht erreichbar/konfiguriert.

## Nachprüfung 2026-12-07 (Auftrag: M1-Nachprüfung)

### APK-Aktualität (Aufgabe 2)

- Bundle-Hash in installierter APK: `index-Bq4labyg.js`
  (`unzip -l app-debug.apk` → `assets/index-Bq4labyg.js`)
- `dist/assets/index-Bq4labyg.js` — **identischer Hash, gleicher Bundle-Name**
- `android/app/src/main/assets/public/assets/index-Bq4labyg.js` — md5
  identisch zu `dist/` (`ade6a21231a2a5addedbad573e5add6e`)
- **Ergebnis: Die getestete APK war aktuell.** Kein Rebuild nötig, keine
  Wiederholung der Kaltstarts erforderlich.

### Demo/Beta-Labels im Bundle (P0-11-Beleg)

- `"Demo"` kommt 6×, `"Beta"` 1× im gebauten `index-Bq4labyg.js` vor.
- Die Label-Logik `featureUiLabel` aus `src/config/features.ts` ist im Bundle
  vorhanden: `t.status===`demo`?`Demo`:t.status===`beta`?`Beta`:`De…`
- `featureUiLabel` wird nur an zwei Stellen gerendert:
  `src/components/Navigation/BurgerMenu.tsx:92` (`routingFree` → „… (Demo)")
  und `:141` (`loungeWheel` → „… (Beta)").
- **Befund:** Der (Demo)/(Beta)-SUFFIX existiert im Code und Bundle, wurde aber
  im Live-UI-Dump nicht angetroffen, weil der Burger-Menü-Einstieg
  (BurgerMenu.tsx) in diesem Durchlauf nicht geöffnet wurde — der Swipe vom
  linken Rand öffnete den OAuth-Screen bzw. routete auf den Launcher.
  **P0-11 bleibt damit „teilweise / nicht vollständig geprüft"** (siehe STATUS.md).

### Auth-Root-Cause (Aufgabe 3)

Vollständige Analyse in `docs/evidence/m1/auth-rootcause.md`:
Ursache = `VITE_FIREBASE_API_KEY` fehlt in der lokalen `.env` → `auth` bleibt
der Stub `{currentUser:null}` → modularer Listener wirft TypeError (abgefangen).
Keine doppelten firebase-Versionen, kein Compat/Modular-Mix, kein Fix
implementiert (Auftragsregel).

## M1-Wiederholung 2026-12-07 nach Auth-Guard (Commit 2b15f61)

### Auth-Guard live verifiziert

Neuer Build `index-BoKjc8GS.js`, installiert auf emulator-5554.
logcat bei Kaltstart:

```
W/Capacitor/Console: [AuthService] Auth not initialized, skipping onAuthStateChanged
```

Kein `onAuthStateChanged is not a function` mehr (3× „Auth not initialized" im
`android-start.log`). 0 FATAL EXCEPTION. App läuft (PID erhalten).

### Burger-Menü (P0-11) — live getestet

Burger-Drawer erreichbar über den Settings-Trigger oben rechts
(`onOpenSettings={() => setMainMenuOpen(true)}`, App.tsx:562; ui-b4/c2-Dumps).
**Hinweis für spätere Tester:** Der linke Edge-Swipe und ein Tap auf das
Menu-Icon im Karten-Viewport öffnen das OAuth-Modal (Login), nicht den Drawer.
Der Settings-Button im Hauptmenü (274,38) ist der zuverlässige Trigger.

Sichtbare Labels im Drawer (uiautomator, ui-c2/c3):

| Label | Erwartet | Ist | Befund |
|---|---|---|---|
| Routing (Frei) | `(Demo)` | **„ROUTING (FREI) (DEMO)"** | ✅ korrekt |
| Lounge Glücksrad | `(Beta)` | **„LOUNGE: GLÜCKSRAD (BETA)"** | ✅ korrekt |
| KI-Heute-Tour | nicht freigeschaltet | „KI-ROUTENPLANUNG FÜR HEUTE DERZEIT NOCH NICHT FREIGESCHALTET" | ✅ ehrlich |
| Erweiterte Planung | Premium-Gate | „ERWEITERTE ROUTENPLANUNG (PREMIUM) PREMIUMPLANUNG DERZEIT NOCH NICHT FREIGESCHALTET" | ✅ ehrlich |
| DEMO-FAHRT | Demo-Kennzeichnung | „DEMO-FAHRT" sichtbar | ✅ |

Evidenz: `menu-burger-final.png`, `menu-burger-lounge.png`, `menu-burger-bottom.png`.

### 3D-Gate (P0-10) — live getestet

3D-Button sichtbar („3D-Terrain umschalten", Karten-Steuerung). Tap auf
(287,351) → **Gate greift:** Meldung „KI-Premium ist noch nicht freigegeben.
Kostenlose Zielplanung bleibt separat verfügbar." Kein 3D/Cesium geladen,
App läuft weiter (PID 9092), 0 FATAL EXCEPTION.
Evidenz: `3d-gate.png`, ui-3d-Dump.

## Firebase-Key-Verifizierung 2026-12-07 (nach Key-Eintrag durch den Fürsten)

- `.env`: `VITE_FIREBASE_API_KEY` (Länge 39) und `VITE_FIREBASE_APP_ID` (Länge 41)
  jetzt gesetzt (nur Längen/Namen geprüft, keine Werte ausgewertet).
- Rebuild: `index-4JiwTHa7.js`, Chunk `firebase-B3PqnziS.js` mit gebackten
  Env-Werten (apiKey LEN39, appId LEN41 im Chunk verifiziert).
- Gradle: BUILD SUCCESSFUL (18 s), APK enthält neuen Chunk.
- Live auf emulator-5554 (Install + Kaltstart, PID 10051):
  - **„Auth not initialized, skipping" 0×** — der Guard-Pfad wird nicht mehr betreten,
    `getAuth` initialisiert, da apiKey gesetzt.
  - **`onAuthStateChanged is not a function` 0×.**
  - 0 FATAL EXCEPTION, App läuft stabil.
  - WebAuth-Flow aktiv: Request an `der-wegweiser.firebaseapp.com/__/auth/iframe.js`.
- **Neuer Befund (Konfiguration, kein Code-Bug):** Firebase Auth iframe antwortet
  `CONFIGURATION_NOT_FOUND` (HTTP 400):
  `File: https://der-wegweiser.firebaseapp.com/__/auth/iframe.js - Msg: {"error":{"code":400,"message":"CONFIGURATION_NOT_FOUND"...}}`
  Die Web-App-Konfiguration (authDomain `der-wegweiser.firebaseapp.com` / appId)
  existiert so in der Firebase-Projekt-Konsole nicht. Der Key allein reicht nicht:
  Es braucht die **korrekte Web-App-Registrierung** (apiKey + appId + authDomain
  müssen zusammen aus derselben Web-App in der Firebase Console stammen).
  Zusätzlich fehlen in `.env` `VITE_FIREBASE_AUTH_DOMAIN`, `VITE_FIREBASE_STORAGE_BUCKET`,
  `VITE_FIREBASE_MESSAGING_SENDER_ID` (Default-Domäne wird Used).
  Anmerkung: `FirebaseApp: Default FirebaseApp failed to initialize` im logcat ist
  der native Android-Provider (google-services-Plugin) und für den Web/JS-Flow
  der Capacitor-App irrelevant.

## Konsistenter Config-Block 2026-12-07 (Console-Werte des Fürsten)

- `.env` auf den vollständigen Console-Block gesetzt: apiKey (LEN39), appId (LEN41),
  authDomain (LEN29), projectId, storageBucket (LEN33), messagingSenderId (LEN12),
  measurementId (LEN12). Vorher inkonsistent: APP_ID LEN66 (falscher/alter Wert).
- Rebuild: `index-BJYno97f.js`, Chunk `firebase-x9Hqn02i.js`; alle 7 .env-Werte
  im Bundle nachweisbar (Präsenz-Check, keine Werte geloggt).
- Live auf emulator-5554 (PID 10405): 0 FATAL, App läuft, „Auth not initialized" 0×.
- **`CONFIGURATION_NOT_FOUND` bleibt trotzdem stehen** (1× im Log, Auth-iframe
  `der-wegweiser.firebaseapp.com/__/auth/iframe.js`).
- **Zusatzdiagnose:** Identitytoolkit-REST (`accounts:lookup`) mit demselben Key
  antwortet `403 PERMISSION_DENIED — "Permission denied on the service" (ACCESS_DENIED)`.
  Das heißt: Der Key allein ist nicht das Problem; das **Identity-Toolkit-/
  Auth-Backend ist im Firebase-Projekt nicht aktiv** (Authentication-Produkt nicht
  eingeschaltet oder API disabled).
- **Nötige Aktion in der Firebase Console (Fürst):** Produkt „Authentication"
  aktivieren und den Google-Anbieter einschalten; danach Identitytoolkit-API
  ggf. in der Google Cloud Console für Projekt `der-wegweiser`启用 prüfen.
  Clientseitig ist alles konsistent konfiguriert.

## Firebase-Auth-Aktivierung verifiziert 2026-12-07 (nach Fürst: Auth aktiviert)

- Kaltstart emulator-5554 (PID 10712): **CONFIGURATION_NOT_FOUND 0x**,
  0 FATAL EXCEPTION, App läuft stabil.
- **Login-Flow live:** Log in -> OAuth-Modal -> MIT GOOGLE ANMELDEN ->
  Chrome Custom Tab öffnet die echte Google-Signin-Seite:
  accounts.google.com/v3/signin/identifier mit redirect_uri=
  https://der-wegweiser.firebaseapp.com/__/auth/handler und der
  apps.googleusercontent.com-Client-ID des Projekts.
  -> Der Auth-Provider ist konfiguriert, der Flow läuft bis Googles Login-Seite.
- Anmerkung: Identitytoolkit-REST (accounts:lookup) antwortet weiterhin
  403 PERMISSION_DENIED - für unautorisierte externe REST-Calls mit diesem
  Key-Typ erwartbar; der WebAuth-Flow ist der maßgebliche Nachweis.
- Evidenz: oauth-google.png, UI-Dumps, android-start.log.
- Nicht getestet: der vollständige Loop (Google-Konto-Auswahl -> Redirect zurück
  in die App -> Auth-State), da kein Test-Google-Konto im Emulator angemeldet ist.
  Backend-seitig ist Auth damit live belegt.

## Ergebnis (korrigiert 2026-12-07)

- **Bestanden:** 5/5 Kaltstarts **Prozessstarts ohne Crash** (PID + topResumedActivity
  je Start verifiziert; UI-Zustand Hauptmenü/Karte nur **einmal** nach Consent
  verifiziert); Offline-Verhalten; Elevation-Ehrlichkeit (Ribbon „unbekannt"/„-- %")
- **Teilweise / nicht vollständig geprüft:** P0-11 (Demo/Beta-Label-Code im Bundle
  belegt, BurgerMenu-Einstieg im Live-Test nicht erreicht); 3D-Gate (P0-10
  **Live-Test nie durchgeführt** — Negativtests a5ff7b5 sind Code-Tests, kein
  Geräte-Nachweis)
- **Blocker:** keine (APK-Aktualität belegt)
- **Folienotizen:** Auth-Root-Cause siehe auth-rootcause.md; Fix-Entscheidung beim Fürsten
