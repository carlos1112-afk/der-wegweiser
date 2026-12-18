# Final-RUN — Der Wegweiser v3

Stand: 2026-12-16, Europe/Berlin. Worktree `hot-chinchilla`. Planquelle `alma plan status`: **11/13 done**. Dieses Dokument ist ein Abnahmeplan, keine Release-Behauptung und keine Zeitschätzung.

Bibel der Schande gilt wortwörtlich:

- Implementiert ist nicht fertig.
- UI sichtbar ist nicht funktionierend.
- Emulator gesehen ist keine Geräteabnahme.
- Erfolgsmeldung ist kein erfolgreicher Backend-Write.
- Demo ist nicht Produktion.
- Fehlende Evidenz heißt nicht geprüft.
- Keine Secrets im Repo. Kein stiller Push. Kein Commit, bis er verlangt wird.

## 1. Ehrlicher Ist-Stand

| Block | Planstatus | Was wirklich belegt ist | Was der done-Status nicht bedeutet |
| --- | --- | --- | --- |
| W0 | done | Doku-Übernahme, STATUS, Zugänge ohne Secrets | Recherche ersetzt keine Keys und keine Lizenzen |
| W1 | done | KMP-Verträge, Compose-Shell, Ktor/PostGIS-Gerüst | Gerüst ist kein Betrieb |
| W2 | done | Live-POST HTTP 200, `turn_by_turn`, 160 Punkte, 8 Manöver, `energyWh=unknown` | Kein eigener Valhalla-Container, kein Live-BRouter, keine Karten-UI |
| W3 | done | Emulator: FGS `isForeground=true`, `foregroundId=4211`, `types=0x00000008`; Stopp über App-Button. APK nach Shell-Rebuild `a2b54b509f99ac899d2ba9462ed4a4f6993a420e10929bd21771464d89fe55a5` | Kein physisches Gerät, kein BLE-Peripheral, kein Mikrofon, kein Wake-Word. Hash `ef763…` ist der vor dem Rebuild installierte Stand, nicht die aktuelle APK |
| W4 | done | Stub-Contract-Tests, Confirm nur gegen gespeicherten Vorschlag, zweite Confirm `unknown_proposal` | Kein Cloud-Modell, kein Key |
| W5 | done | `ServerLedgerWriter` lehnt `actor != server` und externe Quellen ohne Evidence-Id ab. `:shared:jvmTest` `InMemoryLedgerTest` grün | In-Memory ist kein Postgres-Ledger. Keine Moderation, kein Auszahlungsvertrag, kein Opt-in-Sync auf einem echten Konto |
| W6 | in_progress seit 10:42 | `HudProfiles`: Beeline/Cockpit, Kontrastschwelle 7:1, `navigating` nur mit Fix. `HudProfilesTest` grün | Kein Lenker-, Sonnenlicht-, Fahrtwind- oder Accessibility-Nachweis. Nicht einreichen |
| W7 | pending, needs W5 und W6 | nichts | Signatur, Pilot, Store/DSGVO, Monitoring, Backup, Kill-Switch, Firebase-Migration fehlen |

## 2. Was dieser Lauf nicht tut

- W3 oder W4 nicht erneut als done markieren, nur weil Code existiert.
- W6 nicht submitten, solange nur Tokens und ein Unit-Test da sind.
- W7 nicht claimen, bevor W6 wirklich done ist. `needs:W5,W6` ist ein Gate, kein Vorschlag.
- Keine Client-Buchung, keine Ads/Offerwall/Store/Partner-Aktivierung ohne Vertrags- und Compliance-Nachweis.
- Keine Zeitschätzungen. Reihenfolge ist das Commitment, Dauer nicht.
- `package-lock.json` und die schon vorher geänderte `.gitignore` nicht blind mitcommitten.

## 3. Reihenfolge

### Lauf A — W6 ehrlich schließen oder liegen lassen

Ziel: entweder ein Nachweis, der das Gate trägt, oder der Block bleibt in_progress.

1. Profile in der nativen Shell sichtbar machen: Beeline und Cockpit umschaltbar, Zustand kommt aus `HudProfiles.rideState`, nie aus einem Platzhaltertext.
2. Auf dem Emulator nur das prüfen, was ein Emulator kann: Umschalten, Tap-Ziele mindestens 48 dp, kein „navigiert“ ohne Fix. Screenshot plus UI-Dump ablegen unter `docs/evidence/w6-<datum>/`.
3. Das Gate „Lenker / Sonnenlicht / Accessibility“ bleibt offen, bis ein physisches Gerät oder eine benannte Usability-Sitzung dasselbe zeigt. Emulator-Screenshot deckt diesen Satz nicht.
4. Submit-Text muss die Lücke nennen. Wenn das Plan-Kriterium „Lenker-/Kontrast-Tauglichkeit“ einen Gerätetest verlangt, ist der Block nicht done. Kontrastrechnung im Code ist ein Vertrag, kein Sonnenlicht.

Abnahme A: Datei `docs/evidence/w6-*/README.md` mit Befehl, Gerät/AVD, Hash der installierten APK, und der expliziten Liste „nicht geprüft“.

### Lauf B — W5-Lücken, die der done-Block nicht deckt

Nicht den Block wieder öffnen. Als Folgearbeit führen, sonst wird „Ledger/Boni/Opt-in“ zur Legende.

1. Postgres-Writer hinter demselben Port wie `LedgerRepository`. Dieselbe Ablehnung: Client-Actor, externe Quelle ohne Evidence-Id, Overdraft, Idempotenz.
2. Nachweis ist ein echter Write und ein zweiter Write mit demselben Idempotency-Key, gelesen aus der Datenbank, nicht aus dem Rückgabewert allein.
3. Opt-in, Export und Löschung erst, wenn ein Konto existiert. Bis dahin Status `unavailable`, nicht `demo_local` als Ersatz für Sync.
4. Ads, Offerwall, IAP, Partner bleiben `unavailable`. Ein String `contract-…` im Unit-Test ist kein Vertrag.

Abnahme B: SQL- oder API-Ausschnitt plus Testname. Fehlender Write = nicht geprüft.

### Lauf C — W3/W4-Lücken, ebenfalls ohne den done-Status aufzublasen

1. BLE nur mit einem genannten Peripheral und einem gemessenen Wert. `readSupportedMetrics() == null` bleibt der ehrliche Stand.
2. Sprache nur, wenn `RecognizerIntent` auf dem Gerät einen Text zurückgibt. Wake-Word bleibt `wake_word_not_implemented`, bis eine Implementierung und ein Treffer existieren.
3. KI nur mit einem konfigurierten Provider, Region und Kostengrenze. Confirm weiter nur gegen den serverseitig gespeicherten Vorschlag. Kein Key ins Repo.

Abnahme C: Rohlog, kein zusammengefasster Erfolgssatz ohne den Log.

### Lauf D — W7, erst wenn A den Block wirklich schließt

1. Signierte AAB/APK, Keystore außerhalb des Repos, Release-Prozess als Befehl plus Artefakt-Hash.
2. Geschlossener Pilot auf einem genannten Gerät: Hintergrund, Bildschirm aus, Berechtigung entzogen, Fahrtende. Emulator zählt hier nicht.
3. Store-/AGB-/DSGVO-/FGS-Metadaten als Dateien, nicht als Absicht.
4. Server: Monitoring, Backup-Restore-Probe, Kill-Switch, Kostenlimit. Ein nicht geprobter Backup ist kein Backup.
5. Firebase-Migration nur mit gelesenen Zeilen auf dem Ziel. „Skript existiert“ ist kein Migrationsnachweis.
6. iOS bleibt nach Android. Nicht parallel als fertig führen.

Abnahme D: jedes Artefakt mit Pfad und Hash. Ein fehlendes Artefakt lässt W7 pending.

## 4. Beweisregeln für jeden Lauf

Jeder Report hat dieselben vier Zeilen:

```text
Befehl:
Rohausgabe oder Dateipfad:
Was das belegt:
Was es nicht belegt:
```

Ohne die vierte Zeile ist der Report ungültig. Ein grüner Gradle-Lauf belegt den Testnamen, nicht die Welle. Ein `alma plan submit` belegt, dass jemand eingereicht hat, nicht dass das Gate erfüllt ist.

## 5. Stopp-Bedingungen

- Zwei Schreiber im selben Worktree. Erst Status prüfen, dann schreiben.
- `am start-foreground-service` aus der Shell. Der Service ist nicht exportiert. Start nur über den Button in der App.
- Öffentlicher Valhalla nur über den JDK-`java.net.http`-Fallback. Ktor-CIO allein ist an HandshakeFailure gescheitert.
- JUnit-Tests müssen `Unit` liefern. `runBlocking` als Rückgabe ist `InvalidTestClassError`.
- Kein `alma plan claim`, solange W6 in_progress ist und W7 pending. Der nächste sinnvolle Claim ist keiner.

## 6. Definition von „Final“

Final ist nicht 13/13 im Plan-Zähler. Final ist:

- W6 entweder done mit Geräte-/Usability-Beleg oder bewusst offen mit named gap.
- W7 pending, bis Signatur, Pilot und Betriebsprobe als Dateien existieren.
- Jede externe Geld- oder Werbequelle `unavailable`, bis der Vertrag außerhalb des Unit-Tests liegt.
- Ein Commit, den der Nutzer verlangt hat, ohne `package-lock.json`, ohne Secrets, mit dem Report-Pfad in der Nachricht.

Bis dahin ist der Stand: Gerüst und Verträge tragen, die Produktabnahme nicht.
