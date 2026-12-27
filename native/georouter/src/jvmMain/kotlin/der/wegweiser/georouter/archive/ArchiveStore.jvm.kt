package der.wegweiser.georouter.archive

/**
 * JVM/Server: kein locales Gerätearchiv. Persistence läuft serverseitig über
 * PostgresRouteArchive; ehrlich nicht verfügbar statt stillschweigend falscher Speicher.
 */
actual fun platformArchiveStore(): ArchiveStore =
    throw UnsupportedOperationException("local file archive is not available on JVM/server")