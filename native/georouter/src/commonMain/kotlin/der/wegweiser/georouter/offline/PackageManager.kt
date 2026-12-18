package der.wegweiser.georouter.offline

import der.wegweiser.georouter.contracts.Coordinate

/**
 * Verwaltung lokaler .rd5-Pakete: Download mit Fortsetzung, SHA-256-Prüfung, atomare Aktivierung.
 * Die alte funktionierende Version bleibt bis zum erfolgreichen Wechsel aktiv.
 */
expect class PackageManager() {
    suspend fun fetchManifest(url: String): PackageManifest
    suspend fun download(info: PackageInfo, onProgress: (Long) -> Unit = {}): Boolean
    suspend fun verify(info: PackageInfo): Boolean
    suspend fun activate(id: String): Boolean
    suspend fun remove(id: String): Boolean
    fun hasActivePackage(): Boolean
    fun activePackageVersion(): String?
    fun coverageChecker(): CoverageChecker
    fun isCovered(point: Coordinate): Boolean
}
