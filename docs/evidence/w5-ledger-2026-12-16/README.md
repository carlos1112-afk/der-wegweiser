# W5 Folge: Postgres-Write 2026-12-16

Befehl: `docker start wegweiser-postgis`, danach `:server:test --tests de.wegweiser.server.PostgresLedgerWriteTest` mit JDBC-URL auf 127.0.0.1:5432/wegweiser. Zugangsdaten nur aus der bestehenden Container-Env, nicht ins Repo.

Rohausgabe:
- Gradle BUILD SUCCESSFUL.
- `rowcount.txt`: 1 row, 1 distinct idempotency key für `reason=w5-proof`.
- Gelesene Zeile: `earn`, amount 25, source `server:test`. Zweiter Append derselben Key war Duplicate, Client-Actor `client_booking_forbidden`, deshalb keine zweite Zeile.

Was das belegt: Ein Server-Write ist in Postgres angekommen und ein Replay hat nicht doppelt gebucht.

Was es nicht belegt: Opt-in, Export, Löschung, Moderation, Ads/Offerwall/Partner, Produktion. W5:B1 bleibt beim bereits eingereichten In-Memory-Beleg. Dieser Lauf öffnet den Block nicht neu und reicht ihn nicht erneut ein.
