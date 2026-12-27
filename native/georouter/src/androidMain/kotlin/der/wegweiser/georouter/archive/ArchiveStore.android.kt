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
        withContext(Dispatchers.IO) { file(id).writeText(content) }
    }

    override suspend fun delete(id: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { file(id).delete() }.getOrDefault(false)
    }
}