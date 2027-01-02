package de.wegweiser.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import de.wegweiser.app.planning.ActiveNavigationScreen
import de.wegweiser.app.planning.CurrentRoute
import de.wegweiser.app.planning.PlanInput
import de.wegweiser.app.planning.PlannerModel
import de.wegweiser.app.planning.RouteEnd
import de.wegweiser.app.planning.SearchScreen
import de.wegweiser.app.planning.placeSearch
import de.wegweiser.app.planning.PlannerScreen
import de.wegweiser.app.planning.RouteMap
import de.wegweiser.app.ui.LineRow
import de.wegweiser.app.ui.LineScreen
import de.wegweiser.app.ui.Node
import de.wegweiser.app.ui.Note
import de.wegweiser.app.ui.Palette
import de.wegweiser.app.ui.ScreenHeader
import de.wegweiser.app.ui.Segment
import de.wegweiser.app.ui.Shell
import de.wegweiser.app.ui.Space
import de.wegweiser.app.ui.Strong
import de.wegweiser.app.ui.Tab
import de.wegweiser.app.ui.Type
import de.wegweiser.app.ui.WegweiserTheme
import der.wegweiser.georouter.platform.HttpClient
import der.wegweiser.router.Route
import der.wegweiser.router.Router
import der.wegweiser.router.RouterBackHandler
import der.wegweiser.router.RouterHost

class MainActivity : ComponentActivity() {
    private val appRouter = Router()
    private var pendingPermissionAction: ((Boolean) -> Unit)? = null
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val action = pendingPermissionAction
        pendingPermissionAction = null
        action?.invoke(PermissionPolicy.granted(result))
    }

    /** Fordert Laufzeit-Berechtigungen erst bei konkreter Nutzeraktion an. */
    fun requestPermissions(permissions: Array<String>, onResult: (Boolean) -> Unit) {
        // Doppeltipp: Android beantwortet eine zweite Anfrage sofort als abgelehnt, und die echte Antwort ginge verloren.
        if (pendingPermissionAction != null) return
        pendingPermissionAction = onResult
        permissionLauncher.launch(permissions)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppConfig.load(this)
        rideLog.open(this)
        savedInstanceState?.getString("routerState")?.let {
            appRouter.onRestoreInstanceState(mapOf("routerState" to it))
        }
        // Eingaben überleben auch das Beenden im Hintergrund; ein laufender Prozess weiß es schon besser.
        if (PlannerModel.input == PlanInput()) {
            savedInstanceState?.getStringArrayList("planInput")?.let(PlanInput::restore)?.let { PlannerModel.input = it }
        }
        // Nur nach einem Prozessende: Beim Drehen lebt die Suche samt Treffern weiter.
        if (placeSearch.query.isEmpty()) {
            savedInstanceState?.getStringArrayList("placeSearch")?.let { (end, query) ->
                RouteEnd.entries.find { it.name == end }?.let { placeSearch.open(it, query) }
            }
        }
        // Die App ist immer dunkel: helle Systemsymbole auch bei hellem Systemdesign.
        enableEdgeToEdge(SystemBarStyle.dark(Color.Transparent.toArgb()), SystemBarStyle.dark(Color.Transparent.toArgb()))
        setContent {
            WegweiserTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = Palette.Ink) {
                    // WP-B1: App-Navigation über den selbst gebauten Router (Back/Deep-Links aktiv).
                    val router = remember { appRouter }
                    RouterBackHandler(router)
                    val state by router.state.collectAsState()
                    // Hier oben, damit die Liste nach dem Ansehen einer Fahrt an ihrer Stelle bleibt.
                    val archiveScroll = rememberScrollState()
                    LaunchedEffect(state.current) {
                        if (state.current !is Route.RouteArchive && state.current !is Route.RideSummary) archiveScroll.scrollTo(0)
                    }
                    Shell(state.current.tab(), RideState.isNavigating, router::openTab) {
                        // Zur Fahrt hart umschalten: Die Ansage muss im ersten Bild lesbar sein.
                        RouterHost(router, instant = { it is Route.ActiveNavigation && RideState.isNavigating }) { route ->
                            ScreenContent(
                                route = route,
                                router = router,
                                archiveScroll = archiveScroll,
                                requestPermissions = ::requestPermissions,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        (appRouter.onSaveInstanceState()["routerState"] as? String)?.let {
            outState.putString("routerState", it)
        }
        outState.putStringArrayList("planInput", ArrayList(PlannerModel.input.saved()))
        outState.putStringArrayList("placeSearch", arrayListOf(placeSearch.end.name, placeSearch.query))
    }
}

/** Bereichswechsel: Start bleibt immer darunter, Zurück führt also dorthin. */
private fun Router.openTab(tab: Tab) = when (tab) {
    Tab.START -> replaceStack(Route.StartScreen)
    Tab.PLAN -> replaceStack(Route.StartScreen, Route.SimpleRoutePlanner())
    Tab.RIDE -> openRide(RideState.session?.session?.sessionId ?: NO_SESSION)
    Tab.ARCHIVE -> replaceStack(Route.StartScreen, Route.RouteArchive)
}

/** Bereich in der Leiste; null für Seiten ohne Leiste, also auch während der Fahrt. */
private fun Route.tab(): Tab? = when (this) {
    is Route.StartScreen -> Tab.START
    is Route.SimpleRoutePlanner -> Tab.PLAN
    is Route.ActiveNavigation -> Tab.RIDE.takeUnless { RideState.isNavigating }
    is Route.RouteArchive -> Tab.ARCHIVE
    else -> null
}

// Die alte Seite bleibt beim Überblenden kurz antippbar: Ein Doppeltipp darf weder zwei Suchen öffnen noch zwei Seiten schließen.
private fun Router.openSearch() {
    if (state.value.current is Route.SimpleRoutePlanner) push(Route.SearchModal)
}

/** Ein Doppeltipp öffnet die Fahrt nur einmal. */
private fun Router.openSavedRide(id: String) {
    if (state.value.current !is Route.RideSummary) push(Route.RideSummary(id))
}

/** false, wenn die Suche schon geschlossen ist. */
private fun Router.closeSearch(): Boolean {
    if (state.value.current != Route.SearchModal) return false
    if (!pop()) openTab(Tab.PLAN)
    return true
}

/** Der Router verlangt eine nicht leere ID; der Screen richtet sich nach RideState. */
private const val NO_SESSION = "none"

private fun Router.openRide(sessionId: String) = replaceStack(Route.StartScreen, Route.ActiveNavigation(sessionId))

@Composable
private fun ScreenContent(route: Route, router: Router, archiveScroll: ScrollState, requestPermissions: (Array<String>, (Boolean) -> Unit) -> Unit) {
    val http = remember { HttpClient(timeoutMs = 20_000L) }
    when (route) {
        is Route.StartScreen -> StartScreen(router::openTab, router::openRide, { router.push(Route.Settings) }, router::openSavedRide, requestPermissions)
        is Route.Settings -> SettingsScreen { router.pop() }
        is Route.RouteArchive -> ArchiveScreen(router::openTab, router::openSavedRide, archiveScroll)
        is Route.RideSummary -> RideScreen(route.sessionId) { router.pop() }
        is Route.SimpleRoutePlanner -> PlannerScreen(http, AppConfig.baseUrl, router::openSearch, router::openRide, requestPermissions)
        is Route.SearchModal -> SearchScreen(http, AppConfig.baseUrl, router::closeSearch)
        is Route.MapView -> {
            val r = CurrentRoute.route
            if (r != null) RouteMap(r) else PlaceholderScreen("Karte", "Keine Route geplant", router)
        }
        is Route.ActiveNavigation -> ActiveNavigationScreen(router::openTab)
        else -> PlaceholderScreen(route::class.simpleName ?: "Bereich", "Noch nicht verfügbar", router)
    }
}

@Composable
private fun PlaceholderScreen(title: String, detail: String, router: Router) = LineScreen(tabs = false) {
    ScreenHeader(title, line = Segment.THIN, onBack = { if (!router.pop()) router.openTab(Tab.START) })
    LineRow(Segment.THIN, below = Segment.FAINT, node = Node.RING, nodeY = 36.dp) {
        Strong(detail, Modifier.padding(top = Space.XL), size = Type.Title)
        Note("Dieser Teil der App ist noch im Bau.")
    }
    LineRow(Segment.FAINT, Modifier.weight(1f))
}
