# M1 Handover Status

Datum: 2026-12-07
Übernommen von: Saffron (Perch Desktop)

## Vorgefundener Zustand

Der Zustand war deutlich weiter als im Handover-Brief angegeben. Die angeblichen
Blocker (JDK 21, Gradle, AVD, Emulator, App-Install) sind bereits durch den
Vor-Agenten aufgelöst. Offen ist der eigentliche Test: Kaltstarts, Feature-Check,
Offline-Test.

- Branch: `sprint/ehrlichkeit-startfaehigkeit`
- Letzter Commit: `4ffdb7b test(m1): add android and ios cold-start protocol templates`
- JDK verfügbar: Java 27 (System), Java 25 (JBR) — **kein JDK 21/17 in /usr/lib/jvm**
- JDK 21/17 vorhanden: nein — **irrelevant:** Gradle-Build ist bereits erfolgreich durchgelaufen
  (`gradle-build.log`: "BUILD SUCCESSFUL in 3m 3s", 249 Tasks). Der Vor-Agent hat den
  Gradle-Blocker offenbar per Toolchain/GRADLE_USER_HOME-Workaround umgangen.
- Gradle-Build: ✅ erfolgreich (`docs/evidence/m1/gradle-build.log`, 2026-12-07 02:01)
- Web-Build + Capacitor-Sync: ✅ (`build.log`, `capacitor-sync.log`)
- APK vorhanden: ✅ `android/app/build/outputs/apk/debug/app-debug.apk` (15 MB, 02:01)
- System-Image vorhanden: ✅ android-34/google_apis/x86_64
- AVDs vorhanden: `Medium_Phone_API_37.0` (emulator -list-avds), `Pixel_6_API_34` läuft
- Emulator läuft: ✅ `emulator-5554` (qemu PID 220008, AVD `Pixel_6_API_34`, headless,
  Boot abgeschlossen in ~48 s laut `emulator-boot.log`)
- App installiert: ✅ `package:app.derwegweiser.navi` auf emulator-5554
- App am Laufen: nein (pidof leer)
- logcat vorhanden: ✅ `android-start.log` (466 KB, bis 02:27), 0 FATAL EXCEPTION,
  aber kein App-Launch ("Displayed") im Buffer sichtbar
- Test-Evidenz (Kaltstarts, Screenshots, Feature-/Offline-Logs): **keine**

## Unsaubere Arbeitskopie (nicht angefasst)

- `M .env.example`, `M AGENTS.md` — geändert, nicht committet
- `M src/services/ai/aiGatewayService.ts`, `M src/services/ai/aiGatewayAdapters.test.ts` — geändert, nicht committet
- Untracked: `.commandcode/config.json`, `.gradle-sandbox/`, `.perch/`, `docs/evidence/m1/app-id.txt`

## Blocker zum Zeitpunkt der Übernahme

- Keine technischen Blocker mehr. Alle Phasen 0–2.5 des Auftrags sind bereits erfüllt.

## Nächste Schritte

1. logcat-Mitschnitt starten, 5 Kaltstarts mit Screenshots (Phase 2.6)
2. Feature-Status-Check P0-11 mit Screenshots (Phase 2.7)
3. Offline-Test P0-09 mit Flugmodus (Phase 2.8)
4. `android-start.md` mit echten Werten befüllen (Phase 3.1)
5. Evidenz committen (Phase 3.3) — nur `docs/evidence/m1/` und `docs/STATUS.md`,
   fremde Änderungen in der Arbeitskopie bleiben unangetastet
