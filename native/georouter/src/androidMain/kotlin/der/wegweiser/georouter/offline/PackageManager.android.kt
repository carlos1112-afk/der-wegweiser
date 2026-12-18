package der.wegweiser.georouter.offline

import android.content.Context
import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.contracts.RoutingLimits
import der.wegweiser.georouter.platform.HttpClient
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Dateibasierte Paketverwaltung unter filesDir/brouter:
 * <baseDir>/<id>.rd5.part (Download, SHA-256-geprüft) → <baseDir>/active/<id>.rd5 (atomar).
 * Beim Aktivieren bleibt die alte Version erhalten, bis die neue vollständig übernommen ist.
 * Muss vor Nutzung über [init] mit Context, HttpClient und Download-Basis-URL versorgt werden.
 */
actual class PackageManager actual constructor() {
    private val context: Context
        get() = requireNotNull(appContext) { "PackageManager.init(context, httpClient, downloadBaseUrl) not called" }
    private val http: HttpClient
        get() = requireNotNull(httpClient) { "PackageManager.init(context, httpClient, downloadBaseUrl) not called" }
    private val baseUrl: String
        get() = requireNotNull(downloadBaseUrl) { "PackageManager.init(context, httpClient, downloadBaseUrl) not called" }.trimEnd('/')

    private val baseDir: File get() = File(context.filesDir, "brouter").apply { mkdirs() }
    private val activeDir: File get() = File(baseDir, "active").apply { mkdirs() }
    private val markerFile: File get() = File(baseDir, "active.version")
    private val manifestFile: File get() = File(baseDir, "manifest.json")

    /** Erzwingt, dass der aufgelöste Pfad direkt im Zielordner liegt (kein Traversal). */
    private fun resolveIn(dir: File, name: String): File {
        val base = dir.canonicalFile
        val candidate = File(base, name).canonicalFile
        check(candidate.parentFile == base) { "package path escapes base directory" }
        return candidate
    }

    private fun partFile(id: String): File = resolveIn(baseDir, "$id.rd5.part")
    private fun activeFile(id: String): File = resolveIn(activeDir, "$id.rd5")
    private fun backupFile(id: String): File = resolveIn(activeDir, "$id.rd5.bak")

    private val binaryClient: OkHttpClient by lazy { OkHttpClient() }

    actual suspend fun fetchManifest(url: String): PackageManifest {
        val response = http.get(url)
        if (!response.isSuccessful) throw IllegalStateException("manifest HTTP ${response.statusCode}")
        return withContext(Dispatchers.IO) {
            val manifest = decodeVerifiedManifest(response.body)
            validatedManifest = manifest
            val temp = File(baseDir, "manifest.json.part")
            temp.writeText(response.body)
            if (manifestFile.exists()) manifestFile.delete()
            if (!temp.renameTo(manifestFile)) {
                manifestFile.writeText(response.body)
                temp.delete()
            }
            manifest
        }
    }

    actual suspend fun download(info: PackageInfo, onProgress: (Long) -> Unit): Boolean {
        if (!isValidPackageId(info.id)) return false
        val target = partFile(info.id)
        // Bereits vollständige .part-Datei (Hash stimmt) nicht erneut laden.
        if (target.isFile && hashMatches(target, info.sha256)) return true
        if (!downloadBinary("$baseUrl/${info.id}.rd5", target, onProgress)) return false
        return hashMatches(target, info.sha256)
    }

    actual suspend fun verify(info: PackageInfo): Boolean = withContext(Dispatchers.IO) {
        if (!isValidPackageId(info.id)) return@withContext false
        val part = partFile(info.id)
        if (part.isFile) return@withContext hashMatches(part, info.sha256)
        val active = activeFile(info.id)
        active.isFile && hashMatches(active, info.sha256)
    }

    actual suspend fun activate(id: String): Boolean = withContext(Dispatchers.IO) {
        if (!isValidPackageId(id)) return@withContext false
        synchronized(lock) {
            val part = partFile(id)
            if (!part.isFile) return@synchronized false
            val info = currentManifest()?.packages?.firstOrNull { it.id == id } ?: return@synchronized false
            if (!hashMatches(part, info.sha256)) {
                part.delete()
                return@synchronized false
            }
            val target = activeFile(id)
            val backup = backupFile(id)
            if (backup.exists()) backup.delete()
            val hadOld = target.isFile
            // Alte Version beiseitelegen, nicht loeschen: bei Fehler wird sie zurueckgerollt.
            if (hadOld && !target.renameTo(backup)) return@synchronized false
            val installed = part.renameTo(target) || run {
                try {
                    part.copyTo(target, overwrite = true)
                    if (target.length() == part.length() && part.delete()) true else {
                        target.delete()
                        false
                    }
                } catch (_: IOException) {
                    target.delete()
                    false
                }
            }
            if (!installed) {
                if (hadOld && !target.exists()) backup.renameTo(target)
                return@synchronized false
            }
            backup.delete()
            val markers = readMarkers()
            markers[id] = info.dataVersion
            writeMarkers(markers)
            true
        }
    }

    actual suspend fun remove(id: String): Boolean = withContext(Dispatchers.IO) {
        if (!isValidPackageId(id)) return@withContext false
        synchronized(lock) {
            val partGone = partFile(id).let { !it.exists() || it.delete() }
            val activeGone = activeFile(id).let { !it.exists() || it.delete() }
            val backupGone = backupFile(id).let { !it.exists() || it.delete() }
            if (partGone && activeGone && backupGone) {
                val markers = readMarkers()
                if (markers.remove(id) != null) writeMarkers(markers)
                true
            } else false
        }
    }

    actual fun hasActivePackage(): Boolean = hasRd5(activeDir)

    actual fun activePackageVersion(): String? = synchronized(lock) {
        val markers = readMarkers()
        markers.entries.lastOrNull { isValidPackageId(it.key) && activeFile(it.key).isFile }?.value
    }

    actual fun coverageChecker(): CoverageChecker =
        CoverageChecker(currentManifest()?.packages?.filter { activeFile(it.id).isFile } ?: emptyList())

    actual fun isCovered(point: Coordinate): Boolean = coverageChecker().isCovered(point)

    /** Binärdownload per OkHttp nach [target]; [onProgress] erhält den kumulativen Byte-Stand. */
    private suspend fun downloadBinary(url: String, target: File, onProgress: (Long) -> Unit): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(url).build()
                binaryClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@withContext false
                    val body = response.body ?: return@withContext false
                    val expected = body.contentLength()
                    target.outputStream().use { out ->
                        val input = body.byteStream()
                        val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
                        var written = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            written += read
                            onProgress(written)
                        }
                        out.flush()
                        if (expected > 0 && written != expected) throw IOException("incomplete download: $written/$expected bytes")
                    }
                }
                true
            } catch (e: Exception) {
                target.delete()
                false
            }
        }

    private fun hashMatches(file: File, expectedSha256: String): Boolean =
        sha256Hex(file).equals(expectedSha256, ignoreCase = true)

    /** SHA-256 (hex, lowercase) der Datei – gestreamt, damit auch große .rd5-Pakete ohne Heap-Last prüfbar sind. */
    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun currentManifest(): PackageManifest? {
        validatedManifest?.let { return it }
        val fromDisk = try {
            if (manifestFile.isFile) RoutingJson.decodeFromString(PackageManifest.serializer(), manifestFile.readText()) else null
        } catch (_: Exception) {
            null
        }
        if (fromDisk != null) validatedManifest = fromDisk
        return fromDisk
    }

    /** Größenlimit, strikte Decodierung und echte RSA-Signaturprüfung gegen den konfigurierten Schlüssel. */
    private fun decodeVerifiedManifest(body: String): PackageManifest {
        if (body.encodeToByteArray().size > RoutingLimits.MAX_ARTIFACT_BYTES) {
            throw IllegalArgumentException("manifest exceeds artifact limit")
        }
        val manifest = RoutingJson.decodeFromString(PackageManifest.serializer(), body)
        val key = manifestPublicKeyPem
            ?: throw IllegalStateException("manifest public key not configured")
        if (!ManifestSignatureVerifier.verify(body, manifest.signature, key)) {
            throw IllegalArgumentException("manifest signature invalid")
        }
        return manifest
    }

    private fun readMarkers(): LinkedHashMap<String, String> {
        val result = LinkedHashMap<String, String>()
        if (!markerFile.isFile) return result
        for (line in markerFile.readLines()) {
            val tab = line.indexOf('\t')
            if (tab > 0 && tab < line.length - 1) {
                val id = line.substring(0, tab)
                if (isValidPackageId(id)) result[id] = line.substring(tab + 1)
            }
        }
        return result
    }

    private fun writeMarkers(markers: Map<String, String>) {
        if (markers.isEmpty()) {
            markerFile.delete()
            return
        }
        val temp = File(baseDir, "active.version.part")
        temp.writeText(markers.entries.joinToString("\n") { "${it.key}\t${it.value}" })
        if (markerFile.exists()) markerFile.delete()
        if (!temp.renameTo(markerFile)) {
            markerFile.writeText(temp.readText())
            temp.delete()
        }
    }

    private fun hasRd5(dir: File): Boolean =
        dir.listFiles { file -> file.isFile && file.name.endsWith(".rd5") }?.isNotEmpty() == true

    companion object {
        private const val DOWNLOAD_BUFFER_BYTES = 64 * 1024
        private val lock = Any()

        @Volatile private var validatedManifest: PackageManifest? = null
        @Volatile private var appContext: Context? = null
        @Volatile private var httpClient: HttpClient? = null
        @Volatile private var downloadBaseUrl: String? = null
        @Volatile private var manifestPublicKeyPem: String? = null

        fun init(
            context: Context,
            httpClient: HttpClient,
            downloadBaseUrl: String,
            manifestPublicKeyPem: String? = null
        ) {
            appContext = context.applicationContext
            this.httpClient = httpClient
            this.downloadBaseUrl = downloadBaseUrl
            this.manifestPublicKeyPem = manifestPublicKeyPem
            validatedManifest = null
        }
    }
}
