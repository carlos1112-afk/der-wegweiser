package der.wegweiser.georouter.offline

import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.validation.canonicalJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class PackageManifest(
    val version: Int,
    val signature: String,
    val packages: List<PackageInfo>
) {
    init {
        require(version == 1) { "unsupported manifest version $version" }
        require(signature.length in 1..1024) { "manifest signature required" }
        require(packages.size <= 10_000) { "too many packages in manifest" }
    }
}

@Serializable
data class PackageInfo(
    val id: String,
    val dataVersion: String,
    val sha256: String,
    val byteSize: Long,
    val dataAge: String,
    val profiles: List<String>,
    val compatibilityVersion: Int,
    val minLat: Double,
    val maxLat: Double,
    val minLng: Double,
    val maxLng: Double
) {
    init {
        // id landet im Dateinamen -> keine Pfadseparatoren/Traversal zulassen.
        require(isValidPackageId(id)) { "package id invalid: '$id'" }
        require(dataVersion.length in 1..128) { "dataVersion invalid" }
        require(sha256.length == 64 && sha256.all { it in '0'..'9' || it in 'a'..'f' }) { "package sha256 invalid" }
        require(byteSize > 0) { "byteSize must be positive" }
        require(dataAge.length in 1..64) { "dataAge invalid" }
        require(profiles.isNotEmpty() && profiles.all { it.length in 1..64 }) { "profiles invalid" }
        require(compatibilityVersion >= 1) { "compatibilityVersion invalid" }
        require(
            minLat.isFinite() && maxLat.isFinite() && minLat in -90.0..90.0 && maxLat in -90.0..90.0 && minLat <= maxLat
        ) { "coverage latitude bounds invalid" }
        require(
            minLng.isFinite() && maxLng.isFinite() && minLng in -180.0..180.0 && maxLng in -180.0..180.0 && minLng <= maxLng
        ) { "coverage longitude bounds invalid" }
    }
}

/** Einzige Quelle für Paket-ID-Regeln; Dateinamen dürfen nie aus dem Paketordner ausbrechen. */
fun isValidPackageId(id: String): Boolean {
    if (id.length !in 1..128) return false
    if (!id.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' }) return false
    if (id == "." || id == ".." || ".." in id) return false
    return true
}

/**
 * Kanonische Nutzlast für die Manifest-Signatur: JSON-Objekt ohne das Feld `signature`,
 * sortierte Schlüssel, keine Whitespaces. Signiert wird exakt diese UTF-8-Bytefolge.
 */
fun manifestSigningPayload(body: String): String {
    val element = RoutingJson.parseToJsonElement(body)
    val obj = element as? JsonObject ?: throw IllegalArgumentException("manifest must be an object")
    require("signature" in obj) { "manifest signature missing" }
    return canonicalJson(JsonObject(obj - "signature"))
}
