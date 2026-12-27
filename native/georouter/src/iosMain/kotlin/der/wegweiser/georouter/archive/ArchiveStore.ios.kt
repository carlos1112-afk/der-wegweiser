package der.wegweiser.georouter.archive

import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSURL
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.stringWithContentsOfFileEncodingError
import platform.posix.mkdir

private const val ARCHIVE_DIR_NAME = "wegweiser-archive"

/** Pfad zu Documents/wegweiser-archive; legt das Verzeichnis bei Bedarf an. */
private fun archiveDirPath(): String? {
    val fm = NSFileManager.defaultManager
    val urls = fm.URLsForDirectory(NSDocumentDirectory, inDomains = NSUserDomainMask)
    val documents = urls?.firstOrNull() as? NSURL ?: return null
    val dirUrl = documents.URLByAppendingPathComponent(ARCHIVE_DIR_NAME) ?: return null
    val path = dirUrl.path ?: return null
    if (!fm.fileExistsAtPath(path)) {
        // Documents existiert immer; ein seuliges mkdir genügt (EEXIST ignorieren).
        mkdir(path, 0u)
    }
    return path
}

private const val ID_PATTERN_START = 0

actual fun platformArchiveStore(): ArchiveStore = object : ArchiveStore {
    private fun isValidId(id: String): Boolean =
        id.length in 1..64 && id.all { c ->
            c in 'a'..'z' || c in '0'..'9' || c == '_' || c == '-'
        }

    private fun filePath(id: String): String? {
        if (!isValidId(id)) return null
        val dir = archiveDirPath() ?: return null
        return "$dir/$id.json"
    }

    override suspend fun listIds(): List<String> {
        val dir = archiveDirPath() ?: return emptyList()
        val fm = NSFileManager.defaultManager
        val names = fm.contentsOfDirectoryAtPath(dir, null) ?: return emptyList()
        return names
            .filterIsInstance<String>()
            .filter { it.endsWith(".json") }
            .map { it.removeSuffix(".json") }
            .sorted()
    }

    override suspend fun readText(id: String): String? {
        val path = filePath(id) ?: return null
        return NSString.stringWithContentsOfFileEncodingError(path, NSUTF8StringEncoding, null)
    }

    override suspend fun writeText(id: String, content: String) {
        val path = filePath(id) ?: throw IllegalArgumentException("invalid archive id")
        val ns = NSString.create(string = content)
        ns.writeToFile(path, true, NSUTF8StringEncoding, null)
    }

    override suspend fun delete(id: String): Boolean {
        val path = filePath(id) ?: return false
        val fm = NSFileManager.defaultManager
        return fm.removeItemAtPath(path, null)
    }
}