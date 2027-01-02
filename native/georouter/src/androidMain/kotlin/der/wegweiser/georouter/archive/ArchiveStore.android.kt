package der.wegweiser.georouter.archive

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private object AndroidArchiveStorage {
    @Volatile private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    val dir: File?
        get() = appContext?.let {
            File(it.filesDir, "wegweiser-archive").apply { mkdirs() }
        }
}

/** Initialisiert das app-private Archiv (filesDir/wegweiser-archive). Einmal beim App-Start. */
fun initRouteArchive(context: Context) {
    AndroidArchiveStorage.init(context)
    // Halbe Einträge aus einem Schreiben, das mit dem Prozess endete.
    AndroidArchiveStorage.dir?.listFiles { file -> file.name.endsWith(".json.tmp") }?.forEach { it.delete() }
}

private val ID_PATTERN = Regex("[a-z0-9_-]{1,64}")

actual fun platformArchiveStore(): ArchiveStore = object : ArchiveStore {
    private fun dir(): File =
        AndroidArchiveStorage.dir ?: throw IllegalStateException("route archive not initialized")

    private fun file(id: String): File {
        require(ID_PATTERN.matches(id)) { "invalid archive id" }
        return File(dir(), "$id.json")
    }

    override suspend fun listIds(): List<String> = withContext(Dispatchers.IO) {
        val files = dir().listFiles() ?: return@withContext emptyList()
        files
            .filter { it.isFile && it.name.endsWith(".json") }
            .map { it.name.removeSuffix(".json") }
            .sorted()
    }

    override suspend fun readText(id: String): String? = withContext(Dispatchers.IO) {
        runCatching { file(id).takeIf { it.isFile }?.readText() }.getOrNull()
    }

    override suspend fun writeText(id: String, content: String) {
        withContext(Dispatchers.IO) {
            // Atomar: erst .tmp schreiben, dann umbenennen; kein halber Eintrag bei Abbruch.
            val target = file(id)
            val tmp = File(target.parentFile, target.name + ".tmp")
            try {
                tmp.writeText(content)
                if (!tmp.renameTo(target)) {
                    target.delete()
                    if (!tmp.renameTo(target)) throw java.io.IOException("archive write failed: $id")
                }
            } catch (e: java.io.IOException) {
                // Bei vollem Speicher bliebe sonst ein unsichtbarer, halber Eintrag liegen.
                tmp.delete()
                throw e
            }
        }
    }

    override suspend fun delete(id: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { file(id).delete() }.getOrDefault(false)
    }
}