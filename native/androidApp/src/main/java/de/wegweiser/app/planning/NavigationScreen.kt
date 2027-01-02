package de.wegweiser.app.planning

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.wegweiser.app.AppConfig
import de.wegweiser.app.RejoinPlan
import de.wegweiser.app.RideState
import de.wegweiser.app.ui.BigValue
import de.wegweiser.app.ui.Body
import de.wegweiser.app.ui.Digits
import de.wegweiser.app.ui.EndQuestion
import de.wegweiser.app.ui.OFF_ROUTE_Y
import de.wegweiser.app.ui.Proximity
import de.wegweiser.app.ui.Space
import de.wegweiser.app.ui.Touch
import de.wegweiser.app.ui.Type
import de.wegweiser.app.ui.announced
import de.wegweiser.app.ui.arrivalLine
import de.wegweiser.app.ui.line
import de.wegweiser.app.ui.CONTENT_END
import de.wegweiser.app.ui.CONTENT_START
import de.wegweiser.app.ui.Arm
import de.wegweiser.app.ui.FIRST_NODE_Y
import de.wegweiser.app.ui.Format
import de.wegweiser.app.ui.Heading
import de.wegweiser.app.ui.IconAction
import de.wegweiser.app.ui.LineRow
import de.wegweiser.app.ui.LineScreen
import de.wegweiser.app.ui.Node
import de.wegweiser.app.ui.Note
import de.wegweiser.app.ui.OutlineAction
import de.wegweiser.app.ui.Palette
import de.wegweiser.app.ui.PrimaryAction
import de.wegweiser.app.ui.ScreenHeader
import de.wegweiser.app.ui.Segment
import de.wegweiser.app.ui.Strong
import de.wegweiser.app.ui.Tab
import de.wegweiser.app.ui.WegweiserIcons
import de.wegweiser.app.ui.isCompactHeight
import de.wegweiser.app.ui.isLeft
import de.wegweiser.app.ui.maneuverLine
import de.wegweiser.app.ui.offRouteLine
import de.wegweiser.app.ui.pageEnd
import de.wegweiser.core.ui.HudProfile
import de.wegweiser.core.ui.HudProfiles
import de.wegweiser.core.device.LocationFix
import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.LocationSource
import der.wegweiser.georouter.contracts.ManeuverAction
import der.wegweiser.georouter.contracts.RouteLocation
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingCapabilitiesV1
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.geometry.Distance
import der.wegweiser.georouter.navigation.ProgressTracker
import der.wegweiser.georouter.navigation.RejoinEngine
import der.wegweiser.georouter.platform.HttpClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** C: aktuell akzeptierte Route + Originalauftrag (aus dem Planner-Flow). */
object CurrentRoute {
    var route: ValidatedRouteV1? = null
    var request: RouteRequestV1? = null
}

/** Karte einer Route ohne laufende Fahrt. */
@Composable
fun RouteMap(route: ValidatedRouteV1) = RouteTileMap(route.geometry, Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing))

/** Fahren: je nach Einstellung Karte mit nächster Abbiegung oder nur der Pfeil. */
@Composable
fun ActiveNavigationScreen(onTab: (Tab) -> Unit) {
    val session = RideState.session
    var left by remember { mutableStateOf(false) }
    // Nach „Beenden“ nur noch Hintergrund, bis die Startseite darüber liegt.
    if (left) return Box(Modifier.fillMaxSize().background(Palette.Ink))
    if (session == null || !RideState.isNavigating) {
        // Der Router sperrt Zurück auf diesem Screen; ohne Fahrt gibt es nichts zu schützen.
        BackHandler { onTab(Tab.START) }
        NoRide(onTab)
        return
    }
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val http = remember { HttpClient(timeoutMs = 20_000L) }
    var plan by remember(session) { mutableStateOf<RejoinPlan?>(null) }
    var searchedAt by remember(session) { mutableStateOf<Coordinate?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember(session) { mutableStateOf<String?>(null) }
    var confirmEnd by remember(session) { mutableStateOf(false) }
    val stale = rememberFixStale()
    // Wieder auf der Route: Ein gefundener Weg zurück gilt für das nächste Abkommen nicht mehr.
    LaunchedEffect(RideState.offRoute) {
        if (!RideState.offRoute) {
            plan = null
            error = null
        }
    }
    // Der gefundene Weg beginnt dort, wo gesucht wurde. Wer weitergefahren ist, muss neu suchen.
    LaunchedEffect(RideState.lastFix, plan) {
        val from = searchedAt ?: return@LaunchedEffect
        val here = RideState.lastFix?.point ?: return@LaunchedEffect
        if (plan != null && Distance.betweenM(from, Coordinate(here.lat, here.lon)) > MAX_WAY_BACK_AGE_M) {
            plan = null
            error = "Du bist weitergefahren. Such den Weg zurück noch einmal."
        }
    }
    val hint = rideHint(RideState.progress, RideState.offRoute, stale, rejoinTaken = RideState.rejoinGeometry != null)
    val offRoute = hint is RideHint.OffRoute
    val found = plan.takeIf { offRoute }

    val searchWayBack: () -> Unit = {
        scope.launch {
            error = null
            plan = null
            busy = true
            searchedAt = RideState.lastFix?.point?.let { Coordinate(it.lat, it.lon) }
            try {
                val result = computeRejoin(http, AppConfig.baseUrl)
                when {
                    !RideState.offRoute -> Unit
                    result != null -> plan = result
                    RideState.lastFix?.accuracyMeters?.value == null -> error = "Standort unbekannt. Warte auf GPS."
                    else -> error = "Kein Weg zurück gefunden. Fahr ein Stück und such noch einmal."
                }
            } finally {
                busy = false
            }
        }
    }
    val takeWayBack: (RejoinPlan) -> Unit = {
        if (!RideState.acceptRejoin(it)) error = "Nicht mehr nötig: Du bist wieder auf der Route."
        plan = null
    }

    val end: () -> Unit = { left = true; RideState.stopNavigation(context); onTab(Tab.START) }

    val arrived = hint == RideHint.Arrived
    DisposableEffect(view, arrived) {
        view.keepScreenOn = !arrived
        onDispose { view.keepScreenOn = false }
    }
    val cues = remember(session) { RideCues() }
    val cue = remember(cues, hint) { cues.next(hint) }
    LaunchedEffect(cues, hint) { cue?.let(view::feel) }
    BackHandler(confirmEnd) { confirmEnd = false }

    // Eine neue Aussage beginnt oben, sonst bliebe ihr Pfeil aus dem Bild gescrollt.
    val panelScroll = rememberScrollState()
    LaunchedEffect((hint as? RideHint.Turn)?.let { it.atM to it.instruction } ?: hint::class) { panelScroll.scrollTo(0) }

    val arrowOnly = AppConfig.hudProfile == HudProfile.beeline
    val background = Color(HudProfiles.tokens(AppConfig.hudProfile).background)
    val panel: @Composable (Modifier) -> Unit = { HintPanel(hint, large = arrowOnly, found, it, news = cue != null) }
    val controls: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(horizontal = CONTENT_END, vertical = Space.L), verticalArrangement = Arrangement.spacedBy(Space.L)) {
            // Nur dieser Teil gibt bei großer Schrift nach, von unten her: „Beenden“ bleibt immer erreichbar.
            val yielding = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState(), reverseScrolling = true)
            // Rückfrage gegen Fehltipps am Lenker; am Ziel ist sie unnötig.
            if (confirmEnd) {
                BoxWithConstraints(yielding) {
                    // Gestapelt reicht „Beenden“ weiter nach links, also liegt dann auch „Weiterfahren“ in voller Breite darüber.
                    EndQuestion({ confirmEnd = false }, end, stacked = !restFitsBeside(maxWidth, LocalDensity.current.fontScale))
                }
                return@Column
            }
            if (offRoute) {
                Column(yielding, verticalArrangement = Arrangement.spacedBy(Space.L)) {
                    // Beim Knopf statt in der Ansage: Dort könnte die Meldung bei großer Schrift unten herausfallen.
                    error?.let { Strong(it, Modifier.announced(), color = Palette.Amber) }
                    when {
                        busy -> PrimaryAction("Suche Weg zurück", {}, Modifier.fillMaxWidth(), enabled = false)
                        found != null -> PrimaryAction("Zurück zur Route", { takeWayBack(found) }, Modifier.fillMaxWidth())
                        else -> PrimaryAction("Weg zurück suchen", searchWayBack, Modifier.fillMaxWidth())
                    }
                }
            }
            BoxWithConstraints {
                val scale = LocalDensity.current.fontScale
                // Passt die Reststrecke nicht neben die Knöpfe, steht sie darüber; im Querformat hat neben der Route der Rückweg Vorrang.
                val stacked = !restFitsBeside(maxWidth, scale)
                val endBelow = besideIcons(maxWidth) < endWidth(scale)
                val endAction: @Composable (Modifier) -> Unit = {
                    if (arrived) PrimaryAction("Beenden", end, it)
                    else OutlineAction("Beenden", { view.feel(Cue.CONFIRM_END); confirmEnd = true }, it, minHeight = Touch.Ride)
                }
                Column(verticalArrangement = Arrangement.spacedBy(Space.M)) {
                    // Am Ziel zählt keine Reststrecke mehr, nur noch der Abschluss.
                    if (stacked && !arrived && !(offRoute && isCompactHeight())) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.M)) {
                            BigValue(RideState.remainingLabel, Digits.Small, Modifier.alignBy { it.measuredHeight }, live = true)
                            Note(RideState.remainingCaption(stale), Modifier.alignByBaseline().weight(1f))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S)) {
                        if (!arrived && !stacked) {
                            Column(Modifier.weight(1f)) {
                                BigValue(RideState.remainingLabel, Digits.Small, live = true)
                                Note(RideState.remainingCaption(stale), Modifier.padding(top = 6.dp))
                            }
                        }
                        // Ohne Stimme ehrlich als stumm zeigen; antippen versucht es mit der nächsten Ansage noch einmal.
                        val speaking = AppConfig.voice && !RideState.voiceFailed
                        IconAction(
                            if (speaking) WegweiserIcons.Voice else WegweiserIcons.VoiceOff,
                            if (speaking) "Ansagen ausschalten" else "Ansagen einschalten",
                            { RideState.voiceFailed = false; AppConfig.saveVoice(context, !speaking) },
                            size = Touch.Ride,
                        )
                        IconAction(WegweiserIcons.Start, "Zum Start, Fahrt läuft weiter", { onTab(Tab.START) }, size = Touch.Ride)
                        if (!endBelow) endAction(if (stacked || arrived) Modifier.weight(1f) else Modifier)
                    }
                    if (endBelow) endAction(Modifier.fillMaxWidth())
                }
            }
        }
    }
    val map: @Composable (Modifier) -> Unit = {
        RouteTileMap(
            points = RideState.rejoinGeometry ?: session.session.originalRoute.geometry,
            modifier = it,
            position = RideState.lastFix?.takeUnless { stale }?.let { fix -> Coordinate(fix.point.lat, fix.point.lon) },
            follow = true,
            connector = found?.connector?.geometry.orEmpty(),
            // Auf dem Weg zurück zählt der Fortschritt die Originalroute, nicht die gezeigte Linie.
            riddenM = RideState.progress?.progressM?.takeIf { RideState.rejoinGeometry == null } ?: 0.0,
        )
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(background).windowInsetsPadding(WindowInsets.safeDrawing)) {
        val wide = maxWidth > maxHeight
        when {
            wide && arrowOnly -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.Bottom) {
                panel(Modifier.weight(1.4f).fillMaxHeight().verticalScroll(panelScroll))
                Column(Modifier.weight(1f)) { controls() }
            }
            // Bedienung unter die Karte: Links bliebe im Querformat kein Platz für „Beenden“.
            wide -> Row(Modifier.fillMaxSize()) {
                panel(Modifier.weight(1f).fillMaxHeight().verticalScroll(panelScroll))
                MapBeside(Modifier.weight(1f).fillMaxHeight(), ownFirst = false, controls) { map(Modifier.fillMaxSize()) }
            }
            // Bedienung zuerst: Bei großer Schrift scrollt die Ansage, „Beenden“ bleibt erreichbar.
            arrowOnly -> Column(Modifier.fillMaxSize()) {
                panel(Modifier.weight(1f).verticalScroll(panelScroll))
                controls()
            }
            else -> Column(Modifier.fillMaxSize()) {
                MapBeside(Modifier.weight(1f), ownFirst = true, { panel(Modifier.verticalScroll(panelScroll)) }) { map(Modifier.fillMaxSize()) }
                controls()
            }
        }
    }
}

/**
 * Ansage oder Bedienung bekommt immer ihre volle Höhe. Bleibt kein brauchbarer Kartenausschnitt, entfällt die
 * Karte, und die Ansage samt Linie füllt den Platz. Eine schon gezeigte Karte bleibt im Hintergrund erhalten,
 * damit Ausschnitt und Zoom eine kurze Meldung überstehen.
 */
@Composable
private fun MapBeside(modifier: Modifier, ownFirst: Boolean, own: @Composable () -> Unit, map: @Composable () -> Unit) {
    val shown = remember { booleanArrayOf(false) }
    SubcomposeLayout(modifier.fillMaxWidth()) { constraints ->
        val least = MIN_MAP_HEIGHT.roundToPx()
        val content = subcompose("Eigenes", own).first()
        val fills = ownFirst && constraints.maxHeight - content.maxIntrinsicHeight(constraints.maxWidth) < least
        val fixed = content.measure(constraints.copy(minHeight = if (fills) constraints.maxHeight else 0))
        val rest = constraints.maxHeight - fixed.height
        val fits = rest >= least
        if (fits) shown[0] = true
        val height = rest.coerceAtLeast(least)
        val free = if (shown[0]) subcompose("Karte", map).first().measure(constraints.copy(minHeight = height, maxHeight = height)) else null
        layout(constraints.maxWidth, constraints.maxHeight) {
            fixed.place(0, if (ownFirst) 0 else rest)
            if (fits) free?.place(0, if (ownFirst) fixed.height else 0)
        }
    }
}

private val MIN_MAP_HEIGHT = 168.dp

/** Platz für „Beenden“: Rand und Wortbreite bei normaler Schrift; und was die Reststrecke daneben mindestens braucht. */
private val END_FRAME = 32.dp
private val END_LABEL = 76.dp
private val MIN_REST = 100.dp

private fun besideIcons(width: Dp): Dp = width - (Touch.Ride + Space.S) * 2

private fun endWidth(fontScale: Float): Dp = END_FRAME + END_LABEL * fontScale

/** Passt die Reststrecke neben beide Symbole und „Beenden“? */
private fun restFitsBeside(width: Dp, fontScale: Float): Boolean =
    besideIcons(width) - endWidth(fontScale) - Space.S >= MIN_REST * fontScale.coerceAtLeast(1f)

@Composable
private fun NoRide(onTab: (Tab) -> Unit) {
    val ended = CurrentRoute.route != null
    val ready = PlannerModel.coordinator?.state?.collectAsState()?.value?.let(PlannerModel::readyRoute)
    val open = if (ready == null) Segment.FAINT else Segment.ROUTE
    LineScreen(dock = { Arm(if (ready == null) "Route planen" else "Route ansehen", { onTab(Tab.PLAN) }, above = open) }) {
        ScreenHeader("Fahren")
        LineRow(Segment.NONE, below = open, node = if (ready == null) Node.GOAL_OPEN else Node.GOAL, nodeY = FIRST_NODE_Y) {
            Strong(
                when {
                    ready != null -> "Deine Route ist bereit"
                    ended -> "Fahrt beendet"
                    else -> "Keine laufende Fahrt"
                },
                Modifier.padding(top = 28.dp), size = Type.Title,
            )
            if (ready == null) {
                Note("Zum Fahren brauchst du eine geplante Route.")
            } else {
                BigValue(Format.metric(ready.metrics.distanceM, Format::distance), Digits.Fact, Modifier.padding(top = Space.XL, bottom = Space.L))
                Body("Dauer " + Format.metric(ready.metrics.durationS, Format::duration))
            }
        }
        LineRow(open, Modifier.weight(1f), below = pageEnd(open))
    }
}

/** Oberer Teil beim Fahren: genau eine Aussage, groß genug für einen kurzen Blick. */
@Composable
private fun HintPanel(hint: RideHint, large: Boolean, found: RejoinPlan?, modifier: Modifier, news: Boolean = false) {
    when (hint) {
        is RideHint.Turn -> {
            val left = isLeft(hint.action)
            val near = Proximity.urgency(hint.action, hint.inM) == Proximity.CLOSE
            Column(
                modifier.fillMaxWidth().maneuverLine(hint.action, hint.atM to hint.instruction, hint.inM, large).padding(
                    start = if (left) CONTENT_END else CONTENT_START,
                    end = if (left) CONTENT_START else CONTENT_END,
                    top = if (large) 108.dp else 76.dp,
                    bottom = Space.XL,
                ).heightIn(min = if (large) 240.dp else 120.dp),
            ) {
                BigValue(
                    Format.distance(hint.inM), if (large) Digits.TurnLarge else Digits.Turn, live = true,
                    color = if (near) Palette.Volt else Palette.Paper,
                )
                // „Ziel erreicht“ vom Server wäre vor der Ankunft falsch.
                Strong(if (hint.action == ManeuverAction.ARRIVE) "bis zum Ziel" else hint.instruction, Modifier.announced().padding(top = if (large) Space.XL else if (isCompactHeight()) Space.S else Space.L), size = if (large) Type.Statement else Type.Title)
            }
        }
        is RideHint.OffRoute -> Column(
            modifier.fillMaxWidth().offRouteLine().padding(start = CONTENT_START, end = CONTENT_END, top = OFF_ROUTE_Y + 34.dp, bottom = Space.XL),
        ) {
            val wayBack = found?.connector?.metrics?.distanceM?.let { Format.metric(it, Format::distance) }
            Heading("Neben der Route", Modifier.announced(), size = if (large) Type.StatementLarge else Type.Statement, color = Palette.Amber)
            if (wayBack == null && hint.distanceM == null) {
                Strong("Entfernung unbekannt", Modifier.padding(top = Space.S), size = Type.Title)
            } else {
                BigValue(wayBack ?: Format.distance(hint.distanceM), if (large) Digits.Turn else Digits.Aside, Modifier.padding(top = Space.L), live = true)
                Strong(if (wayBack != null) "Weg zurück gefunden" else "entfernt", (if (wayBack != null) Modifier.announced() else Modifier).padding(top = Space.M), size = if (large) Type.Title else Type.Body)
            }
        }
        RideHint.NoFix -> Message(modifier, Node.RIDER_UNKNOWN, Segment.FAINT, "Warte auf GPS", "Position noch unbekannt", large)
        RideHint.RejoinTaken -> Message(modifier, Node.RIDER, Segment.ROUTE, "Zurück zur Route", "Ansage folgt mit dem nächsten Standort", large)
        RideHint.SignalLost -> Message(modifier, Node.RIDER_UNKNOWN, Segment.FAINT, "Kein GPS-Signal", "Nächste Abbiegung unbekannt", large)
        RideHint.Uncertain -> Message(modifier, Node.RIDER_UNKNOWN, Segment.FAINT, "GPS ungenau", "Nächste Abbiegung gerade nicht sicher", large)
        RideHint.Follow -> Message(modifier, Node.RIDER, Segment.ROUTE, "Der Route folgen", "Keine weitere Ansage", large)
        RideHint.Arrived -> Message(
            modifier.arrivalLine(news, messageY(large), if (large) 1.5f else 1.25f), Node.NONE, Segment.NONE,
            "Ziel erreicht", "Du kannst die Fahrt beenden", large, below = Segment.NONE, color = Palette.Volt,
        )
    }
}

private fun messageY(large: Boolean) = if (large) 108.dp else 76.dp

/** Aussage ohne Abbiegung; die erste Zeile steht genau neben ihrem Zeichen auf der Linie. */
@Composable
private fun Message(
    modifier: Modifier, node: Node, above: Segment, title: String, detail: String, large: Boolean,
    below: Segment = Segment.THIN, color: Color = Palette.Paper,
) {
    val size = if (large) Type.StatementLarge else Type.Statement
    val halfLine = with(LocalDensity.current) { (size * 1.18f).toDp() / 2 }
    Column(
        modifier.fillMaxWidth().line(above, below, node, messageY(large)).heightIn(min = if (large) 240.dp else 156.dp)
            .padding(start = CONTENT_START, end = CONTENT_END, top = (messageY(large) - halfLine).coerceAtLeast(0.dp), bottom = Space.L),
    ) {
        Heading(title, Modifier.announced(), size = size, color = color)
        Strong(detail, Modifier.padding(top = Space.XS), size = if (large) Type.Title else Type.Body, color = Palette.Muted)
    }
}

/** Tunnel oder abgeschaltetes GPS: Ohne neue Fixes rechnet niemand weiter, jede Ansage wäre veraltet. */
@Composable
internal fun rememberFixStale(): Boolean {
    val fix = RideState.lastFix
    var stale by remember(RideState.session) { mutableStateOf(fixValidForMs(fix) <= 0) }
    LaunchedEffect(fix) {
        val validMs = fixValidForMs(fix)
        stale = validMs <= 0
        if (fix != null && !stale) {
            delay(validMs)
            stale = true
        }
    }
    return stale
}

/** Restliche Gültigkeit eines Fixes nach seinem echten Alter, nicht nach der Anzeigedauer des Screens. */
private fun fixValidForMs(fix: LocationFix?): Long {
    if (fix == null) return ProgressTracker.MAX_FIX_AGE_MS
    val age = (System.currentTimeMillis() - fix.timestampEpochMs).coerceAtLeast(0)
    return ProgressTracker.MAX_FIX_AGE_MS - age
}

/** So weit darf man sich seit der Suche bewegt haben, bis der gefundene Weg verfällt. */
private const val MAX_WAY_BACK_AGE_M = 100.0

/** Rejoin über RejoinEngine: Kandidaten -> bester Connector -> verschmolzene Geometrie. */
private suspend fun computeRejoin(http: HttpClient, baseUrl: String): RejoinPlan? {
    val session = RideState.session ?: return null
    val route = session.session.originalRoute
    val req = session.session.originalRequest
    val fix = RideState.lastFix ?: return null
    val accuracyM = fix.accuracyMeters.value ?: return null
    val loc = RouteLocation(
        lat = fix.point.lat, lng = fix.point.lon, source = LocationSource.GPS,
        observedAt = fix.timestampEpochMs, accuracyM = accuracyM, confirmed = true,
    )
    val caps = RoutingCapabilitiesV1(
        version = 1, coverage = emptyList(), profiles = listOf("bicycle"), hardCriteria = emptyList(),
        localEngine = null, priceVersion = "none", freeEnabled = true, premiumEnabled = false, offlineEnabled = false,
    )
    val engine = RejoinEngine(listOf(ServerRoutePlanner(http, baseUrl, caps)), System::currentTimeMillis)
    // Kandidaten ab dem echten Fortschritt, nie über den nächsten Pflichtstopp hinaus.
    val nextStopM = engine.nextMandatoryStopM(route, req, session.tracker.progressM, emptySet())
    val candidates = session.rejoinCandidates(nextStopM)
    if (candidates.isEmpty()) return null
    val (candidate, connector) = engine.computeConnector(loc, candidates, req) ?: return null
    val geometry = engine.mergeGeometry(connector, route, candidate.progressM).getOrNull() ?: return null
    return RejoinPlan(session, connector, candidate.progressM, geometry)
}
