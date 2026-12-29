package de.wegweiser.app.planning
import android.Manifest

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import der.wegweiser.georouter.contracts.MetricQuality
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.platform.HttpClient
import der.wegweiser.georouter.planning.RouteCoordinator
import der.wegweiser.router.Router
import der.wegweiser.router.Route
import de.wegweiser.app.RideState
import kotlinx.coroutines.launch

/** B3: RouteCoordinator-State (StateFlow) in Compose gebunden; B2: echte Planungs-Inhalte. */
@Composable
fun PlannerScreen(http: HttpClient, baseUrl: String, router: Router, requestPermissions: ((Array<String>, (Boolean) -> Unit) -> Unit)? = null) {
    val coordinator = remember { onlineCoordinator(http, baseUrl) }
    val context = LocalContext.current
    val state by coordinator.state.collectAsState()
    val scope = rememberCoroutineScope()

    var originLat by rememberSaveable { mutableStateOf("52.52") }
    var originLon by rememberSaveable { mutableStateOf("13.40") }
    var destLat by rememberSaveable { mutableStateOf("52.53") }
    var destLon by rememberSaveable { mutableStateOf("13.41") }
    var parseError by rememberSaveable { mutableStateOf<String?>(null) }
    var permissionError by rememberSaveable { mutableStateOf<String?>(null) }

    fun label(m: der.wegweiser.georouter.contracts.MetricV1): String =
        when (m.quality) {
            MetricQuality.UNKNOWN -> "unbekannt"
            else -> m.value?.let { "%.0f".format(it) } ?: "unbekannt"
        }

    Column(
        modifier = Modifier.fillMaxSize().systemBarsPadding().background(Color(0xFF0B0F0E)).verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Route planen", color = Color(0xFF7CFFB2), fontSize = 24.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = originLat, onValueChange = { originLat = it }, label = { Text("Start lat") }, modifier = Modifier.weight(1f), singleLine = true)
            OutlinedTextField(value = originLon, onValueChange = { originLon = it }, label = { Text("Start lon") }, modifier = Modifier.weight(1f), singleLine = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = destLat, onValueChange = { destLat = it }, label = { Text("Ziel lat") }, modifier = Modifier.weight(1f), singleLine = true)
            OutlinedTextField(value = destLon, onValueChange = { destLon = it }, label = { Text("Ziel lon") }, modifier = Modifier.weight(1f), singleLine = true)
        }
        if (parseError != null) Text(parseError!!, color = Color(0xFFFFB4A2), fontFamily = FontFamily.Monospace, fontSize = 12.sp)

        Button(
            onClick = {
                val a = originLat.toDoubleOrNull(); val b = originLon.toDoubleOrNull()
                val c = destLat.toDoubleOrNull(); val d = destLon.toDoubleOrNull()
                if (a == null || b == null || c == null || d == null) {
                    parseError = "Ungültige Koordinaten"
                } else {
                    parseError = null
                    scope.launch {
                        val now = System.currentTimeMillis()
                        coordinator.plan(GeoRequests.destination(a, b, c, d, now, "app-" + now))
                    }
                }
            },
            modifier = Modifier.height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF14532D)),
            enabled = state !is RouteCoordinator.State.Planning && state !is RouteCoordinator.State.Navigating,
        ) { Text("Planen") }

        when (val s = state) {
            is RouteCoordinator.State.Idle -> Text("Bereit — Koordinaten eingeben und planen.", color = Color(0xFF9AA7A1), fontFamily = FontFamily.Monospace)
            is RouteCoordinator.State.Planning -> Text("Plane…", color = Color(0xFF9AA7A1), fontFamily = FontFamily.Monospace)
            is RouteCoordinator.State.Preview -> {
                val r = s.route
                Text("Distanz: ${label(r.metrics.distanceM)} m", color = Color(0xFFD5DDD8), fontFamily = FontFamily.Monospace)
                Text("Dauer: ${label(r.metrics.durationS)} s", color = Color(0xFFD5DDD8), fontFamily = FontFamily.Monospace)
                Text("Energie: ${label(r.metrics.energyWh)} Wh", color = Color(0xFFD5DDD8), fontFamily = FontFamily.Monospace)
                Text("Manöver: ${r.maneuvers.size}", color = Color(0xFF9AA7A1), fontFamily = FontFamily.Monospace)
                Button(
                    onClick = { coordinator.accept() },
                    modifier = Modifier.height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF14532D)),
                ) { Text("Route übernehmen") }
            }
            is RouteCoordinator.State.Accepted -> {
                Text("Route akzeptiert.", color = Color(0xFF7CFFB2), fontFamily = FontFamily.Monospace)
                Button(
                    onClick = {
                        val required = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.POST_NOTIFICATIONS)
                        val startAction = {
                            permissionError = null
                            CurrentRoute.route = s.route
                            CurrentRoute.request = s.request
                            RideState.startNavigation(context, s.route, s.request)
                            coordinator.startNavigation()
                            router.push(Route.ActiveNavigation("sess-" + s.route.id))
                        }
                        if (requestPermissions != null) {
                            requestPermissions.invoke(required) { granted ->
                                if (granted) startAction() else permissionError = "Standortberechtigung erforderlich"
                            }
                        } else {
                            startAction()
                        }
                    },
                    modifier = Modifier.height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF14532D)),
                ) { Text("Navigation starten") }
                if (permissionError != null) Text(permissionError!!, color = Color(0xFFFFB4A2), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            }
            is RouteCoordinator.State.Navigating -> Text("Navigation läuft.", color = Color(0xFF7CFFB2), fontFamily = FontFamily.Monospace)
            is RouteCoordinator.State.Completed -> Text("Navigation abgeschlossen.", color = Color(0xFF7CFFB2), fontFamily = FontFamily.Monospace)
            is RouteCoordinator.State.Error -> Text("Fehler: ${s.error.message}", color = Color(0xFFFFB4A2), fontFamily = FontFamily.Monospace)
        }

        Button(
            onClick = { router.pop() },
            modifier = Modifier.height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2822), contentColor = Color(0xFF7CFFB2)),
        ) { Text("Zurück") }
    }
}