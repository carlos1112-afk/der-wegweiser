package de.wegweiser.app.planning

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.wegweiser.app.AppConfig
import de.wegweiser.app.RejoinPlan
import de.wegweiser.app.RideState
import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.MetricQuality
import der.wegweiser.georouter.contracts.MetricV1
import der.wegweiser.georouter.contracts.LocationSource
import der.wegweiser.georouter.contracts.RouteLocation
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingCapabilitiesV1
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.navigation.RejoinEngine
import der.wegweiser.georouter.platform.HttpClient
import der.wegweiser.router.Router
import kotlinx.coroutines.launch

/** C: aktuell akzeptierte Route + Originalauftrag (aus dem Planner-Flow). */
object CurrentRoute {
    var route: ValidatedRouteV1? = null
    var request: RouteRequestV1? = null
}

/** D5: Karten-Vorschau auf echten OSM-Tiles (MapLibre); Route als Polyline. */
@Composable
fun RoutePointsMap(points: List<Coordinate>, position: Coordinate? = null) {
    RouteTileMap(points, Modifier.fillMaxWidth(), position)
}

@Composable
fun RouteMap(route: ValidatedRouteV1) = RoutePointsMap(route.geometry)

/** C2: aktive Navigation + interaktive Rejoin-Auswahl (Connector + Merge, kein Fake-Route). */
@Composable
fun ActiveNavigationScreen(router: Router) {
    val route = CurrentRoute.route
    val http = remember { HttpClient(timeoutMs = 20_000L) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rejoinPlan by remember { mutableStateOf<RejoinPlan?>(null) }
    var rejoinBusy by remember { mutableStateOf(false) }
    var rejoinError by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier.fillMaxWidth().systemBarsPadding().background(Color(0xFF0B0F0E)).verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Navigation", color = Color(0xFF7CFFB2), fontSize = 24.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        if (route == null) {
            Text("Keine aktive Route — erst planen und übernehmen.", color = Color(0xFF9AA7A1), fontFamily = FontFamily.Monospace)
        } else {
            // Nach Fahrtende keinen veralteten Standort mehr zeigen.
            val position = RideState.lastFix?.takeIf { RideState.isNavigating }?.let { Coordinate(it.point.lat, it.point.lon) }
            RoutePointsMap(RideState.rejoinGeometry ?: route.geometry, position)
            if (!RideState.isNavigating) {
                Text("Navigation beendet.", color = Color(0xFFFFB4A2), fontFamily = FontFamily.Monospace)
            }
            Text("Distanz: ${metricLabel(route.metrics.distanceM)} m", color = Color(0xFFD5DDD8), fontFamily = FontFamily.Monospace)
            Text("Rest: ${RideState.remainingLabel}", color = Color(0xFF7CFFB2), fontFamily = FontFamily.Monospace)
            Text("Dauer: ${metricLabel(route.metrics.durationS)} s", color = Color(0xFFD5DDD8), fontFamily = FontFamily.Monospace)
            Text("Höhe: ${metricLabel(route.metrics.ascentM)} m", color = Color(0xFFD5DDD8), fontFamily = FontFamily.Monospace)
            Text("Energie: ${metricLabel(route.metrics.energyWh)} Wh", color = Color(0xFFD5DDD8), fontFamily = FontFamily.Monospace)
            Text("Manöver: ${route.maneuvers.size}", color = Color(0xFF9AA7A1), fontFamily = FontFamily.Monospace)
            if (RideState.offRoute) {
                Text("Off-route — Rejoin nötig", color = Color(0xFFFFB4A2), fontFamily = FontFamily.Monospace)
            }
            if (RideState.rejoinGeometry != null) {
                Text("Rückführung zur Route aktiv", color = Color(0xFF7CFFB2), fontFamily = FontFamily.Monospace)
            }
            Text("Nächste Manöver:", color = Color(0xFF9AA7A1), fontFamily = FontFamily.Monospace)
            val next = RideState.progress?.nextManeuver
            if (next != null) {
                Text("${next.action.name} · ${next.instruction}", color = Color(0xFF7CFFB2), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            } else {
                route.maneuvers.take(4).forEach { m ->
                    Text("${m.action.name} · ${m.instruction}", color = Color(0xFFD5DDD8), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                }
            }

            Button(
                onClick = {
                    scope.launch {
                        rejoinError = null
                        rejoinPlan = null
                        rejoinBusy = true
                        try {
                            rejoinPlan = computeRejoin(http, AppConfig.baseUrl)
                            if (rejoinPlan == null) rejoinError = "Kein Rejoin-Connector (kein Fix oder kein Server)"
                        } finally {
                            rejoinBusy = false
                        }
                    }
                },
                modifier = Modifier.height(48.dp),
                enabled = RideState.offRoute && !rejoinBusy,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2822), contentColor = Color(0xFF7CFFB2)),
            ) { Text("Rejoin berechnen") }
            if (rejoinError != null) Text(rejoinError!!, color = Color(0xFFFFB4A2), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            rejoinPlan?.let { plan ->
                Text("Rejoin: ${plan.geometry.size} Punkte", color = Color(0xFF7CFFB2), fontFamily = FontFamily.Monospace)
                Button(
                    onClick = {
                        if (!RideState.acceptRejoin(plan)) rejoinError = "Rejoin nicht mehr gültig (wieder auf Route oder Fahrt beendet)"
                        rejoinPlan = null
                    },
                    modifier = Modifier.height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF14532D)),
                ) { Text("Rejoin übernehmen") }
                RoutePointsMap(plan.geometry, position)
            }
        }
        if (RideState.isNavigating) {
            Button(
                onClick = {
                    RideState.stopNavigation(context)
                    router.pop()
                },
                modifier = Modifier.height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3F1D1D)),
            ) { Text("Navigation beenden") }
        }
        Button(
            onClick = { router.pop() },
            modifier = Modifier.height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2822), contentColor = Color(0xFF7CFFB2)),
        ) { Text("Zurück") }
    }
}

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

/** Ehrliche Metrik-Anzeige: UNKNOWN bleibt unbekannt (nie 0 s/0 m als Ersatzwert). */
private fun metricLabel(m: MetricV1): String = when (m.quality) {
    MetricQuality.UNKNOWN -> "unbekannt"
    else -> m.value?.let { "%.0f".format(it) } ?: "unbekannt"
}