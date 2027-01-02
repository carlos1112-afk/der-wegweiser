package der.wegweiser.georouter

import der.wegweiser.georouter.archive.ArchiveStore
import der.wegweiser.georouter.archive.ArchiveType
import der.wegweiser.georouter.archive.FileRouteArchive
import der.wegweiser.georouter.archive.GpsTrackPoint
import der.wegweiser.georouter.contracts.NavigationSessionV1
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeArchiveStore : ArchiveStore {
    val files = linkedMapOf<String, String>()
    override suspend fun listIds(): List<String> = files.keys.sorted()
    override suspend fun readText(id: String): String? = files[id]
    override suspend fun writeText(id: String, content: String) {
        files[id] = content
    }

    override suspend fun delete(id: String): Boolean = files.remove(id) != null
}

class FileRouteArchiveTest {
    private var clock = TEST_TIME

    private fun archive(store: FakeArchiveStore = FakeArchiveStore()) =
        FileRouteArchive(store) { clock }

    @Test
    fun routeRoundtripSurvivesSaveAndLoad() = runTest {
        val store = FakeArchiveStore()
        val archive = archive(store)
        val route = validateWithReferenceSha(destinationRequest())
        val entry = archive.saveRoute(route, ArchiveType.PLANNED_ROUTE)
        assertEquals(ArchiveType.PLANNED_ROUTE, entry.type)
        assertEquals(TEST_TIME, entry.savedAtMs)
        assertFalse(entry.legacyUnverified)
        val loaded = archive.loadRoute(entry.id)
        assertNotNull(loaded)
        assertEquals(entry.id, loaded.entry.id)
        assertEquals(route.contentHash, loaded.route.contentHash)
        assertEquals(route.requestHash, loaded.route.requestHash)
    }

    @Test
    fun twoSavesKeepBothVariants() = runTest {
        val store = FakeArchiveStore()
        val archive = archive(store)
        val route = validateWithReferenceSha(destinationRequest())
        val first = archive.saveRoute(route, ArchiveType.PLANNED_ROUTE)
        clock += 1000
        val second = archive.saveRoute(route, ArchiveType.UNDRIVEN_ROUTE)
        assertTrue(first.id != second.id)
        assertEquals(2, store.files.size)
        assertEquals(1, archive.list(ArchiveType.PLANNED_ROUTE).size)
        assertEquals(1, archive.list(ArchiveType.UNDRIVEN_ROUTE).size)
    }

    @Test
    fun listFiltersByTypeAndSortsNewestFirst() = runTest {
        val store = FakeArchiveStore()
        val archive = archive(store)
        val route = validateWithReferenceSha(destinationRequest())
        val older = archive.saveRoute(route, ArchiveType.PLANNED_ROUTE)
        clock += 1000
        val newer = archive.saveRoute(route, ArchiveType.PLANNED_ROUTE)
        clock += 1000
        val session = NavigationSessionV1(
            sessionId = "sess-1",
            originalRequest = destinationRequest(),
            originalRoute = route
        )
        archive.saveRide(session, listOf(GpsTrackPoint(52.52, 13.405, TEST_TIME, 5.0)))
        val planned = archive.list(ArchiveType.PLANNED_ROUTE)
        assertEquals(listOf(newer.id, older.id), planned.map { it.id })
        assertEquals(0, archive.list(ArchiveType.UNDRIVEN_ROUTE).size)
        assertEquals(1, archive.list(ArchiveType.RIDE).size)
    }

    @Test
    fun rideRoundtripRestoresSessionAndTrack() = runTest {
        val store = FakeArchiveStore()
        val archive = archive(store)
        val route = validateWithReferenceSha(destinationRequest())
        val session = NavigationSessionV1(
            sessionId = "sess-ride",
            originalRequest = destinationRequest(),
            originalRoute = route
        )
        val track = listOf(
            GpsTrackPoint(52.52, 13.405, TEST_TIME, 5.0),
            GpsTrackPoint(52.53, 13.405, TEST_TIME + 60_000, null)
        )
        val entry = archive.saveRide(session, track)
        assertEquals(ArchiveType.RIDE, entry.type)
        val loaded = archive.loadRide(entry.id)
        assertNotNull(loaded)
        assertEquals("sess-ride", loaded.session.sessionId)
        assertEquals(route.contentHash, loaded.session.originalRoute.contentHash)
        assertEquals(track, loaded.track)
    }

    @Test
    fun loadRejectsWrongKind() = runTest {
        val store = FakeArchiveStore()
        val archive = archive(store)
        val route = validateWithReferenceSha(destinationRequest())
        val session = NavigationSessionV1(
            sessionId = "sess-x",
            originalRequest = destinationRequest(),
            originalRoute = route
        )
        val ride = archive.saveRide(session, emptyList())
        assertNull(archive.loadRoute(ride.id))
        val planned = archive.saveRoute(route, ArchiveType.PLANNED_ROUTE)
        assertNull(archive.loadRide(planned.id))
    }

    @Test
    fun corruptedEntryIsIgnored() = runTest {
        val store = FakeArchiveStore()
        val archive = archive(store)
        val route = validateWithReferenceSha(destinationRequest())
        val entry = archive.saveRoute(route, ArchiveType.PLANNED_ROUTE)
        store.files[entry.id] = "{ kaputt"
        assertNull(archive.loadRoute(entry.id))
        assertEquals(0, archive.list(ArchiveType.PLANNED_ROUTE).size)
    }

    @Test
    fun tamperedRouteFailsIntegrityOnLoad() = runTest {
        val store = FakeArchiveStore()
        val archive = archive(store)
        val route = validateWithReferenceSha(destinationRequest())
        val entry = archive.saveRoute(route, ArchiveType.PLANNED_ROUTE)
        // Payload um ein Zeichen kürzen: decodiert nicht mehr / Hash passt nicht mehr.
        val envelope = store.files.getValue(entry.id)
        store.files[entry.id] = envelope.dropLast(4)
        assertNull(archive.loadRoute(entry.id))
    }

    @Test
    fun tamperedRideTrackFailsIntegrity() = runTest {
        val store = FakeArchiveStore()
        val archive = archive(store)
        val route = validateWithReferenceSha(destinationRequest())
        val session = NavigationSessionV1(
            sessionId = "sess-tamper",
            originalRequest = destinationRequest(),
            originalRoute = route
        )
        // Eindeutige Track-Koordinate, die in der Route-Geometrie nicht vorkommt.
        val track = listOf(GpsTrackPoint(11.111, 22.222, TEST_TIME, 7.5))
        val entry = archive.saveRide(session, track)
        // Gültiges JSON, aber ausschließlich die Track-Koordinate manipuliert.
        val json = store.files.getValue(entry.id)
        store.files[entry.id] = json.replace("22.222", "23.333")
        assertNull(archive.loadRide(entry.id))
        assertEquals(0, archive.list(ArchiveType.RIDE).size)
    }

    @Test
    fun deleteRemovesEntry() = runTest {
        val store = FakeArchiveStore()
        val archive = archive(store)
        val route = validateWithReferenceSha(destinationRequest())
        val entry = archive.saveRoute(route, ArchiveType.PLANNED_ROUTE)
        assertTrue(archive.delete(entry.id))
        assertTrue(!archive.delete(entry.id))
        assertNull(archive.loadRoute(entry.id))
        assertEquals(0, archive.list(ArchiveType.PLANNED_ROUTE).size)
    }

    @Test
    fun rideListShowsGoalAndMeasuredTrackNewestFirst() = runTest {
        val store = FakeArchiveStore()
        val archive = archive(store)
        val route = validateWithReferenceSha(destinationRequest())
        archive.saveRoute(route, ArchiveType.PLANNED_ROUTE)
        val session = NavigationSessionV1(sessionId = "s", originalRequest = destinationRequest(), originalRoute = route)
        val older = archive.saveRide(session, listOf(GpsTrackPoint(52.52, 13.405, TEST_TIME, 5.0), GpsTrackPoint(52.53, 13.405, TEST_TIME + 200_000, 5.0)), "Tiergarten")
        clock += 1000
        val newer = archive.saveRide(session, emptyList())
        val rides = archive.listRides()
        assertEquals(listOf(newer.id, older.id), rides.map { it.entry.id })
        assertEquals(listOf(null, "Tiergarten"), rides.map { it.label })
        assertNull(rides[0].summary)
        assertEquals(1_112.0, rides[1].summary!!.distanceM, 2.0)
        assertEquals("Tiergarten", archive.loadRide(older.id)?.label)
    }

    /** Das Alter des GPS-Starts darf beim späteren Öffnen nicht stören. */
    @Test
    fun rideCanStillBeOpenedMuchLater() = runTest {
        val store = FakeArchiveStore()
        val route = validateWithReferenceSha(destinationRequest())
        val session = NavigationSessionV1(sessionId = "s", originalRequest = destinationRequest(), originalRoute = route)
        val entry = archive(store).saveRide(session, listOf(GpsTrackPoint(52.52, 13.405, TEST_TIME, 5.0)))
        clock += 400L * 86_400_000
        assertNotNull(archive(store).loadRide(entry.id))
    }
}
