package de.wegweiser.app

import de.wegweiser.app.planning.GeoRequests
import de.wegweiser.app.planning.Located
import de.wegweiser.app.planning.LocationProblem
import de.wegweiser.app.planning.MyLocation
import de.wegweiser.app.planning.Place
import de.wegweiser.app.planning.PlanInput
import de.wegweiser.app.planning.Planner
import de.wegweiser.app.planning.Position
import de.wegweiser.app.planning.RouteEnd
import de.wegweiser.app.planning.bestFix
import de.wegweiser.app.planning.positionNote
import de.wegweiser.app.planning.problemText
import de.wegweiser.app.planning.wayAnswer
import de.wegweiser.app.ui.Format
import de.wegweiser.core.device.LocationFix
import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.geo.MetricValue
import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.LocationSource
import der.wegweiser.georouter.contracts.RouteLocation
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingCapabilitiesV1
import der.wegweiser.georouter.contracts.RoutingError
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.planning.RouteCoordinator
import der.wegweiser.georouter.planning.RoutePlanner
import der.wegweiser.georouter.platform.HttpClient
import der.wegweiser.georouter.platform.HttpResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlannerTest {
    private val alex = Place("Alexanderplatz", "10178 Berlin, Mitte", 52.5219, 13.4133)
    private val field = Place("Tempelhofer Feld", "Berlin", 52.47, 13.40)
    private val here = Position(Place(MyLocation.LABEL, "", 52.5, 13.3), accuracyM = 12.0, atMs = 1_000)

    private val asked = mutableListOf<RouteRequestV1.Destination>()
    private var serverWaits: CompletableDeferred<Unit>? = null
    private val http = HttpClient(timeoutMs = 1L)

    private val capabilities = RoutingCapabilitiesV1(
        version = 1, coverage = emptyList(), profiles = listOf("bicycle"), hardCriteria = emptyList(), localEngine = null,
        priceVersion = "none", freeEnabled = true, premiumEnabled = false, offlineEnabled = false,
    )
    private val server = object : RoutePlanner {
        override val capabilities = this@PlannerTest.capabilities
        override suspend fun isAvailable() = true
        override suspend fun cancel() = Unit
        override suspend fun plan(request: RouteRequestV1): Result<ValidatedRouteV1> {
            asked += request as RouteRequestV1.Destination
            serverWaits?.await()
            return Result.failure(RoutingError(RoutingErrorCode.NO_ROUTE, "test"))
        }
    }

    private fun planner(input: PlanInput) = Planner(CoroutineScope(Dispatchers.Unconfined)) { _, _ -> RouteCoordinator(capabilities, server) }.also {
        it.prepare(http, "http://server", riding = false)
        it.input = input
    }

    @Test
    fun routeStartsWhereTheRiderIs() {
        val planner = planner(PlanInput(goal = field))
        planner.plan { Located.At(here) }
        val request = asked.single()
        assertEquals(listOf(52.5, 13.3, 12.0), listOf(request.start.lat, request.start.lng, request.start.accuracyM))
        assertEquals(LocationSource.GPS, request.start.source)
        assertEquals(Coordinate(52.47, 13.40), request.destination)
        assertEquals(here, planner.position)
        assertEquals(planner.input, planner.plannedInput)
    }

    @Test
    fun startMovedToAWayIsNotCalledMeasured() {
        planner(PlanInput(goal = field)).plan { Located.At(here.copy(place = here.place.copy(lat = 52.501, wayDistanceM = 111))) }
        val start = asked.single().start
        assertEquals(Triple(52.501, LocationSource.MANUAL, null), Triple(start.lat, start.source, start.accuracyM))
    }

    @Test
    fun swappedRouteEndsWhereTheRiderIs() {
        val planner = planner(PlanInput(goal = field))
        planner.swap()
        assertEquals(PlanInput(start = field, goal = MyLocation), planner.input)
        assertEquals(RouteEnd.GOAL, planner.input.mine)
        planner.plan { Located.At(here) }
        assertEquals(Coordinate(52.5, 13.3), asked.single().destination)
        assertEquals(52.47 to LocationSource.MANUAL, asked.single().start.let { it.lat to it.source })
        // Zurückgetauscht ist es wieder eine andere Route.
        planner.swap()
        assertTrue(planner.input != planner.plannedInput)
    }

    @Test
    fun fixedPlacesNeedNoLocation() {
        val planner = planner(PlanInput(alex, field))
        var measured = 0
        planner.plan { measured++; Located.At(here) }
        assertEquals(0 to 1, measured to asked.size)
        assertNull(planner.position)
    }

    @Test
    fun withoutGoalNothingIsMeasured() {
        var measured = 0
        listOf(PlanInput(), PlanInput(null, field)).forEach { planner(it).plan { measured++; Located.At(here) } }
        assertEquals(0 to 0, measured to asked.size)
    }

    @Test
    fun failedLocationKeepsTheEarlierResult() {
        val planner = planner(PlanInput(goal = field))
        planner.plan { Located.At(here) }
        val before = planner.coordinator!!.state.value
        repeat(2) { planner.plan { Located.Failed(LocationProblem.NO_SIGNAL) } }
        assertEquals(LocationProblem.NO_SIGNAL, planner.problem)
        assertEquals(2, planner.problems)
        assertFalse(planner.locating)
        assertEquals(listOf(before, here, planner.input), listOf(planner.coordinator!!.state.value, planner.position, planner.plannedInput))
        assertEquals(1, asked.size)
        planner.choose(RouteEnd.START, alex)
        assertNull(planner.problem)
    }

    @Test
    fun secondTapWhileLocatingAsksOnce() {
        val planner = planner(PlanInput(goal = field))
        val answer = CompletableDeferred<Located>()
        planner.plan { answer.await() }
        assertTrue(planner.locating)
        var again = 0
        planner.plan { again++; Located.At(here) }
        assertEquals(0, again)
        answer.complete(Located.At(here))
        assertFalse(planner.locating)
        assertEquals(1, asked.size)
    }

    @Test
    fun rideStartedWhileLocatingKeepsItsRoute() {
        val planner = planner(PlanInput(goal = field))
        val answer = CompletableDeferred<Located>()
        planner.plan { answer.await() }
        // Steht für jede andere Planung oder Fahrt, die inzwischen läuft.
        val other = CompletableDeferred<Unit>()
        serverWaits = other
        CoroutineScope(Dispatchers.Unconfined).launch { planner.coordinator!!.plan(request()) }
        answer.complete(Located.At(here))
        assertEquals(1, asked.size)
        assertNull(planner.position)
        other.complete(Unit)
    }

    private fun request() = GeoRequests.destination(
        RouteLocation(52.5, 13.3, LocationSource.MANUAL, observedAt = 1, accuracyM = null, confirmed = true), Coordinate(52.47, 13.40), nowMs = 1, id = "andere",
    )

    @Test
    fun restartDropsALateLocation() {
        val planner = planner(PlanInput(goal = field))
        val late = CompletableDeferred<Located>()
        // Auch wenn sich die Messung nicht mehr abbrechen lässt.
        planner.plan { withContext(NonCancellable) { late.await() } }
        planner.restart(http)
        assertFalse(planner.locating)
        val next = CompletableDeferred<Located>()
        planner.plan { next.await() }
        late.complete(Located.At(here))
        assertTrue(planner.locating)
        assertTrue(asked.isEmpty())
        next.complete(Located.Failed(LocationProblem.OFF))
        assertEquals(LocationProblem.OFF, planner.problem)
    }

    private fun fix(accuracyM: Double?, lat: Double = 52.5) = LocationFix(
        GeoPoint(lat, 13.3), if (accuracyM == null) MetricValue.unknown("m", "gps") else MetricValue.known(accuracyM, "m", "gps"), 1_000, "test",
    )

    /** Wie das GPS: liefert und bleibt dann offen. */
    private fun gps(vararg fixes: LocationFix): Flow<LocationFix> = flow { fixes.forEach { emit(it) }; awaitCancellation() }

    private fun best(fixes: Flow<LocationFix>, waitMs: Long = 50) = runBlocking { bestFix(fixes, waitMs) }

    @Test
    fun firstAccurateFixWins() {
        val found = best(gps(fix(null), fix(400.0), fix(20.0, lat = 52.6), fix(5.0, lat = 52.7)), waitMs = 60_000)
        assertEquals(52.6 to 20.0, assertIs<Located.At>(found).position.let { it.place.lat to it.accuracyM })
    }

    @Test
    fun withoutAnAccurateFixTheBestUsableOneCounts() {
        val found = best(gps(fix(90.0), fix(60.0, lat = 52.6), fix(80.0)))
        assertEquals(52.6, assertIs<Located.At>(found).position.place.lat)
    }

    @Test
    fun roughOrMissingLocationIsNeverInvented() {
        assertEquals(Located.Failed(LocationProblem.INACCURATE), best(gps(fix(2_000.0))))
        listOf(gps(), gps(fix(null)), emptyFlow()).forEach { assertEquals(Located.Failed(LocationProblem.NO_SIGNAL), best(it)) }
    }

    @Test
    fun onlyAClearAnswerMovesTheLocation() {
        fun answer(status: Int, body: String) = wayAnswer(HttpResponse(status, body), here.place)
        assertEquals(
            here.place.copy(lat = 52.501, lon = 13.31, wayDistanceM = 111),
            answer(200, """{"ok":true,"way":{"lat":52.501,"lon":13.31,"wayDistanceM":111}}"""),
        )
        listOf("", "[]", "{}", """{"ok":true}""", """{"ok":true,"way":{"lat":52.5,"lon":13.3}}""", """{"ok":true,"way":{"lat":91,"lon":13.3,"wayDistanceM":5}}""").forEach {
            assertEquals(here.place, answer(200, it), it)
        }
        assertEquals(here.place, answer(404, ""))
        assertEquals(here.place, answer(503, """{"ok":false,"errorCode":"ways_unavailable"}"""))
    }

    @Test
    fun rowsSayWhatIsKnown() {
        assertEquals("Wird beim Berechnen bestimmt", positionNote(null))
        val clock = Format.time(here.atMs)
        assertEquals("Stand $clock Uhr, auf 12 m genau", positionNote(here, nowMs = here.atMs))
        assertEquals("Gestern, $clock Uhr, auf 12 m genau", positionNote(here, nowMs = here.atMs + 24 * 60 * 60 * 1_000))
        assertEquals("Schalte ihn am Handy ein oder suche das Ziel.", problemText(LocationProblem.OFF, RouteEnd.GOAL).second)
    }
}
