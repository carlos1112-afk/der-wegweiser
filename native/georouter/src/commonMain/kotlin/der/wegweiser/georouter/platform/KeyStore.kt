package der.wegweiser.georouter.platform

/**
 * Sichere Schlüssel-/Wertspeicherung für sensible Sessiondaten.
 * Android: Android Keystore; iOS: Keychain.
 */
expect class KeyStore() {
    fun put(key: String, value: ByteArray): Boolean
    fun get(key: String): ByteArray?
    fun remove(key: String): Boolean
}
