package der.wegweiser.georouter.archive

/**
 * Minimale Datei-Abstraktion für das Gerätearchiv: eine Textdatei pro Eintrag.
 * Plattform-Implementierungen liegen in androidMain/iosMain; Tests injizieren einen Fake.
 */
interface ArchiveStore {
    /** IDs aller gespeicherten Einträge (Dateiname ohne Endung), aufsteigend sortiert. */
    suspend fun listIds(): List<String>

    /** Inhalt des Eintrags oder null, wenn er nicht existiert. */
    suspend fun readText(id: String): String?

    /** Schreibt den Eintrag (überschreibt eine gleichnamige Datei). */
    suspend fun writeText(id: String, content: String)

    /** Entfernt den Eintrag; true wenn etwas gelöscht wurde. */
    suspend fun delete(id: String): Boolean
}

/**
 * Plattformspezifischer Standard-Speicher:
 * Android app-privat `filesDir/wegweiser-archive`, iOS `Documents/wegweiser-archive`.
 * Auf Android ohne vorheriges [initRouteArchive] wird fail-closed abgelehnt.
 */
expect fun platformArchiveStore(): ArchiveStore