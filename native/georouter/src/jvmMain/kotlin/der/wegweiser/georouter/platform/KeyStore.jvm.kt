package der.wegweiser.georouter.platform

/** JVM/Server: kein sicherer Geräte-Speicher. Ehrlich nicht verfügbar. */
actual class KeyStore actual constructor() {
    actual fun put(key: String, value: ByteArray): Boolean =
        throw UnsupportedOperationException("KeyStore is not available on JVM/server")
    actual fun get(key: String): ByteArray? =
        throw UnsupportedOperationException("KeyStore is not available on JVM/server")
    actual fun remove(key: String): Boolean =
        throw UnsupportedOperationException("KeyStore is not available on JVM/server")
}
