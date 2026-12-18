package der.wegweiser.georouter.offline

import der.wegweiser.georouter.contracts.Coordinate

/** Kein Offline-Routing auf iOS in V1: alle Operationen melden explizit Nichtverfügbarkeit. */
actual class PackageManager actual constructor() {
    actual suspend fun fetchManifest(url: String): PackageManifest =
        throw UnsupportedOperationException("offline packages not available on iOS")

    actual suspend fun download(info: PackageInfo, onProgress: (Long) -> Unit): Boolean = false

    actual suspend fun verify(info: PackageInfo): Boolean = false

    actual suspend fun activate(id: String): Boolean = false

    actual suspend fun remove(id: String): Boolean = false

    actual fun hasActivePackage(): Boolean = false

    actual fun activePackageVersion(): String? = null

    actual fun coverageChecker(): CoverageChecker = CoverageChecker(emptyList())

    actual fun isCovered(point: Coordinate): Boolean = false
}
