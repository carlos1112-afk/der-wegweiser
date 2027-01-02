package de.wegweiser.app

import de.wegweiser.app.planning.MyLocation
import de.wegweiser.app.planning.Place
import de.wegweiser.app.planning.PlaceSearch
import de.wegweiser.app.planning.PlanInput
import de.wegweiser.app.planning.RouteEnd
import de.wegweiser.app.planning.SearchProblem
import de.wegweiser.app.planning.SearchState
import de.wegweiser.app.planning.coordinatePlace
import de.wegweiser.app.planning.searchAnswer
import de.wegweiser.app.planning.wayNote
import der.wegweiser.georouter.platform.HttpResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.fail

class PlaceSearchTest {
    private val alex = Place("Alexanderplatz", "10178 Berlin, Mitte", 52.5219, 13.4133)
    private val lake = Place("Großer Müggelsee", "Berlin", 52.43, 13.66, wayDistanceM = 977)
    private val search = PlaceSearch(CoroutineScope(Dispatchers.Unconfined))

    private fun failed(problem: SearchProblem) = SearchState.Failed(problem)

    @Test
    fun hitsComeFromTheServerAnswer() {
        val body = """{"ok":true,"places":[{"name":"Alexanderplatz","detail":"10178 Berlin, Mitte","lat":52.5219,"lon":13.4133},
            {"name":"Großer Müggelsee","detail":"Berlin","lat":52.43,"lon":13.66,"wayDistanceM":977},{"name":"Kaputt","lat":91,"lon":0}]}"""
        assertEquals(SearchState.Found(listOf(alex, lake)), searchAnswer(HttpResponse(200, body)))
        assertEquals(SearchState.Found(emptyList()), searchAnswer(HttpResponse(200, """{"ok":true,"places":[]}""")))
    }

    @Test
    fun onlyTheServerCanSayThatNothingWasFound() {
        listOf("", "<html>", "[]", "{}", """{"ok":true}""", """{"ok":false,"places":[]}""", """{"ok":true,"places":[{}]}""").forEach {
            assertEquals(failed(SearchProblem.NO_ANSWER), searchAnswer(HttpResponse(200, it)), it)
        }
    }

    @Test
    fun errorsKeepTheirReason() {
        fun answer(status: Int, code: String) = searchAnswer(HttpResponse(status, """{"ok":false,"places":[],"errorCode":"$code"}"""))
        assertEquals(failed(SearchProblem.NOT_OFFERED), answer(503, "search_not_configured"))
        assertEquals(failed(SearchProblem.NO_ANSWER), answer(503, "search_unavailable"))
        assertEquals(failed(SearchProblem.BUSY), answer(429, "rate_limited"))
        assertEquals(failed(SearchProblem.TOO_SHORT), answer(400, "invalid_query"))
        assertEquals(failed(SearchProblem.NOT_OFFERED), searchAnswer(HttpResponse(404, "")))
    }

    @Test
    fun lateAnswerNeverReplacesTheNewerSearch() {
        val answers = List(2) { CompletableDeferred<SearchState>() }
        // Auch wenn sich die alte Anfrage nicht mehr abbrechen lässt.
        search.type("Berlin")
        search.submit { withContext(NonCancellable) { answers[0].await() } }
        search.type("Potsdam")
        assertEquals(SearchState.Idle, search.state)
        search.submit { answers[1].await() }
        answers[0].complete(SearchState.Found(listOf(lake)))
        assertEquals(SearchState.Running, search.state)
        answers[1].complete(SearchState.Found(listOf(alex)))
        assertEquals(SearchState.Found(listOf(alex)), search.state)
    }

    @Test
    fun typingOnRemovesHitsOfTheOldText() {
        search.type("Alex")
        search.submit { SearchState.Found(listOf(alex)) }
        search.type("Alexa")
        assertEquals(SearchState.Idle, search.state)
    }

    @Test
    fun coordinatesAreTakenWithoutAskingTheServer() {
        search.type(" 52.5200, 13.4050 ")
        assertEquals(Place("52.5200, 13.4050", "Koordinaten", 52.52, 13.405), search.submit { fail("gefragt") })
        search.type("91.0, 13.4")
        assertNull(search.submit { fail("gefragt") })
        assertEquals(failed(SearchProblem.BAD_COORDINATES), search.state)
        listOf("Berlin", "52.5", "10.0, 180.5").forEach { assertNull(coordinatePlace(it), it) }
    }

    @Test
    fun textIsCheckedAndCutBeforeAsking() {
        listOf("", " a ", "..").forEach {
            search.type(it)
            assertNull(search.submit { fail("gefragt") })
            assertEquals(failed(SearchProblem.TOO_SHORT), search.state)
        }
        search.type("a".repeat(500))
        var asked = ""
        search.submit { asked = it; SearchState.Found(emptyList()) }
        assertEquals(120, asked.length)
    }

    @Test
    fun everyFailureCountsEvenTheSameTwice() {
        search.type("91.0, 13.4")
        repeat(2) { search.submit { fail("gefragt") } }
        search.type("Berlin")
        search.submit { failed(SearchProblem.OFFLINE) }
        search.submit { SearchState.Found(emptyList()) }
        assertEquals(3, search.failures)
    }

    @Test
    fun openingForTheOtherEndStartsEmpty() {
        search.type("Alex")
        search.submit { SearchState.Found(listOf(alex)) }
        search.open(RouteEnd.START)
        assertEquals(Triple(RouteEnd.START, "", SearchState.Idle), Triple(search.end, search.query, search.state))
    }

    @Test
    fun chosenPlacesSurviveRestore() {
        listOf(PlanInput(), PlanInput(goal = lake), PlanInput(alex, lake), PlanInput(alex, MyLocation), PlanInput(null, null), PlanInput(alex.copy(name = MyLocation.LABEL), lake)).forEach { assertEquals(it, PlanInput.restore(it.saved())) }
        assertNull(PlanInput.restore(listOf("52.52", "13.40", "52.53", "13.41")))
    }

    @Test
    fun goalIsAskedForFirst() {
        assertEquals(RouteEnd.GOAL, PlanInput().missing)
        // Der Start ist schon vorgegeben.
        assertNull(PlanInput().with(RouteEnd.GOAL, lake).missing)
        assertEquals(RouteEnd.START, PlanInput(null, lake).missing)
    }

    @Test
    fun distantWayIsNamed() {
        assertEquals("Route endet am nächsten Weg, 980\u00A0m entfernt", wayNote(lake, RouteEnd.GOAL))
        assertEquals("Route beginnt am nächsten Weg, 980\u00A0m entfernt", wayNote(lake, RouteEnd.START))
        assertNull(wayNote(alex, RouteEnd.GOAL))
    }
}
