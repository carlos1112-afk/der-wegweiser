package der.wegweiser.georouter.platform

import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLResponse
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.sharedSession
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** NSURLSession (sharedSession) mit Cancellation-Support: Abbruch bricht den DataTask ab. */
actual class HttpClient actual constructor(timeoutMs: Long) {
    actual suspend fun get(url: String): HttpResponse = execute(url, null)
    actual suspend fun postJson(url: String, body: String): HttpResponse = execute(url, body)

    private suspend fun execute(url: String, body: String?): HttpResponse = suspendCancellableCoroutine { cont ->
        val nsUrl = NSURL.URLWithString(url)
            ?: return@suspendCancellableCoroutine cont.resumeWithException(IllegalArgumentException("invalid url $url"))
        // NSMutableURLRequest für Methode, Body und Timeout
        val request = NSMutableURLRequest.requestWithURL(nsUrl)
        request.HTTPMethod = if (body == null) "GET" else "POST"
        request.timeoutInterval = timeoutMs / 1000.0
        if (body != null) {
            request.HTTPBody = NSString.create(string = body).dataUsingEncoding(NSUTF8StringEncoding)
            request.setValueForHTTPHeaderField("application/json", "Content-Type")
        }
        val task = sharedSession.dataTaskWithRequest(request) { data: NSData?, response: NSURLResponse?, error: NSError? ->
            if (error != null) {
                if (cont.isActive) cont.resumeWithException(IllegalStateException(error.localizedDescription))
                return@dataTaskWithRequest
            }
            val code = (response as? NSHTTPURLResponse)?.statusCode?.toInt() ?: 0
            val text = data?.let { NSString.create(it, NSUTF8StringEncoding) as String? } ?: ""
            if (cont.isActive) cont.resume(HttpResponse(code, text))
        }
        cont.invokeOnCancellation { task.cancel() }
        task.resume()
    }
}
