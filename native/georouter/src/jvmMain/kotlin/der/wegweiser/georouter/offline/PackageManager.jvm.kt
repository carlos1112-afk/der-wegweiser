package der.wegweiser.georouter.offline

import der.wegweiser.georouter.contracts.Coordinate

/** JVM/Server: keine .rd5-Pakete auf dem Server. Ehrlich nicht verfügbar. */
actual class PackageManager actual constructor() {
    actual suspend fun fetchManifest(url: String): PackageManifest =
        throw UnsupportedOperationException("PackageManager is not available on JVM/server")
    actual suspend fun download(info: PackageInfo, onProgress: (Long) -> Unit): Boolean =
        throw UnsupportedOperationException("PackageManager is not available on JVM/server")
    actual suspend fun verify(info: PackageInfo): Boolean = false
    actual suspend fun activate(id: String): Boolean = false
    actual suspend fun remove(id: String): Boolean = false
    actual fun hasActivePackage(): Boolean = false
    actual fun activePackageVersion(): String? = null
    actual fun coverageChecker(): CoverageChecker =
        throw UnsupportedOperationException("PackageManager is not available on JVM/server")
    actual fun isCovered(point: Coordinate): Boolean = false
}
