package der.wegweiser.georouter.validation

/** iOS: reine Kotlin-Implementierung als Common-Referenz (identische Hashes auf allen Plattformen). */
actual suspend fun sha256(input: String): String = PureSha256.hashHex(input)
