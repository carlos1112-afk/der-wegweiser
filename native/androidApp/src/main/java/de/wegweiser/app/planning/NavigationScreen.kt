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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.wegweiser.app.RideState
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.router.Router

/** C: aktuell akzeptierte Route (aus dem Planner-Flow). */
object CurrentRoute {
    var route: ValidatedRouteV1? = null
}

/** C3: Karten-Vorschau ohne SDK — Polyline + Start/Ziel auf Canvas (kein Tile-Map). */
@Composable
fun RouteMap(route: ValidatedRouteV1) {
    val pts = route.geometry
    val minLat = pts.minOf { it.lat }; val maxLat = pts.maxOf { it.lat }
    val minLng = pts.minOf { it.lng }; val maxLng = pts.maxOf { it.lng }
    Canvas(
        modifier = Modifier.fillMaxWidth().height(220.dp).background(Color(0xFF0B0F0E)),
    ) {
        val w = size.width
        val h = size.height
        fun x(lng: Double): Float = (((lng - minLng) / (maxLng - minLng).coerceAtLeast(1e-9)) * w).toFloat()
        fun y(lat: Double): Float = (h - ((lat - minLat) / (maxLat - minLat).coerceAtLeast(1e-9)) * h).toFloat()
        for (i in 0 until pts.size - 1) {
            drawLine(
                color = Color(0xFF7CFFB2),
                start = Offset(x(pts[i].lng), y(pts[i].lat)),
                end = Offset(x(pts[i + 1].lng), y(pts[i + 1].lat)),
                strokeWidth = 4f,
            )
        }
        drawCircle(Color(0xFF14532D), radius = 10f, center = Offset(x(pts.first().lng), y(pts.first().lat)))
        drawCircle(Color(0xFFFFB4A2), radius = 10f, center = Offset(x(pts.last().lng), y(pts.last().lat)))
    }
}

/** C2: aktive Navigation — Karte, HUD (Rest/Manöver), Off-route-Hinweis. */
@Composable
fun ActiveNavigationScreen(router: Router) {
    val route = CurrentRoute.route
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
        }
        Button(
            onClick = { router.pop() },
            modifier = Modifier.height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2822), contentColor = Color(0xFF7CFFB2)),
        ) { Text("Zurück") }
    }
}