# CI-Diagnose & Deploy-Strategie — 2026-12-07

Repo: der-wegweiser-pr116-coderabbit, Branch sprint/ehrlichkeit-startfaehigkeit.
Auftrag: nur diagnostizieren, NICHTS pushen/deployen.

## Phase 1: npm-ci-Fehler — Ursache identifiziert

### Originalfehler (GitHub Actions, Run 47497313424, 2026-12-05)

```
Run npm ci
npm error code EUSAGE
npm error `npm ci` can only install packages when your package.json and
npm error package-lock.json or npm-shrinkwrap.json are in sync.
npm error Missing: rollup@2.80.0 from lock file
```

Run-Kontext: Push auf **main**, headSha `46a15112` (Merge PR #116).

### Root-Cause-Kette (jeder Schritt belegt)

1. In `origin/main` @ 46a15112: **kein** `rollup` in package.json
   (`git show 46a15112:package.json | grep rollup` → leer),
   auch kein `node_modules/rollup`-Eintrag im Lock (grep → 0).
2. Aber der Lock enthält `rollup-plugin-external-globals` mit
   **peerDependencies: rollup ^2.25.0** (Kette: vite-plugin-cesium →
   rollup-plugin-external-globals). npm will den Peer beim ci auflösen,
   findet ihn im Lock nicht → EUSAGE „Missing: rollup@2.80.0".
3. **Der Fix existiert bereits auf dem Sprint-Branch:** Commit `b13de6c`
   (M0-Baseline) fügt `"rollup": "^2.80.0"` zu devDependencies hinzu und
   regeneriert beide Lockfiles (package-lock.json + functions/package-lock.json).
   Lokale Prüfungen auf dem Sprint-Branch:
   - `npm ci --dry-run` (Root): läuft durch (nur install-scripts-Warnungen)
   - `npm ci --dry-run` (functions/): läuft durch
   - `npm ls rollup`: rollup@2.80.0 vorhanden (via vite-plugin-cesium)

### Folgefehler im Run (neben der Ursache)

- `fatal: No url found for submodule path 'der-wegweiser' in .gitmodules`:
  Actions-Post-Cleanup stolpert über eine fehlende Submodule-Konfiguration.
  Nicht blockierend für den Deploy selbst (der ci-Fehler kommt davor),
  aber Aufräum-Müll. Separat zu bereinigen.

### Fix für deploy.yml / main

Kein Workflow-Edit nötig für die CI-Ursache selbst: **der Merge von
`sprint/ehrlichkeit-startfaehigkeit` nach main enthält den Rollup-Fix
(b13de6c)** und behebt den EUSAGE-Fehler. Optional danach härten:

```yaml
# .github/workflows/deploy.yml — ergänzende Härtung (Empfehlung):
      - name: Verify lockfile sync
        run: npm ci --dry-run
# (früher, expliziterer Fehler als beim Build-Schritt)
```

Und die Submodule-Meldung bereinigen, sobald geklärt ist, ob
`der-wegweiser` je ein Submodul war (git ls-files .gitmodules).

## Phase 2: Deploy-Strategie Functions + Hosting

### Ist-Zustand (belegt)

- `firebase.json` enthält `hosting` **und** `functions` plus
  `predeploy`: `npm --prefix "$RESOURCE_DIR" run build` (tsc für functions).
- `functions/` hat eigene `package.json` + `package-lock.json`
  (npm ci --dry-run in functions/ läuft lokal durch).
- `.firebaserc`: default project `der-wegweiser`.
- **deploy.yml deployed nur Hosting** (FirebaseExtended/action-hosting-deploy,
  secret `FIREBASE_SERVICE_ACCOUNT_DER_WEGWEISER`), niemals Functions.
  Kein anderer Workflow deployed Functions.
- Lokale Maschine: kein `firebase login` (`functions:list` →
  „Failed to authenticate"), `gh` ist eingeloggt (carlos1112-afk).

### Exakter Deploy-Befehl (sobald credentials stehen)

Voraussetzung: `firebase login` auf der Maschine ODER
`GOOGLE_APPLICATION_CREDENTIALS=<service-account.json>` für CI.

```bash
# 1. Lokaler Build (hosting.public = "dist")
npm ci && npm run build
# 2. Functions + Hosting in einem Deploy (predeploy baut functions via tsc)
npx firebase-tools deploy --only functions,hosting --project der-wegweiser --non-interactive
```

Reihenfolge ist unkritisch: `--only functions,hosting` deployed beide Targets
aus derselben firebase.json; der predeploy-Hook (`npm --prefix functions run
build`) kompiliert functions/lib automatisch vor dem Functions-Deploy.

### Empfohlene CI-Erweiterung (Plan, nicht ausgeführt)

deploy.yml um einen Functions-Deploy-Schritt ergänzen (nutzt dasselbe Secret):

```yaml
      - name: Deploy Functions
        run: npx firebase-tools deploy --only functions --project der-wegweiser --non-interactive
        env:
          GOOGLE_APPLICATION_CREDENTIALS: ${{ runner.temp }}/sa.json
        # mit vorherigem Write des FIREBASE_SERVICE_ACCOUNT_DER_WEGWEISER-Secrets
```

Ablauf-Sicherheit: erst npm-ci-Fix auf main (Merge Sprint-Branch), dann Deploy.

## Phase 3: Sprint-Zusammenfassung für den Fürsten

### Erreicht auf sprint/ehrlichkeit-startfaehigkeit (lokal, 10 Commits)

- M0: Status/Features/Evidence-Baseline, Burger-Menü-Integration (b13de6c)
- P0-Negativtests: Offline (cf60985), Premium/3D-Gates (a5ff7b5),
  Menü-Einträge (6503a67), Stations-Upload (aeeaaf4)
- M1 Android: 5/5 Kaltstarts ohne Crash (f8550ef), Evidence-Lücken
  geschlossen + Auth-Root-Cause (0d1410c)
- Auth-Guard gehärtet (2b15f61), konsistenter Firebase-Config-Block,
  Auth-Backend live verifiziert bis Google-Signin (a3ce011, 4aeebe9, 96a1802)
- M1-Wiederholung: Burger-Menü + 3D-Gate live bestanden (565b892),
  STATUS.md korrigiert (8c82fa9)
- Feature/GUI-Audit (d497906) + Deploy-Status-Verifikation (5ebb3d3)
- Rollup-Lockfile-Fix (b13de6c) — behebt den CI-Fehler auf main

### Nächster Schritt für Cloud = lokaler Zustand

1. **Merge `sprint/ehrlichkeit-startfaehigkeit` → main** (enthält den
   Rollup-Fix; triggert den Hosting-Workflow auf grüner npm-ci-Basis).
2. Firebase-Credentials bereitstellen (login oder Service-Account).
3. `firebase deploy --only functions,hosting` (Befehl oben) → Cloud = Emulator.
4. Danach Live-Route-Test (Plan liegt in docs/evidence/audit/live-route-test.md).
