package der.wegweiser.georouter.archive

import der.wegweiser.georouter.contracts.NavigationSessionV1
import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.validation.PureSha256
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** Was für Inhalt ein Archiv-Eintrag hält. */
enum class ArchiveKind { ROUTE, RIDE }

@Serializable
internal data class ArchiveEnvelope(
    val version: Int = 1,
    val id: String,
    val kind: ArchiveKind,
    val type: ArchiveType,
    val savedAtMs: Long,
    val payload: String,
    // Deckt den gesamten Inhalt inkl. Fahr-Track ab. Ohne passenden Hash gilt der Eintrag als defekt.
    val contentHash: String
)

@Serializable
internal data class RidePayload(
    val sessionJson: String,
    val track: List<GpsTrackPoint>,
    val label: String? = null
)

/**
 * Persistiertes Gerätearchiv auf [ArchiveStore]-Basis: ein JSON-Envelope pro Eintrag,
 * ID abgeleitet aus Art, Zeitstempel und Inhalt (SHA-256). Neue Varianten überschreiben
 * keine alten Einträge. Beim Laden geht alles durch [ArchiveSerializer] mit
 * Hash-Prüfung; Manipulation oder defekte Dateien werden als „nicht gefunden“ behandelt.
 */
class FileRouteArchive(
    private val store: ArchiveStore,
    private val nowMs: () -> Long
) : RouteArchive {

    override suspend fun saveRoute(route: ValidatedRouteV1, type: ArchiveType): ArchiveEntry {
        val payload = ArchiveSerializer.serializeRoute(route)
        return persist(ArchiveKind.ROUTE, type, payload)
    }

    override suspend fun saveRide(session: NavigationSessionV1, track: List<GpsTrackPoint>, label: String?): ArchiveEntry {
        val payload = RoutingJson.encodeToString(
            RidePayload.serializer(),
            RidePayload(ArchiveSerializer.serializeSession(session), track, label)
        )
        return persist(ArchiveKind.RIDE, ArchiveType.RIDE, payload)
    }

    override suspend fun loadRoute(id: String): ArchivedRoute? {
        val envelope = decode(id) ?: return null
        if (envelope.kind != ArchiveKind.ROUTE) return null
        val route = ArchiveSerializer.deserializeRoute(envelope.payload).getOrNull() ?: return null
        return ArchivedRoute(entryOf(envelope), route)
    }

    override suspend fun loadRide(id: String): ArchivedRide? {
        val envelope = decode(id) ?: return null
        if (envelope.kind != ArchiveKind.RIDE) return null
        val payload = ridePayload(envelope) ?: return null
        val session = ArchiveSerializer.deserializeSession(payload.sessionJson).getOrNull() ?: return null
        return ArchivedRide(entryOf(envelope), session, payload.track, payload.label)
    }

    override suspend fun list(type: ArchiveType): List<ArchiveEntry> =
        store.listIds()
            .mapNotNull { decode(it) }
            .filter { it.type == type }
            .sortedByDescending { it.savedAtMs }
            .map { entryOf(it) }

    override suspend fun listRides(): List<RideEntry> =
        store.listIds()
            .mapNotNull { id ->
                val envelope = decode(id)?.takeIf { it.kind == ArchiveKind.RIDE } ?: return@mapNotNull null
                val payload = ridePayload(envelope) ?: return@mapNotNull null
                RideEntry(entryOf(envelope), payload.label, summarize(payload.track))
            }
            .sortedByDescending { it.entry.savedAtMs }

    private fun ridePayload(envelope: ArchiveEnvelope): RidePayload? =
        runCatching { RoutingJson.decodeFromString(RidePayload.serializer(), envelope.payload) }.getOrNull()

    override suspend fun delete(id: String): Boolean = store.delete(id)

    private suspend fun persist(kind: ArchiveKind, type: ArchiveType, payload: String): ArchiveEntry {
        val at = nowMs()
        val id = "arch-" + PureSha256.hashHex("$kind|$type|$at|$payload").take(32)
        val contentHash = PureSha256.hashHex("v1|${kind.name}|${type.name}|$at|$payload")
        val envelope = ArchiveEnvelope(
            id = id,
            kind = kind,
            type = type,
            savedAtMs = at,
            payload = payload,
            contentHash = contentHash,
        )
        store.writeText(id, RoutingJson.encodeToString(ArchiveEnvelope.serializer(), envelope))
        return entryOf(envelope)
    }

    private suspend fun decode(id: String): ArchiveEnvelope? = runCatching {
        val text = store.readText(id) ?: return@runCatching null
        val envelope = RoutingJson.decodeFromString(ArchiveEnvelope.serializer(), text)
        require(envelope.version == 1 && envelope.id == id) { "archive envelope inconsistent" }
        val expected = PureSha256.hashHex(
            "v1|${envelope.kind.name}|${envelope.type.name}|${envelope.savedAtMs}|${envelope.payload}",
        )
        require(envelope.contentHash == expected) { "archive content hash mismatch" }
        envelope
    }.getOrNull()

    private fun entryOf(envelope: ArchiveEnvelope) = ArchiveEntry(
        id = envelope.id,
        type = envelope.type,
        savedAtMs = envelope.savedAtMs,
        legacyUnverified = false
    )
}