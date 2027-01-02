package der.wegweiser.georouter.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

actual class HttpClient actual constructor(timeoutMs: Long) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .build()

    actual suspend fun get(url: String): HttpResponse = execute(
        Request.Builder().url(url).get().build()
    )

    actual suspend fun postJson(url: String, body: String): HttpResponse = execute(
        Request.Builder()
            .url(url)
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
    )

    private suspend fun execute(request: Request): HttpResponse = withContext(Dispatchers.IO) {
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    // Reißt die Verbindung erst beim Lesen ab, meldet OkHttp das nicht mehr über onFailure.
                    val result = runCatching { response.use { HttpResponse(it.code, it.body?.string().orEmpty()) } }
                    if (cont.isActive) cont.resumeWith(result)
                }
            })
        }
    }
}
