package de.wegweiser.app.planning

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.wegweiser.app.RideState
import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.LocationSource
import der.wegweiser.georouter.contracts.RouteLocation
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingCapabilitiesV1
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.navigation.ProgressTracker
import der.wegweiser.georouter.navigation.RejoinEngine
import der.wegweiser.georouter.platform.HttpClient
import der.wegweiser.router.Router
import kotlinx.coroutines.launch

/** C: aktuell akzeptierte Route + Originalauftrag (aus dem Planner-Flow). */
object CurrentRoute {
    var route: ValidatedRouteV1? = null
    var request: RouteRequestV1? = null
}

/** C3: Karten-Vorschau ohne SDK — Polyline + Start/Ziel auf Canvas (kein Tile-Map). */
@Composable
fun RoutePointsMap(points: List<Coordinate>) {
    val minLat = points.minOf { it.lat }; val maxLat = points.maxOf { it.lat }
    val minLng = points.minOf { it.lng }; val maxLng = points.maxOf { it.lng }
    Canvas(
        modifier = Modifier.fillMaxWidth().height(220.dp).background(Color(0xFF0B0F0E)),
    ) {
        val w = size.width
        val h = size.height
        fun x(lng: Double): Float = (((lng - minLng) / (maxLng - minLng).coerceAtLeast(1e-9)) * w).toFloat()
        fun y(lat: Double): Float = (h - ((lat - minLat) / (maxLat - minLat).coerceAtLeast(1e-9)) * h).toFloat()
        for (i in 0 until points.size - 1) {
            drawLine(
                color = Color(0xFF7CFFB2),
                start = Offset(x(points[i].lng), y(points[i].lat)),
                end = Offset(x(points[i + 1].lng), y(points[i + 1].lat)),
                strokeWidth = 4f,
            )
        }
        drawCircle(Color(0xFF14532D), radius = 10f, center = Offset(x(points.first().lng), y(points.first().lat)))
        drawCircle(Color(0xFFFFB4A2), radius = 10f, center = Offset(x(points.last().lng), y(points.last().lat)))
    }
}

@Composable
fun RouteMap(route: ValidatedRouteV1) = RoutePointsMap(route.geometry)

/** C2: aktive Navigation + interaktive Rejoin-Auswahl (Connector + Merge, kein Fake-Route). */
@Composable
fun ActiveNavigationScreen(router: Router) {
    val route = CurrentRoute.route
    val http = remember { HttpClient(timeoutMs = 20_000L) }
    val baseUrl = "http://10.0.2.2:8080"
    val scope = rememberCoroutineScope()
    var rejoinResult by remember { mutableStateOf<List<Coordinate>?>(null) }
    var rejoinError by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier.fillMaxWidth().background(Color(0xFF0B0F0E)).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Navigation", color = Color(0xFF7CFFB2), fontSize = 24.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        if (route == null) {
            Text("Keine aktive Route — erst planen und übernehmen.", color = Color(0xFF9AA7A1), fontFamily = FontFamily.Monospace)
        } else {
            RouteMap(route)
            Text("Distanz: ${route.metrics.distanceM.value?.toInt() ?: 0} m", color = Color(0xFFD5DDD8), fontFamily = FontFamily.Monospace)
            Text("Dauer: ${route.metrics.durationS.value?.toInt() ?: 0} s", color = Color(0xFFD5DDD8), fontFamily = FontFamily.Monospace)
            Text("Manöver: ${route.maneuvers.size}", color = Color(0xFF9AA7A1), fontFamily = FontFamily.Monospace)
            if (RideState.offRoute) {
                Text("Off-route — Rejoin nötig", color = Color(0xFFFFB4A2), fontFamily = FontFamily.Monospace)
            }
            Text("Nächste Manöver:", color = Color(0xFF9AA7A1), fontFamily = FontFamily.Monospace)
            route.maneuvers.take(4).forEach { m ->
                Text("${m.action.name} · ${m.instruction}", color = Color(0xFFD5DDD8), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            }

            Button(
                onClick = {
                    scope.launch {
                        rejoinError = null
                        rejoinResult = computeRejoin(http, baseUrl)
                        if (rejoinResult == null) rejoinError = "Kein Rejoin-Connector (kein Fix oder kein Server)"
                    }
                },
                modifier = Modifier.height(48.dp),
                enabled = RideState.controller.lastFix != null,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2822), contentColor = Color(0xFF7CFFB2)),
            ) { Text("Rejoin berechnen") }
            if (rejoinError != null) Text(rejoinError!!, color = Color(0xFFFFB4A2), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            rejoinResult?.let { merged ->
                Text("Rejoin: ${merged.size} Punkte", color = Color(0xFF7CFFB2), fontFamily = FontFamily.Monospace)
                RoutePointsMap(merged)
            }
        }
        Button(
            onClick = { router.pop() },
            modifier = Modifier.height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2822), contentColor = Color(0xFF7CFFB2)),
        ) { Text("Zurück") }
    }
}

/** Rejoin über RejoinEngine: Kandidaten -> bester Connector -> verschmolzene Geometrie. */
private suspend fun computeRejoin(http: HttpClient, baseUrl: String): List<Coordinate>? {
    val route = CurrentRoute.route ?: return null
    val req = CurrentRoute.request ?: return null
    val fix = RideState.controller.lastFix ?: return null
    val loc = RouteLocation(
        lat = fix.point.lat, lng = fix.point.lon, source = LocationSource.GPS,
        observedAt = fix.timestampEpochMs, accuracyM = 5.0, confirmed = true,
    )
    val candidates = ProgressTracker(route).rejoinCandidates(null)
    if (candidates.isEmpty()) return null
    val caps = RoutingCapabilitiesV1(
        version = 1, coverage = emptyList(), profiles = listOf("bicycle"), hardCriteria = emptyList(),
        localEngine = null, priceVersion = "none", freeEnabled = true, premiumEnabled = false, offlineEnabled = false,
    )
    val engine = RejoinEngine(listOf(ServerRoutePlanner(http, baseUrl, caps)), System::currentTimeMillis)
    val (candidate, connector) = engine.computeConnector(loc, candidates, req) ?: return null
    return engine.mergeGeometry(connector, route, candidate.progressM).getOrNull()
}