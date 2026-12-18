package der.wegweiser.georouter.validation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

actual suspend fun sha256(input: String): String = withContext(Dispatchers.IO) {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    digest.digest(input.encodeToByteArray()).joinToString("") { "%02x".format(it) }
}
