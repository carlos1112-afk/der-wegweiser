package de.wegweiser.app

import der.wegweiser.georouter.archive.ArchiveStore
import der.wegweiser.georouter.archive.ArchiveType
import der.wegweiser.georouter.archive.FileRouteArchive
import der.wegweiser.georouter.archive.GpsTrackPoint
import der.wegweiser.georouter.contracts.NavigationSessionV1
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

internal class MemoryStore : ArchiveStore {
    val files = linkedMapOf<String, String>()
    var full = false
    override suspend fun listIds(): List<String> = files.keys.toList()
    override suspend fun readText(id: String): String? = files[id]
    override suspend fun writeText(id: String, content: String) {
        if (full) throw IOException("voll")
        files[id] = content
    }

    override suspend fun delete(id: String): Boolean = files.remove(id) != null
}

class RideLogTest {
    private val store = MemoryStore()
    private var clock = 1_798_875_660_000L
    private val request = testRequest()
    private val session = NavigationSessionV1(sessionId = "s", originalRequest = request, originalRoute = testRoute(request))

    private fun log() = RideLog(CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined).also { it.open(FileRouteArchive(store) { clock++ }) }

    private fun track(metres: Int) = (0..metres step 20).map { GpsTrackPoint(52.52 + it / 111_195.0, 13.4, clock + it * 250L, 5.0) }

    @Test
    fun savedRideAppearsAtOnceAndAfterRestart() {
        val log = log()
        assertEquals(emptyList(), log.rides)
        log.save(session, track(400), "Tiergarten")
        log.save(session, track(200), null)
        assertEquals(listOf("Fahrt", "Richtung Tiergarten"), log.rides?.map { it.title })
        assertEquals(400.0, log.rides!!.last().summary.distanceM, 2.0)
        assertEquals(log.rides, log().rides)
    }

    @Test
    fun savedRideCanBeOpenedAndDeleted() {
        val log = log()
        log.save(session, track(400), "Tiergarten")
        val id = log.rides!!.single().id
        assertEquals(21, runBlocking { log.load(id) }?.track?.size)
        log.delete(id)
        assertEquals(emptyList(), log.rides)
        assertEquals(0, store.files.size)
        assertNull(runBlocking { log.load(id) })
    }

    @Test
    fun rideWithoutRealMovementLeavesNothing() {
        val log = log()
        log.save(session, emptyList(), "Tiergarten")
        log.save(session, track(40), "Tiergarten")
        assertEquals(emptyList(), log.rides)
        assertEquals(0, store.files.size)
        assertEquals(false, log.failed)
    }

    @Test
    fun fullStorageIsReportedUntilTheNextRideIsSaved() {
        val log = log()
        store.full = true
        log.save(session, track(400), null)
        assertEquals(true, log.failed)
        assertEquals(emptyList(), log.rides)
        store.full = false
        log.save(session, track(400), null)
        assertEquals(false, log.failed)
        assertEquals(1, log.rides?.size)
    }

    @Test
    fun plannedRoutesAndBrokenFilesAreNoRides() {
        runBlocking { FileRouteArchive(store) { clock++ }.saveRoute(testRoute(), ArchiveType.PLANNED_ROUTE) }
        store.files["kaputt"] = "{"
        assertEquals(emptyList(), assertNotNull(log().rides))
    }
}
