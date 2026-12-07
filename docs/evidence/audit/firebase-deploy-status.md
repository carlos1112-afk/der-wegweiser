# Firebase Deploy-Status — geprüft 2026-12-07

Repo: der-wegweiser-pr116-coderabbit @ d497906, Project: der-wegweiser (.firebaserc)

## Ergebnis: Functions NICHT deployed. Hosting live, aber veraltet.

### Befunde (jeweils mit Original-Output)

1. **firebase CLI nicht verfügbar:** `which firebase` → nichts; kein lokales
   binary in functions/node_modules/.bin. `npx firebase-tools@latest functions:list
   --project der-wegweiser` → **"Error: Failed to authenticate, have you run
   firebase login?"** — keine Firebase-Credentials auf dieser Maschine
   (~/.config/configstore/firebase-tools.json existiert, aber ohne gültige Session).
   functions:list war damit nicht ausführbar. Kein Deploy-Versuch (Auftragsregel).

2. **Kein CI-Pfad deployed Functions:** `grep -l functions .github/workflows/*.yml`
   findet nur claude-v2-finalization.yml (sonstige Nennung = Workflow-Input-Phase,
   kein Deploy-Step). deploy.yml deployt **nur Hosting**
   (FirebaseExtended/action-hosting-deploy, projectId der-wegweiser).

3. **Hosting-Runs schlagen fehl:** `gh run list` → letzte zwei "Deploy to Firebase
   Hosting"-Runs (2026-12-05, Run 47497313424; 2026-11-25) = **failure**,
   Root Cause im Log: `npm error ... Run "npm help ci"` (npm ci scheitert im
   Runner, Node-20-deprecation-Kontext).

4. **Hosting ist trotzdem live — mit altem Bundle:**
   `curl https://der-wegweiser.web.app` → HTTP 200, Bundle `index-x8KnoVSi.js`
   — das ist NICHT das lokale/aktuelle Build-Bundle (lokal: index-BJYno97f.js,
   davor index-4JiwTHa7.js). Hosting enthält also einen älteren Stand.

5. **Callable-Endpoints direkt geprüft (ohne Auth, erwartet 401/403 wenn deployed):**
   ```
   us-central1-der-wegweiser.cloudfunctions.net/computeFreeRoute: 404
   europe-west3-der-wegweiser.cloudfunctions.net/computeFreeRoute: 404
   europe-west3-der-wegweiser.cloudfunctions.net/issueCesiumIonToken: 404
   europe-west3-der-wegweiser.cloudfunctions.net/spinTokenWheel: 404
   europe-west3-der-wegweiser.cloudfunctions.net/aiProxy: 404
   ```
   Alle 404: **keine der geprüften Functions ist deployed** (deployte Callables
   antworteten mit 401/403, nicht 404).

### Schlussfolgerung

- computeFreeRoute, issueCesiumIonToken, spinTokenWheel, aiProxy: **nicht live**.
- Die lokale functions/lib (Build 2026-12-06) wurde nie deployed.
- routingFree bleibt damit korrekt **demo** (Code + Functions-Quelltext vorhanden,
  Deployment fehlt). Live-Route-Test (Phase 2) war damit **nicht durchführbar** —
  Bedingung "nur wenn Functions deployed" erfüllt nicht.
- Ein firebase deploy würde auch das Hosting-Bundle aktualisieren müssen;
  npm-ci-Fehler im CI ist vorab zu klären.

### Empfehlung an den Fürsten

1. Firebase-Login auf dieser Maschine (`firebase login`) oder Service-Account
   für CI bereitstellen.
2. CI-Fehler beheben (npm ci im Hosting-Workflow, Node-Version).
3. Dann explizit deployen (Hostinger + Functions) — Entscheidung liegt beim Fürsten.
