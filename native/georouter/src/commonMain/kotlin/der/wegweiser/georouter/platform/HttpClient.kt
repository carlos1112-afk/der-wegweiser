package der.wegweiser.georouter.platform

data class HttpResponse(
    val statusCode: Int,
    val body: String,
    val isSuccessful: Boolean = statusCode in 200..299
)

/** Minimaler HTTP-Client für Betreiber-Callables; Timeout und Abbruch durch den Aufrufer. */
expect class HttpClient(timeoutMs: Long = 10_000L) {
    suspend fun get(url: String): HttpResponse
    suspend fun postJson(url: String, body: String): HttpResponse
}
