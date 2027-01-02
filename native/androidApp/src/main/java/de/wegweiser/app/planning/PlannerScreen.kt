package de.wegweiser.app.planning

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import de.wegweiser.app.PermissionPolicy
import de.wegweiser.app.RideState
import de.wegweiser.app.ui.Arm
import de.wegweiser.app.ui.BigValue
import de.wegweiser.app.ui.Body
import de.wegweiser.app.ui.CONTENT_END
import de.wegweiser.app.ui.CONTENT_START
import de.wegweiser.app.ui.Digits
import de.wegweiser.app.ui.FIRST_NODE_Y
import de.wegweiser.app.ui.Format
import de.wegweiser.app.ui.Gap
import de.wegweiser.app.ui.IconAction
import de.wegweiser.app.ui.LineRow
import de.wegweiser.app.ui.LineScreen
import de.wegweiser.app.ui.Motion
import de.wegweiser.app.ui.Node
import de.wegweiser.app.ui.Note
import de.wegweiser.app.ui.OutlineAction
import de.wegweiser.app.ui.Palette
import de.wegweiser.app.ui.Radius
import de.wegweiser.app.ui.ScreenHeader
import de.wegweiser.app.ui.Segment
import de.wegweiser.app.ui.Space
import de.wegweiser.app.ui.StretchMiddle
import de.wegweiser.app.ui.Strong
import de.wegweiser.app.ui.Touch
import de.wegweiser.app.ui.Type
import de.wegweiser.app.ui.WegweiserIcons
import de.wegweiser.app.ui.announced
import de.wegweiser.app.ui.laneX
import de.wegweiser.app.ui.line
import de.wegweiser.app.ui.movingDashes
import de.wegweiser.app.ui.pageEnd
import de.wegweiser.app.ui.press
import de.wegweiser.app.ui.segment
import de.wegweiser.app.ui.ticks
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.platform.HttpClient
import der.wegweiser.georouter.planning.RouteCoordinator

/** Planen: Ziel oben, Start unten, dazwischen die Strecke als Linie mit ihren Abbiegungen. */
@Composable
fun PlannerScreen(
    http: HttpClient,
    baseUrl: String,
    onSearch: () -> Unit,
    onRide: (String) -> Unit,
    requestPermissions: (Array<String>, (Boolean) -> Unit) -> Unit,
) {
    LaunchedEffect(baseUrl, RideState.isNavigating) { PlannerModel.prepare(http, baseUrl, RideState.isNavigating) }
    val coordinator = PlannerModel.coordinator ?: return LineScreen { ScreenHeader("Planen") }
    val state by coordinator.state.collectAsState()
    val context = LocalContext.current
    val view = LocalView.current
    val input = PlannerModel.input
    val current = state
    // Anderer Start oder anderes Ziel: Das alte Ergebnis gehört nicht mehr dazu und darf nicht gestartet werden.
    val fresh = PlannerModel.plannedInput == input
    val locating = PlannerModel.locating
    val route = PlannerModel.readyRoute(current).takeUnless { locating }

    val app = context.applicationContext
    val calculate: () -> Unit = {
        val plan = { PlannerModel.plan { locateMe(app, http, baseUrl) } }
        if (input.mine == null) plan() else requestPermissions(PermissionPolicy.location()) { granted ->
            if (granted) plan() else PlannerModel.report(LocationProblem.NOT_ALLOWED)
        }
    }
    val search: (RouteEnd) -> Unit = { end ->
        placeSearch.open(end)
        onSearch()
    }
    val ride: () -> Unit = {
        requestPermissions(PermissionPolicy.navigation()) { granted ->
            if (!granted) {
                PlannerModel.report(LocationProblem.NOT_ALLOWED_TO_RIDE)
            } else if (!PlannerModel.locating) {
                PlannerModel.clearProblem()
                if (coordinator.state.value is RouteCoordinator.State.Preview) coordinator.accept()
                (coordinator.state.value as? RouteCoordinator.State.Accepted)?.let { accepted ->
                    CurrentRoute.route = accepted.route
                    CurrentRoute.request = accepted.request
                    RideState.startNavigation(context, accepted.route, accepted.request, goalName = (input.goal as? Place)?.name)
                    coordinator.startNavigation()
                    onRide("sess-" + accepted.route.id)
                }
            }
        }
    }

    if (current is RouteCoordinator.State.Navigating) return Riding(http) { onRide("sess-" + current.route.id) }

    val planning = locating || current is RouteCoordinator.State.Planning
    val failed = current is RouteCoordinator.State.Error && fresh
    // Nur beim ersten Anblick wächst die Linie vom Start zum Ziel; die Zahlen stehen sofort da.
    val news = remember(current) { (route != null || failed) && PlannerModel.announce(current) }
    val drawn = remember(route?.id) { Animatable(if (route != null && news) 0f else 1f) }
    LaunchedEffect(current) {
        if (news) view.feel(if (route != null) Cue.ROUTE_FOUND else Cue.INPUT_REJECTED)
    }
    LifecycleResumeEffect(PlannerModel.problem) {
        // Immer die aktuelle Meldung: Die Antwort auf den Berechtigungsdialog kommt kurz vor dem Fortsetzen.
        if (PlannerModel.problem?.let { isSolved(it, app) } == true) PlannerModel.clearProblem()
        onPauseOrDispose { }
    }
    // Je Standort-Meldung einmal spürbar, nicht noch einmal nach dem Drehen.
    val known = remember { PlannerModel.problems }
    LaunchedEffect(PlannerModel.problems) { if (PlannerModel.problems != known) view.feel(Cue.INPUT_REJECTED) }
    // Eigener Schlüssel: Nach einem Wechsel und zurück kommt dieselbe Route mit neuer Linie zurück.
    LaunchedEffect(drawn) { drawn.animateTo(1f, Motion.draw()) }
    // Der Meilenstein füllt sich erst, wenn die Linie ihn erreicht.
    val reached by remember(drawn) { derivedStateOf { drawn.value > 0.97f } }
    val phase = if (planning) movingDashes() else null
    val body = when {
        planning -> Segment.DASHED
        route != null -> Segment.ROUTE
        else -> Segment.FAINT
    }
    val turns = remember(route?.id) { route?.let(::routeTicks).orEmpty() }
    val position = PlannerModel.position.takeIf { fresh && !locating }
    val startNode = if (input.start != MyLocation) Node.RING else if (position == null) Node.RIDER_UNKNOWN else Node.RIDER
    val density = LocalDensity.current
    val span = remember(density) { RouteSpan(with(density) { FIRST_NODE_Y.roundToPx().toFloat() }) }

    LineScreen(
        dock = {
            PlannerModel.problem?.let { problem ->
                LineRow(Segment.THIN, node = Node.BLOCKED, minHeight = 76.dp) {
                    Gap(Space.M)
                    problemText(problem, input.mine ?: RouteEnd.START).let { (title, detail) -> Problem(title, detail) }
                }
            }
            when {
                route != null -> Arm("Losfahren", ride)
                input.missing != null && !planning -> input.missing?.let { Arm("${it.label} suchen", { search(it) }) }
                else -> Arm(if (planning) "Einen Moment" else "Route berechnen", calculate, enabled = !planning)
            }
        },
    ) {
        StretchMiddle(
            modifier = Modifier.onPlaced { span.page = it }.drawBehind {
                val x = laneX()
                if (route == null) {
                    segment(body, x, span.goalY, span.startY, phase?.value ?: 0f)
                } else {
                    val tip = span.startY + (span.goalY - span.startY) * drawn.value
                    segment(Segment.FAINT, x, span.goalY, tip)
                    segment(Segment.ROUTE, x, tip, span.startY)
                    ticks(turns, x, span.startY, span.goalY, drawn.value)
                }
            },
            top = {
                ScreenHeader("Planen")
                PlaceRow(
                    RouteEnd.GOAL, input.goal, position, if (route != null && reached) Node.GOAL else Node.GOAL_OPEN, Segment.NONE,
                    Modifier.onPlaced { span.goalY = span.nodeIn(it) }, !planning, search,
                )
            },
            middle = {
                Box(propagateMinConstraints = true) {
                    val swappable = input.missing == null
                    AnimatedContent(
                        targetState = Facts(input.missing, locating, planning, route, (current as? RouteCoordinator.State.Error)?.takeIf { fresh }),
                        transitionSpec = { fadeIn(Motion.calm()) togetherWith fadeOut(Motion.quick()) using SizeTransform(clip = false) },
                        contentAlignment = Alignment.CenterStart,
                        label = "Ergebnis",
                    ) { facts ->
                        Column(
                            Modifier.fillMaxWidth().heightIn(min = 140.dp)
                                .padding(start = CONTENT_START, end = CONTENT_END + if (swappable) Touch.Base else 0.dp, top = Space.L, bottom = Space.L),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            when {
                                facts.locating -> Strong("Standort wird bestimmt", Modifier.announced(), size = Type.Title)
                                facts.planning -> Strong("Route wird berechnet", Modifier.announced(), size = Type.Title)
                                facts.route != null -> {
                                    RouteFacts(facts.route)
                                    // Wer seit dem Berechnen weitergefahren ist, startet sonst am alten Ort.
                                    if (input.mine != null) OutlineAction("Standort neu bestimmen", calculate, Modifier.padding(top = Space.L))
                                }
                                facts.error != null -> Problem("Keine Route berechnet", planningErrorText(facts.error.error.code))
                                else -> { Strong("Noch keine Route", size = Type.Title); Note(nextStep(facts.missing)) }
                            }
                        }
                    }
                    if (swappable) {
                        Box(Modifier.matchParentSize().padding(end = CONTENT_END - 11.dp), contentAlignment = Alignment.CenterEnd) {
                            IconAction(WegweiserIcons.Swap, "Start und Ziel tauschen", PlannerModel::swap, enabled = !planning)
                        }
                    }
                }
            },
            bottom = {
                PlaceRow(
                    RouteEnd.START, input.start, position, startNode, Segment.THIN,
                    Modifier.onPlaced { span.startY = span.nodeIn(it) }, !planning, search,
                )
            },
        )
    }
}

/** Was in der Mitte steht; gleiche Aussage = kein Übergang. */
private data class Facts(
    val missing: RouteEnd?, val locating: Boolean, val planning: Boolean, val route: ValidatedRouteV1?, val error: RouteCoordinator.State.Error?,
)

/** Lage der beiden Knoten auf der Seite: Zwischen ihnen wird die Strecke in einem Zug gezeichnet. */
private class RouteSpan(private val nodeY: Float) {
    var page: LayoutCoordinates? = null
    var goalY by mutableFloatStateOf(0f)
    var startY by mutableFloatStateOf(0f)

    fun nodeIn(row: LayoutCoordinates): Float = (page?.takeIf { it.isAttached }?.localPositionOf(row, Offset.Zero)?.y ?: 0f) + nodeY
}

@Composable
private fun Riding(http: HttpClient, onContinue: () -> Unit) = LineScreen(dock = { Arm("Weiterfahren", onContinue, above = Segment.ROUTE) }) {
    ScreenHeader("Planen")
    LineRow(Segment.NONE, below = Segment.ROUTE, node = Node.GOAL, nodeY = FIRST_NODE_Y) {
        Strong("Diese Route fährst du gerade", Modifier.padding(top = 28.dp), size = Type.Title)
        BigValue(RideState.remainingLabel, Digits.Fact, Modifier.padding(top = Space.XL, bottom = Space.L))
        Body(RideState.remainingCaption)
        OutlineAction("Andere Route planen", { PlannerModel.restart(http) }, Modifier.padding(vertical = Space.XL))
    }
    LineRow(Segment.ROUTE, Modifier.weight(1f), below = pageEnd(Segment.ROUTE))
}

@Composable
private fun RouteFacts(route: ValidatedRouteV1) {
    val m = route.metrics
    BigValue(Format.metric(m.distanceM, Format::distance), Digits.Fact, Modifier.announced())
    Strong("Dauer " + Format.metric(m.durationS, Format::duration), Modifier.padding(top = Space.XL), size = Type.Title)
    Body("${route.maneuvers.size} Anweisungen")
    if (m.ascentM.value == null && m.energyWh.value == null) {
        Note("Anstieg und Energie unbekannt")
    } else {
        Note("Anstieg " + Format.metric(m.ascentM) { it?.let { v -> "%.0f m".format(v) } ?: Format.UNKNOWN })
        Note("Energie " + Format.metric(m.energyWh) { it?.let { v -> "%.0f Wh".format(v) } ?: Format.UNKNOWN })
    }
}

@Composable
internal fun Problem(title: String, detail: String) = Column(Modifier.announced()) {
    Strong(title, size = Type.Title, color = Palette.Amber)
    Body(detail)
}

private fun nextStep(missing: RouteEnd?): String = if (missing == null) "Jetzt die Route berechnen" else "Zuerst ${missing.label} suchen"

/** Ein Ende der Route: die ganze Fläche öffnet die Suche. */
@Composable
private fun PlaceRow(
    end: RouteEnd, spot: Spot?, position: Position?, node: Node, below: Segment, modifier: Modifier, enabled: Boolean, onSearch: (RouteEnd) -> Unit,
) = Box(modifier.fillMaxWidth().line(Segment.NONE, below, node, FIRST_NODE_Y).padding(start = CONTENT_START - Space.S, end = CONTENT_END - Space.S)) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 88.dp).press(RoundedCornerShape(Radius.Control), enabled = enabled) { onSearch(end) }
            .padding(start = Space.S, end = Space.S, top = Space.M, bottom = Space.S),
        horizontalArrangement = Arrangement.spacedBy(Space.M),
    ) {
        Column(Modifier.weight(1f)) {
            Note(end.label)
            val place = if (spot == MyLocation) position?.place else spot as? Place
            val name = if (spot == MyLocation) MyLocation.LABEL else place?.name
            Strong(name ?: "Name oder Adresse", size = Type.Title, color = if (name == null) Palette.Muted else Palette.Paper)
            (if (spot == MyLocation) positionNote(position) else place?.detail)?.takeIf(String::isNotEmpty)?.let { Note(it) }
            place?.let { wayNote(it, end) }?.let { Note(it) }
        }
        Icon(WegweiserIcons.Search, null, Modifier.align(Alignment.CenterVertically).size(26.dp), tint = if (enabled) Palette.Paper else Palette.Muted)
    }
}
