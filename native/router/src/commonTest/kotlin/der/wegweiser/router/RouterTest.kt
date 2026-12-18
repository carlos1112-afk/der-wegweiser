package der.wegweiser.router

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RouterTest {

    @Test
    fun initialStateIsStartScreenWithoutBackStack() {
        val router = Router()
        val state = router.state.value
        assertEquals(Route.StartScreen, state.current)
        assertTrue(state.backStack.isEmpty())
        assertNull(state.pendingTransition)
        assertEquals(TransitionDirection.FORWARD, state.transitionDirection)
        assertFalse(router.canGoBack)
        assertEquals(Route.StartScreen, RouterState.initial().current)
    }

    @Test
    fun pushMovesCurrentToBackStackWithForwardTransition() {
        val router = Router()
        router.push(Route.Settings)
        val state = router.state.value
        assertEquals(Route.Settings, state.current)
        assertEquals(listOf<Route>(Route.StartScreen), state.backStack)
        assertEquals(TransitionType.PUSH, state.pendingTransition)
        assertEquals(TransitionDirection.FORWARD, state.transitionDirection)
        assertTrue(router.canGoBack)
    }

    @Test
    fun popRestoresPreviousRouteWithBackwardTransition() {
        val router = Router()
        router.push(Route.Settings)
        router.push(Route.RouteArchive)
        assertTrue(router.pop())
        val state = router.state.value
        assertEquals(Route.Settings, state.current)
        assertEquals(listOf<Route>(Route.StartScreen), state.backStack)
        assertEquals(TransitionType.POP, state.pendingTransition)
        assertEquals(TransitionDirection.BACKWARD, state.transitionDirection)
    }

    @Test
    fun popOnEmptyStackReturnsFalseAndDoesNotChangeState() {
        val router = Router()
        assertFalse(router.pop())
        assertEquals(Route.StartScreen, router.state.value.current)
        assertTrue(router.state.value.backStack.isEmpty())
    }

    @Test
    fun popToFindsNearestMatchingType() {
        val router = Router()
        router.push(Route.Settings)
        router.push(Route.RouteArchive)
        router.push(Route.MapView(RouteReference("r1")))
        assertTrue(router.popTo("RouteArchive"))
        assertEquals(Route.RouteArchive, router.state.value.current)
        assertEquals(listOf<Route>(Route.StartScreen, Route.Settings), router.state.value.backStack)
        assertEquals(TransitionType.POP, router.state.value.pendingTransition)
    }

    @Test
    fun popToCurrentTypeIsNoOpAndMissingTypeReturnsFalse() {
        val router = Router()
        router.push(Route.Settings)
        val before = router.state.value
        assertTrue(router.popTo("Settings"))
        assertEquals(before, router.state.value)
        assertFalse(router.popTo("DoesNotExist"))
        assertEquals(before, router.state.value)
    }

    @Test
    fun replaceKeepsBackStack() {
        val router = Router()
        router.push(Route.Settings)
        router.replace(Route.RouteArchive)
        val state = router.state.value
        assertEquals(Route.RouteArchive, state.current)
        assertEquals(listOf<Route>(Route.StartScreen), state.backStack)
        assertEquals(TransitionType.REPLACE, state.pendingTransition)
        assertEquals(TransitionDirection.FORWARD, state.transitionDirection)
    }

    @Test
    fun replaceStackBuildsNewStackFromVarargRoutes() {
        val router = Router()
        router.push(Route.Settings)
        router.replaceStack(Route.StartScreen, Route.Settings, Route.RouteArchive)
        val state = router.state.value
        assertEquals(Route.RouteArchive, state.current)
        assertEquals(listOf<Route>(Route.StartScreen, Route.Settings), state.backStack)
        assertEquals(TransitionType.REPLACE_STACK, state.pendingTransition)
    }

    @Test
    fun replaceStackSingleRouteClearsBackStack() {
        val router = Router()
        router.push(Route.Settings)
        router.replaceStack(Route.StartScreen)
        assertEquals(Route.StartScreen, router.state.value.current)
        assertTrue(router.state.value.backStack.isEmpty())
        assertFalse(router.canGoBack)
    }

    @Test
    fun replaceStackWithNoRoutesIsNoOp() {
        val router = Router()
        router.push(Route.Settings)
        val before = router.state.value
        router.replaceStack()
        assertEquals(before, router.state.value)
    }

    @Test
    fun backPressPopsRegularScreens() {
        val router = Router()
        router.push(Route.Settings)
        assertTrue(router.onBackPressed())
        assertEquals(Route.StartScreen, router.state.value.current)
    }

    @Test
    fun backPressAtRootReturnsFalse() {
        val router = Router()
        assertFalse(router.onBackPressed())
        assertEquals(Route.StartScreen, router.state.value.current)
    }

    @Test
    fun backPressIsBlockedDuringActiveNavigation() {
        val router = Router()
        router.push(Route.ActiveNavigation("session-1"))
        assertFalse(router.onBackPressed())
        assertEquals(Route.ActiveNavigation("session-1"), router.state.value.current)
        assertEquals(listOf<Route>(Route.StartScreen), router.state.value.backStack)
    }

    @Test
    fun backPressIsBlockedForRequiredConsentModal() {
        val router = Router()
        router.push(Route.ConsentModal("3", true))
        assertFalse(router.onBackPressed())
        assertEquals(Route.ConsentModal("3", true), router.state.value.current)
    }

    @Test
    fun backPressClosesOptionalConsentModal() {
        val router = Router()
        router.push(Route.ConsentModal("3", false))
        assertTrue(router.onBackPressed())
        assertEquals(Route.StartScreen, router.state.value.current)
    }

    @Test
    fun backPressClosesModalDialogs() {
        val modalRoutes = listOf<Route>(
            Route.SearchModal,
            Route.ScannerModal,
            Route.EmergencyRangeModal,
            Route.GpxImportModal,
            Route.AuthModal,
            Route.VoiceSettingsModal
        )
        for (modal in modalRoutes) {
            val router = Router()
            router.push(modal)
            assertTrue(router.onBackPressed(), "modal $modal should close")
            assertEquals(Route.StartScreen, router.state.value.current, "modal $modal")
        }
    }

    @Test
    fun deepLinkRoutePushesStackWithMapView() {
        val router = Router()
        assertTrue(router.handleDeepLink("wegweiser://route/abc", DeepLinkSource.UNIVERSAL_LINK))
        val state = router.state.value
        assertEquals(Route.MapView(RouteReference("abc")), state.current)
        assertEquals(listOf<Route>(Route.StartScreen), state.backStack)
        assertEquals(TransitionType.REPLACE_STACK, state.pendingTransition)
    }

    @Test
    fun deepLinkSupportsLegacySchemeNavigateAndQuery() {
        val router = Router()
        assertTrue(router.handleDeepLink("derwegweiser://navigate/session-7?utm=1#frag", DeepLinkSource.SHARE_SHEET))
        assertEquals(Route.ActiveNavigation("session-7"), router.state.value.current)
        assertEquals(listOf<Route>(Route.StartScreen), router.state.value.backStack)

        val second = Router()
        assertTrue(second.handleDeepLink("wegweiser://route/abc/?x=1", DeepLinkSource.SHARE_SHEET))
        assertEquals(Route.MapView(RouteReference("abc")), second.state.value.current)
    }

    @Test
    fun deepLinkUniversalLinksMapToInternalRoutes() {
        val routeRouter = Router()
        assertTrue(
            routeRouter.handleDeepLink(
                "https://der-wegweiser.app/route/request-9",
                DeepLinkSource.UNIVERSAL_LINK
            )
        )
        assertEquals(Route.MapView(RouteReference("request-9")), routeRouter.state.value.current)

        val inviteRouter = Router()
        assertTrue(inviteRouter.handleDeepLink("https://der-wegweiser.app/invite/CODE", DeepLinkSource.UNIVERSAL_LINK))
        assertEquals(Route.StartScreen, inviteRouter.state.value.current)
        assertTrue(inviteRouter.state.value.backStack.isEmpty())

        val navigateRouter = Router()
        assertTrue(navigateRouter.handleDeepLink("https://der-wegweiser.app/navigate/s-2", DeepLinkSource.UNIVERSAL_LINK))
        assertEquals(Route.ActiveNavigation("s-2"), navigateRouter.state.value.current)
    }

    @Test
    fun deepLinkToExternalUrlCreatesExternalRoute() {
        val router = Router()
        assertTrue(router.handleDeepLink("https://example.com/path", DeepLinkSource.SHARE_SHEET))
        assertEquals(Route.ExternalRoute("https://example.com/path"), router.state.value.current)
        assertTrue(router.state.value.backStack.isEmpty())
    }

    @Test
    fun invalidDeepLinksReturnFalseWithoutStateChange() {
        val router = Router()
        router.push(Route.Settings)
        val before = router.state.value
        val invalid = listOf(
            "",
            "not-a-url",
            "wegweiser://",
            "wegweiser://unknown/x",
            "wegweiser://route/",
            "wegweiser://route/" + "x".repeat(129),
            "https://der-wegweiser.app/unknown/x",
            "ftp://example.com/x"
        )
        for (uri in invalid) {
            assertFalse(router.handleDeepLink(uri, DeepLinkSource.UNIVERSAL_LINK), "uri should be rejected: $uri")
            assertEquals(before, router.state.value)
        }
    }

    @Test
    fun deepLinkParserReturnsExpectedStacks() {
        assertEquals(
            listOf(Route.StartScreen, Route.SimpleRoutePlanner()),
            DeepLinkParser.parse("wegweiser://planner")
        )
        assertEquals(listOf(Route.StartScreen, Route.RouteArchive), DeepLinkParser.parse("wegweiser://archive"))
        assertEquals(listOf(Route.StartScreen, Route.Settings), DeepLinkParser.parse("wegweiser://settings"))
        assertEquals(listOf(Route.StartScreen, Route.OfflinePackageManager), DeepLinkParser.parse("wegweiser://offline"))
        assertEquals(listOf(Route.StartScreen, Route.TodayTour()), DeepLinkParser.parse("wegweiser://today"))
        assertEquals(listOf(Route.StartScreen, Route.ActiveNavigation("s1")), DeepLinkParser.parse("wegweiser://navigate/s1"))
        assertEquals(
            listOf(Route.StartScreen, Route.MapView(RouteReference("r1"))),
            DeepLinkParser.parse("https://der-wegweiser.app/route/r1")
        )
        assertNull(DeepLinkParser.parse("   "))
    }

    @Test
    fun saveAndRestoreInstanceStateRoundTrips() {
        val router = Router()
        router.push(Route.Settings)
        router.push(Route.MapView(RouteReference("route-1"), startNavigation = true))
        val saved = router.onSaveInstanceState()
        assertEquals(2, saved["backStackSize"])
        assertTrue(saved["routerState"] is String)

        val restored = Router()
        restored.onRestoreInstanceState(saved)
        assertEquals(router.state.value, restored.state.value)
        assertEquals(Route.MapView(RouteReference("route-1"), startNavigation = true), restored.state.value.current)
        assertEquals(listOf<Route>(Route.StartScreen, Route.Settings), restored.state.value.backStack)
    }

    @Test
    fun restoreRejectsCorruptOrMissingState() {
        val router = Router()
        router.push(Route.Settings)
        val before = router.state.value
        router.onRestoreInstanceState(emptyMap())
        assertEquals(before, router.state.value)
        router.onRestoreInstanceState(mapOf("routerState" to "{broken"))
        assertEquals(before, router.state.value)
        router.onRestoreInstanceState(mapOf("routerState" to 42))
        assertEquals(before, router.state.value)
    }

    @Test
    fun routeValueTypesValidateInput() {
        assertFailsWith<IllegalArgumentException> { RouteReference("") }
        assertFailsWith<IllegalArgumentException> { RouteReference("x".repeat(129)) }
        assertFailsWith<IllegalArgumentException> { Route.ConsentModal("", true) }
        assertFailsWith<IllegalArgumentException> { Route.LegalDocument("unknown") }
        assertEquals("privacy", Route.LegalDocument("privacy").documentId)
        assertFailsWith<IllegalArgumentException> { Route.TodayTour(0) }
        assertEquals(5000, Route.TodayTour(5000).suggestedDistanceM)
        assertFailsWith<IllegalArgumentException> { Route.ActiveNavigation("") }
        assertFailsWith<IllegalArgumentException> { Route.OfflinePackageDetail("") }
        assertFailsWith<IllegalArgumentException> { Route.ExternalRoute("") }
        assertFailsWith<IllegalArgumentException> { Route.RoutePreview("") }
        assertFailsWith<IllegalArgumentException> { Coordinate(Double.NaN, 13.0) }
        assertFailsWith<IllegalArgumentException> { Coordinate(91.0, 13.0) }
    }

    @Test
    fun concurrentPushesAndPopsDoNotLoseStateUpdates() = runBlocking {
        val router = Router()
        val pushes = 200
        List(pushes) { async(Dispatchers.Default) { router.push(Route.Settings) } }.awaitAll()
        assertEquals(pushes, router.state.value.backStack.size, "all pushes must be recorded")
        assertEquals(pushes + 1, (router.state.value.backStack + router.state.value.current).size)

        val pops = List(pushes) { async(Dispatchers.Default) { router.pop() } }.awaitAll()
        assertTrue(pops.all { it }, "all pops on a filled stack must succeed")
        assertEquals(Route.StartScreen, router.state.value.current)
        assertTrue(router.state.value.backStack.isEmpty())
        assertFalse(router.pop(), "pop on empty stack must return false")
        assertEquals(Route.StartScreen, router.state.value.current)
    }

    @Test
    fun routerStateTransitionsAreTrackedForReplaceAndReplaceStack() {
        val router = Router()
        router.replace(Route.RouteArchive)
        assertEquals(TransitionType.REPLACE, router.state.value.pendingTransition)
        router.replaceStack(Route.StartScreen, Route.Settings)
        assertEquals(TransitionType.REPLACE_STACK, router.state.value.pendingTransition)
        assertEquals(Route.Settings, router.state.value.current)
        assertNotNull(router.state.value.pendingTransition)
    }
}
