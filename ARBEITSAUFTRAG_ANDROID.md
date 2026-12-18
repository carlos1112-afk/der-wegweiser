# Arbeitsauftrag Android – Der Wegweiser

## Ziel und Zuständigkeit

Setze die Android-Seite des ersten gemeinsamen Meilensteins mit iOS um. Auf Android soll ein Tester ein Ziel suchen, eine echte kostenlose Fahrradroute bestätigen, Abbiegehinweise erhalten, eine Fahrt aufzeichnen und nach App-Neustart im Archiv wiederfinden können. Eine neue Ladesäule muss im isolierten Testbackend bestätigt ankommen.

Android Studio übernimmt Android und die unten benannten gemeinsamen Reparaturen. Der separate iOS-Auftrag übernimmt Xcode, den iOS-Simulator und die Abnahme auf dem iPhone. Arbeite für die Umsetzung in einem eigenen Git-Arbeitszweig oder Worktree. Dokumentiere gemeinsame Commits und Änderungen an Schnittstellen für die iOS-Integration. Die gemeinsame Abnahme erfolgt auf demselben integrierten Quellstand.

Premium, Offline-Routing und Hintergrundnavigation bleiben Folgepakete. Zeige ihren tatsächlichen Verfügbarkeitsstatus im ersten Meilenstein. GPS für die erste Gerätefahrt im Vordergrund prüfen. Verwende isolierte Testdaten und ein eindeutig konfiguriertes Testbackend. Produktivzugriffe, Upload in Stores, Migrationen und externe Freischaltungen brauchen einen eigenen Auftrag.

## Ausgangslage

Der Auditstand vom 5. Dezember 2026 ist `46a15112`. Eine Debug-APK lief im Android-14-Emulator. Die Diagnoseinstallation mit `--legacy-peer-deps` ermöglichte den Testlauf. Das dokumentierte `npm ci` scheiterte auch unter Node 22. Der Functions-Build scheiterte an der auf einen Import reduzierten `premiumRoute.ts`. Die Regeltests bestanden im Firestore-Emulator mit dem Demo-Projekt.

Die Standardkarte lud echte Kacheln. Koordinateneingabe, GPX-Vorschau und das Wiederfinden des ungefahrenen Tracks nach Neustart wurden im Emulator belegt. Der BRouter-Aufruf zeigte im Flugmodus `internal`. Zwei Stationsmeldungen ohne Foto zeigten Erfolg, obwohl Firestore wegen `photoUrl: undefined` scheiterte.

## Reihenfolge

### 1. Gemeinsamen Build reparieren

- Behebe die Abhängigkeitsauflösung in Root und `functions/`. Prüfe die fehlende Rollup-Abhängigkeit und den Peer-Konflikt zwischen `firebase-admin` und `firebase-functions-test`. Führe die reguläre Installation aus den vorhandenen Lockfiles nach der gezielten Reparatur in einem frischen Checkout aus.
- Gleiche [das Premium-Modul](functions/src/routing/premiumRoute.ts) gezielt mit `8134ff5` ab. Halte die übrigen Änderungen aus PR #116 und die neuen Tests fest. Passe die Aufräumtests an reale Paginierung und Wiederholung bei Löschfehlern an.
- Der historische Aufräumjob erfasste auch gültige, bezahlte Routen über 30 Tage. Prüfe vor jeder Aktivierung, dass alte gültige Routen abrufbar bleiben und abgelaufene temporäre oder verwaiste Daten entfernt werden. Bis zu diesem Nachweis bleibt der Job deaktiviert. [Vertrag zur Archivierung](docs/ROUTING_AI_ARCHITECTURE_PLAN.md)
- Dokumentiere für den iOS-Auftrag den getesteten Commit, Node-/npm-Versionen und etwaige Konfigurationsänderungen an Firebase, Routing und Archiv.

### 2. Gemeinsame, im Audit reproduzierte Fehler beheben

- **Station:** Validiere Name und bestätigten Stationsstandort. Lasse optionale Felder wie `photoUrl` bei fehlendem Wert weg. Speichere Öffnungszeiten, Ausstattung und Verifizierung nur mit entsprechender Eingabe oder belegter Quelle. Zeige lokal gespeichert, wartend, abgelehnt und serverseitig bestätigt als unterscheidbare Zustände. Ein wiederholter Sendeversuch darf keinen zweiten Beitrag erzeugen. [Erfassungsformular](src/components/ChargingScanner/ScannerModal.tsx) · [Speicherpfad](src/services/dataRepository.ts)
- **Messwerte:** Ersetze die festen Startwerte in der Höhenanzeige und den pauschalen 80-Wh-Fallback der Akkuwarnung durch korrekt ausgewiesene unbekannte Werte. Zeige echte Messungen und Schätzungen mit ihrer jeweiligen Aussagekraft an. Teste ausdrücklich einen gemessenen Akkustand von 0. [Höhenanzeige](src/components/Map/ElevationRibbon.tsx) · [App-Einstieg](src/App.tsx)
- **Aufzeichnung:** Benenne einen importierten GPX-Track als Track. Starte die Aufzeichnung nach einer klaren Nutzeraktion. Trenne laufende Navigation, importierte Strecke und tatsächliche Fahrt. Wenn keine Bewegung nachgewiesen ist, bleibt der Versuch im Archiv entsprechend gekennzeichnet. [GPX-Import](src/components/Navigation/GpxImportModal.tsx) · [Recorder](src/components/Recording/GpxRecorderHUD.tsx)
- **GUI und Berechtigungen:** Verbinde „Route planen“ mit dem Planungseinstieg. Beseitige die Überlagerung von manueller Startwahl und Suchtreffern sowie von Aktionsleiste, Höhenprofil und BLE-Einstieg. Frage Push und Standort erst beim jeweiligen belegten Bedarf ab. Prüfe Ablehnung und Neustart. [Menü](src/components/Navigation/BurgerMenu.tsx) · [App-Einstieg](src/App.tsx)

### 3. Kostenlosen Planungsablauf in Android Studio durchgängig machen

- Stelle ein erkennbares Testprofil bereit. Belege vor dem ersten Schreibzugriff das tatsächliche Firebase-Projekt und die Functions-Zielumgebung. Die bestehende SDK-Anbindung und Standardwerte können sonst auf das reguläre Projekt zeigen. Verifiziere Anmeldung und App Check im nativen WebView mit erfolgreichem und abgewiesenem Request. [Firebase-Initialisierung](src/firebase.ts)
- Prüfe Koordinate, Ortssuche, manuelle Startwahl, tatsächlich empfangene Betreiberroute und Stationsziel. Verarbeite echte Manöver aus überprüften Routerantworten. Eine bloße Trackgeometrie darf nur als Track angezeigt werden. Formuliere Timeout, fehlenden Standort, Netzfehler und fehlende Manöver verständlich. Wenn kostenlose Rückführung unterstützt wird, belege den Erhalt der Originalroute und Pflichtstopps. Solange sie aussteht, zeige die Grenze in der App. [BRouter-Adapter](functions/src/routing/freeRoute.ts) · [Routingplan](docs/ROUTING_IMPLEMENTATION_WORKPLAN.md)
- Baue eine Debug-APK aus dem belegten Quellstand. Prüfe auf dem Android-Emulator Start, Menüs, Suche, Kartenebenen, Planung, GPX-Import, Aufzeichnung, Archiv, Lade-Lounge und Stationserfassung. Wiederhole die kritischen Abläufe nach einem Neustart. Prüfe die tatsächliche GPS-Fahrt mit Ansagen und gespeichertem Track auf einem physischen Android-Gerät.

### 4. Android-Folgepakete getrennt abnehmen

- **Navigation bei gesperrtem Gerät und Offline:** Standort-Foreground-Service mit sichtbarer Benachrichtigung, Stopp bei Ende oder Widerruf, lokale Routengraphen mit geprüften Paketen und Rückführung im Flugmodus.
- **Hardware und Display:** BLE-Kopplung, Wiederverbindung, Telemetriewerte und Datenlücken pro Hersteller überprüfen. OLED-Aufwachen über reale Manöver, Wake Lock sowie Sprach- und lenkernahe Bedienung separat prüfen.
- **Premium und Community:** Preis, Job, Abbruch, Wallet und Abruf aus dem Archiv unter Wiederholung abnehmen. Stationsbewertung, Meldung, Moderation und Belohnungen nach bestätigter Zustellung prüfen. Ads, Käufe und Partnerangebote brauchen den jeweiligen Anbieter- und Buchungsnachweis.
- **Veröffentlichung:** Release-Build, Manifest und Berechtigungen am APK/AAB prüfen. Aussagen zu Store, Datenschutz, Hintergrundbetrieb und Hardware an den belegten Funktionsumfang anpassen.

## Befehle für die technische Abnahme

Aus dem Projektstamm in der Testumgebung ausführen. Abweichungen mit Ursache und Exit-Code dokumentieren.

```bash
npm ci
npm --prefix functions ci
npm run lint
npm test
npm run test:scenarios
npm run test:rules
npm --prefix functions run build
npm --prefix functions test -- --runInBand
npm run build
npx --no-install cap sync android
(cd android && ./gradlew assembleDebug --no-daemon)
```

Zusätzlich im isolierten Demo-Firestore-Emulator ausführen, sofern das relevante Paket in dieser Etappe bearbeitet wird. Ein wegen fehlender Emulator-Konfiguration übersprungener Lauf zählt nicht als Abnahme.

```bash
npx --no-install firebase emulators:exec --only firestore --project demo-wegweiser \
  'npm --prefix functions test -- --runInBand tests/premiumRoute.emulator.test.ts'
```

Die Firebase CLI ist Voraussetzung für den gezielten Lauf. Die vollständige Abnahme braucht die installierte APK, einen echten Durchlauf und beobachtete Fehlerfälle.

## Übergabe und Abnahme

1. **Nachweis pro Fehler:** Ausgangsverhalten, prüfbarer Sollzustand, Testbefehl oder Schritte, Ergebnis, relevanter Logauszug, Wiederholung und abgegrenzter Rückrollweg.
2. **Pflichtfälle:** Router unerreichbar, Standort abgelehnt, Station ohne Foto, Stationsübermittlung offline mit Wiederholung, fehlende Höhen-/Akkudaten, importierter Track ohne Bewegung und Archiv nach Neustart.
3. **Laufnachweis:** APK-Hash, Commit, Android-Version, Gerätemodell beziehungsweise Emulatorprofil und Testbackend. Screenshots jeweils als Beleg zum beobachteten GUI-Zustand. Routerantwort, bestätigte Station und persistierter Track separat über Daten oder Logs belegen.
4. **Rückmeldung an den iOS-Auftrag:** Gemeinsame Commits, Testkonfiguration ohne Geheimnisse, betroffene Schnittstellen, reproduzierbare Testfälle und bekannte Grenzen. Offene Abnahmen ausdrücklich als „nicht geprüft“ markieren.

Projektgrundlagen sind der [Routing-Arbeitsplan](docs/ROUTING_IMPLEMENTATION_WORKPLAN.md), die [Gamification-Roadmap](docs/GAMIFICATION_REALITY_AND_ROADMAP.md) und die [bekannten Testlücken](tests/scenarios/known-gaps.test.ts). Es gelten die [Bibel der Schande](/home/first199/REICHSGEBIET/Eigene-Dienste/bibel.local/public/BIBEL_DER_SCHANDE.md) und die Vorgaben dieses Projekts.
