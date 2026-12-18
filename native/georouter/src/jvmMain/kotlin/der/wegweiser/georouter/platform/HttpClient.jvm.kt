package der.wegweiser.georouter.platform

import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse as JdkResponse
import java.time.Duration

/** JVM/Server: echter HTTP-Client über java.net.http. */
actual class HttpClient actual constructor(timeoutMs: Long) {
    private val client = java.net.http.HttpClient.newBuilder()
        .connectTimeout(Duration.ofMillis(timeoutMs)).build()

    actual suspend fun get(url: String): HttpResponse {
        val req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).GET().build()
        val resp = client.send(req, JdkResponse.BodyHandlers.ofString())
        return HttpResponse(resp.statusCode(), resp.body())
    }

    actual suspend fun postJson(url: String, body: String): HttpResponse {
        val req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build()
        val resp = client.send(req, JdkResponse.BodyHandlers.ofString())
        return HttpResponse(resp.statusCode(), resp.body())
    }
}
