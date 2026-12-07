# Live-Route-Verifikation — 2026-12-07

## Deploy-Ergebnis: ERFOLG (Functions + Hosting live)

- Functions: `Deploy complete!` (deploy-functions-final.log). Alle Callables auf
  europe-west3, Node.js 22 (2nd Gen), inkl. **computeFreeRoute, spinTokenWheel,
  getTokenWheelStatus, getTokenQuizChallenge, submitTokenQuizAnswer,
  redeemVoucher, aiProxy, issueCesiumIonToken, issueGoogleMapsKey**.
- 4 Eventarc-Funktionen (deleteAccountData, indexPoiDestination,
  indexChargingStationDestination/V2) scheiterten initial an Eventarc Service-Agent-
  Propagation ("Permission denied while using the Eventarc Service Agent") und
  wurden im Retry erfolgreich angelegt (deploy-functions-retry.log).
- Endpoint-Verifikation vor/nach Deploy: vorher alle 404 (firebase-deploy-status.md),
  nach Deploy **400** (deployed, aber App Check/Auth-Check verweigert rohe Calls):
  computeFreeRoute, spinTokenWheel, getTokenWheelStatus, issueCesiumIonToken,
  issueGoogleMapsKey, aiProxy: je HTTP 400.
- Hosting: Release complete; live-Bundle `index-BCSXtZ3G.js` = lokales dist-Bundle.
- Deploy-Voraussetzungen die dabei nötig wurden (dokumentiert):
  - firebase.json: `runtime: nodejs22` + functions/package.json `engines.node: 22`
    (firebase-tools 15 verlangt explizite Runtime)
  - Secret `ROUTING_RATE_LIMIT_KEY` gesetzt (generierter HMAC-Key, kein Credential)
  - Secrets `ROUTE_AI_API_KEY`, `ROUTE_PROVIDER_API_KEY` mit Platzhalter-Wert
    ("deploy-placeholder-not-a-real-credential"): Premium bleibt damit ehrlich
    geschlossen, da ROUTE_AI_PROVIDER leer bleibt
  - functions/.env.der-wegweiser mit config-Params (alle Premium-Flags leer/false)
  - artifacts cleanup policy (--force): Bilder >1 Tag werden gelöscht

## Live-Route-Test: Function live, aber App Check blockiert (fail-closed korrekt)

Ablauf (Emulator Pixel_6_API_34, API 34, Boot 40 s; APK index-BLNluGNJ):
1. Consent akzeptiert, Standort-Permission „While using the app"
2. GPS: `adb emu geo fix` durchschlug nicht (emulator-REST); stattdessen App-eigener
   manuell-Start-Flow: „Start manuell festlegen" → „52.5200,13.4050 · Koordinate"
   → „✓ Start: 52.5200,13.4050" (UI bestätigt, route-result.xml)
3. Ziel: „52.5100,13.4000 · Koordinate" → „~1.2 km Luftlinie"
4. „KOSTENLOS MIT BROUTER" getappt (05:40:14)

Ergebnis:
- **Function erreichbar:** Ja. Der Callable-Aufruf lief bis zum Server; die
  Function antwortet nicht mehr mit 404, sondern der Cloud-Call wurde abgewiesen.
- **UI-Verhalten:** Sinnvoller, ehrlicher Fehlerzustand: Banner
  „[App] Navigation zum Zielpunkt fehlgeschlagen: FirebaseError: Unauthenticated"
  + Button „KI / OFFLINE NOCH NICHT VERFÜGBAR". Kein Crash, App lief weiter.
- **0 FATAL EXCEPTION.**

### Root Cause (belegt, nicht geraten)

- Server: `computeFreeRoute = onCall({ enforceAppCheck: true, ... })`
  (functions/src/routing/freeRoute.ts:201)
- Client: **kein `VITE_APPCHECK_SITE_KEY` in .env** → initializeAppCheck wird nie
  aufgerufen (src/appCheck.ts: `if (!siteKey || !app.options.appId) return null`)
  → keine App Check Tokens im Callable-Request → „Unauthenticated".
- Das ist das eingebaute fail-closed-Verhalten, kein Deploy-Fehler.

### Was für einen grünen Route-Test nötig ist (Entscheidung + Setup, nicht blind)

1. `VITE_APPCHECK_SITE_KEY` aus der Firebase Console (App Check → Apps →
   Android/Web-App-Key) in `.env` setzen.
2. App Check für die Web-App in der Firebase Console aktivieren und den
   computeFreeRoute-Callable erlauben (Debug-Provider für Test möglich).
3. Rebuild + Neustart → Route-Test wiederholen.

## Status routingFree

- Function deployed und erreichbar: **Ja**
- Live-Route erfolgreich berechnet: **Nein** (App-Check-Gate, Client-Key fehlt)
- routingFree bleibt **demo** bis der App-Check-Key gesetzt und der Test grün ist.
