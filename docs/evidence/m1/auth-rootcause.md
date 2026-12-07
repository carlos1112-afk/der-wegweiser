# Auth-Root-Cause: `onAuthStateChanged is not a function`

Datum: 2026-12-07
Tester: Saffron (Perch Desktop)
Status: **Ursache belegt** (Bundle-Evidenz), kein Fix implementiert — Auftragsregel eingehalten.

## Beobachteter Fehler (Original aus logcat)

```
12-07 02:27:53.386 W/Capacitor/Console( 6275): File: https://localhost/assets/index-Bq4labyg.js - Line 90 - Msg: [AuthService] Auth state listener initialization deferred: TypeError: Ae(...).onAuthStateChanged is not a function
```

Reproduziert bei jedem Kaltstart (PID 6275, 6522, … — jeder Startprozess wirft
dieselbe Meldung, Quelle: `docs/evidence/m1/android-start.log`).
Kein FATAL EXCEPTION; der Fehler wird im AuthService-`static`-Block abgefangen.

## Geprüfte Hypothesen

### H1: Modular vs. Compat-API (Compat-Aufruf auf modularer Instanz)
**Ergebnis: WIDERLEGT.**
`src/services/authService.ts` benutzt die modulare API korrekt:
`onAuthStateChanged(auth, cb)` als Import aus `firebase/auth` (Zeilen 6, 26).
Kein `auth.onAuthStateChanged()`-Compat-Aufruf in `src/`.

### H2: auth-Objekt zum Aufrufzeitpunkt nicht definiert (Init-Reihenfolge)
**Ergebnis: BESTÄTIGT — dies ist die Ursache.**
Kette im gebauten Bundle (alles in `dist/assets/`, Hash-identisch mit
`android/app/src/main/assets/public/`, md5 `ade6a212…` bzw. Datei-Evidenz):

1. `firebase-BU3hASpl.js` (Build von `src/firebase.ts`, Production-Modus `DEV:!1`):
   ```js
   var v={currentUser:null};
   try{h.apiKey&&(v=r(g))}catch(e){…deferred…}
   var y=v;                       // y = exported `auth`
   ```
   `r(g)` ist der gemenge `getAuth`-Wrapper. Ohne `apiKey` bleibt `v` das
   Stub-Objekt `{currentUser:null}`.
2. `src/services/authService.ts` (Bundle `index-Bq4labyg.js`):
   `import { auth } from '../firebase'` → im Bundle-Importkopf:
   `import{a as We,i as L,n as Ge,t as R}from"./firebase-BU3hASpl.js"`
   — **`R` ist das `auth`-Export** (alias `t as R`). Das minifizierte
   `Ae(...)` in der Fehlermeldung ist genau dieser Binding-Zugriff auf `R`.
3. `vendor-firebase-Bjv7IcZc.js` definiert den modaren `onAuthStateChanged`-Export
   (im index-Bundle als `Le` aliasiert):
   ```js
   function yy(e,t,n,r){return Ae(e).onAuthStateChanged(t,n,r)}
   ```
   mit `function Ae(e){return e&&e._delegate?e._delegate:e}`
   (`_delegate`-Entpackung, internal pattern des firebase-Package).
4. Auf `auth = {currentUser:null}` (Stub, kein `_delegate`, keine Methode) angewendet
   → `Ae(auth)` = derselbe Stub → `.onAuthStateChanged` ist `undefined`
   → `TypeError: Ae(...).onAuthStateChanged is not a function` — exakt der
   beobachtete Fehler.

Die Guard in `authService.ts` (`typeof onAuthStateChanged === 'function'`) prüft
nur die **Funktion**, nicht das **auth-Objekt**. Deshalb greift sie nicht.

### H3: Doppelte firebase-Versionen
**Ergebnis: WIDERLEGT.**
`npm ls firebase`: `firebase@12.17.0` einmalig, `@firebase/rules-unit-testing@5.0.2`
deduped auf dieselbe Version. Keine Duplikate.

### H4: VITE_FIREBASE_* im Build gesetzt
**Ergebnis: NEIN — `VITE_FIREBASE_API_KEY` fehlt im lokalen Build.**
- `.env` (lokal, gitignored) enthält nur: `VITE_GCP_PROJECT_ID`,
  `VITE_FIREBASE_PROJECT_ID`, `VITE_GCP_LOCATION`, `VITE_AI_PROVIDER`,
  `VITE_AI_MODEL`, `VITE_OPENCODE_API_KEY`, `VITE_OPENCODE_MODEL`,
  `VITE_COMMANDCODE_API_KEY`, `VITE_COMMANDCODE_MODEL`.
  (Nur Variablennamen geprüft, keine Werte ausgewertet.)
- `.env.example` listet `VITE_FIREBASE_API_KEY` und `VITE_FIREBASE_APP_ID` — beide
  sind in der echten `.env` **nicht** vorhanden.
- Folge: `apiKey: ''` → `getAuth` wird übersprungen → `auth` bleibt der Stub.

## Bestätigte Ursache

`VITE_FIREBASE_API_KEY` ist im lokalen `.env` nicht gesetzt. Dadurch bleibt
`auth` in `src/firebase.ts` der defensive Stub `{currentUser:null}`. Der
`static`-Block von `AuthService` übergibt diesen Stub an den Firebasemodular-Listener,
der intern `._delegate` erwartet und `TypeError` wirft — abgefangen, aber der
Auth-State-Listener initialisiert nie („deferred").

Korrektheit der Beobachtung: Der Fehler ist ein **Folgezustand fehlender
Konfiguration**, kein Code-Bug in der Modular/Compat-Mischung. Der defensive
Fallback in `firebase.ts` funktioniert wie designed (er verhindert einen
Start-Crash); nur die Guard im AuthService prüft das falsche Objekt.

## Empfehlung (kein Fix, nur Befund)

Zwei unabhängige Hebel, beide ohne Risiko:
1. **Konfiguration:** `VITE_FIREBASE_API_KEY` (und `VITE_FIREBASE_APP_ID`) in
   `.env` setzen — dann initialisiert `getAuth` normal und der Fehler entfällt.
2. **Guard härten (optional):** In `authService.ts` zusätzlich prüfen, ob `auth`
   eine Auth-Instanz ist (z. B. `auth instanceof Object && typeof auth.app !== 'undefined'`
   oder `_delegate`-Check), statt nur die Funktionstyp-Prüfung zu machen.

Beides bewusst **nicht** implementiert — Auftragsregel „kein Fix ohne Befund",
Befund steht, Umsetzung liegt beim Fürsten.
