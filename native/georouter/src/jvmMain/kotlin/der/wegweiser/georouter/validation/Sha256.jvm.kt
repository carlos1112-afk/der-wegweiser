package der.wegweiser.georouter.validation

import java.security.MessageDigest

/** JVM/Server: echte SHA-256-Implementierung. */
actual suspend fun sha256(input: String): String =
    MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        .joinToString("") { "%02x".format(it) }
