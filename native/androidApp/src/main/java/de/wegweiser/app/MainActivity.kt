package de.wegweiser.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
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
import de.wegweiser.app.device.AndroidBlePort
import de.wegweiser.app.device.AndroidSpeechPort
import de.wegweiser.app.device.NavigationForegroundService
import de.wegweiser.core.device.BleDeviceKind
import de.wegweiser.core.device.SpeechResult
import de.wegweiser.core.device.WakeWordGate
import de.wegweiser.core.speech.SpeechAction
import de.wegweiser.core.speech.SpeechCommandDispatcher
import de.wegweiser.core.ui.HudProfile
import de.wegweiser.core.ui.HudProfiles
import de.wegweiser.core.validation.RouteValidation
import der.wegweiser.router.Route
import der.wegweiser.router.Router
import der.wegweiser.router.RouterBackHandler
import der.wegweiser.router.RouterHost
import der.wegweiser.georouter.platform.HttpClient
import de.wegweiser.app.planning.PlannerScreen
import de.wegweiser.app.planning.ActiveNavigationScreen
import de.wegweiser.app.planning.CurrentRoute
import de.wegweiser.app.planning.RouteMap
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF7CFFB2))) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0B0F0E)) {
                    // WP-B1: App-Navigation über den selbst gebauten Router (Back/Deep-Links aktiv).
                    val router = remember { Router() }
                    RouterBackHandler(router)
                    RouterHost(router) { route ->
                        ScreenContent(
                            route = route,
                            router = router,
                            onStart = { NavigationForegroundService.start(this) },
                            onStop = { NavigationForegroundService.stop(this) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ScreenContent(route: Route, router: Router, onStart: () -> Unit, onStop: () -> Unit) {
    val http = remember { HttpClient(timeoutMs = 20_000L) }
    val baseUrl = "http://10.0.2.2:8080"
    when (route) {
        is Route.StartScreen -> ShellScreen(
            onStart = onStart,
            onStop = onStop,
            onSettings = { router.push(Route.Settings) },
            onArchive = { router.push(Route.RouteArchive) },
            onPlan = { router.push(Route.SimpleRoutePlanner()) },
        )
        is Route.Settings -> SettingsScreen(router)
        is Route.RouteArchive -> ArchiveScreen(router)
        is Route.SimpleRoutePlanner -> PlannerScreen(http, baseUrl, router)
        is Route.MapView -> {
            val r = CurrentRoute.route
            if (r != null) RouteMap(r) else PlaceholderScreen("Karte (keine Route)", router)
        }
        is Route.ActiveNavigation -> ActiveNavigationScreen(router)
        else -> PlaceholderScreen(route::class.simpleName ?: "Screen", router)
    }
}

@Composable
private fun PlaceholderScreen(title: String, router: Router) {
    Column(
        modifier = Modifier.fillMaxSize().background(Color(0xFF0B0F0E)).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = Color(0xFF7CFFB2), fontSize = 24.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        Text("Noch nicht implementiert (Platzhalter).", color = Color(0xFF9AA7A1), fontFamily = FontFamily.Monospace)
        Button(
            onClick = { router.pop() },
            modifier = Modifier.height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2822), contentColor = Color(0xFF7CFFB2)),
        ) { Text("Zurück") }
    }
}

@Composable
private fun ShellScreen(onStart: () -> Unit, onStop: () -> Unit, onSettings: () -> Unit, onArchive: () -> Unit, onPlan: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf(HudProfile.beeline) }
    var status by remember { mutableStateOf("") }
    var bleInfo by remember { mutableStateOf("BLE: —") }
    val tokens = HudProfiles.tokens(profile)
    val ride = RideState.hud
    val fg = Color(tokens.foreground)
    val bg = Color(tokens.background)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .background(bg)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "DER WEGWEISER",
            color = Color(0xFF7CFFB2),
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            "HUD ${tokens.profile.name} · ${ride.name} · Rest ${RideState.remainingLabel}",
            color = Color(0xFF9AA7A1),
            fontFamily = FontFamily.Monospace,
        )
        Text(
            "RouteValidation ${RouteValidation.VERSION}\nWake-Word: ${WakeWordGate.REASON}",
            color = Color(0xFFD5DDD8),
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
        )
        if (RideState.offRoute) {
            Text("Off-route — Rejoin nötig", color = Color(0xFFFFB4A2), fontFamily = FontFamily.Monospace)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = {
                    profile = if (profile == HudProfile.beeline) HudProfile.cockpit else HudProfile.beeline
                },
                modifier = Modifier.height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2822), contentColor = fg),
            ) { Text("Profil") }
            Button(
                onClick = {
                    RideState.start()
                    onStart()
                },
                modifier = Modifier.height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF14532D)),
            ) { Text("Navigation starten") }
            Button(
                onClick = {
                    RideState.stop()
                    onStop()
                },
                modifier = Modifier.height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3F1D1D)),
            ) { Text("Beenden") }
        }
        // WP-B1: Navigation zu weiteren Screens über den Router.
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = onSettings,
                modifier = Modifier.height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2822), contentColor = fg),
            ) { Text("Einstellungen") }
            Button(
                onClick = onArchive,
                modifier = Modifier.height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2822), contentColor = fg),
            ) { Text("Archiv") }
            Button(
                onClick = onPlan,
                modifier = Modifier.height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2822), contentColor = fg),
            ) { Text("Route planen") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = {
                    scope.launch {
                        val result = AndroidSpeechPort(context).listenOnce()
                        if (result is SpeechResult.Heard) {
                            when (SpeechCommandDispatcher.dispatch(result.text)) {
                                SpeechAction.Start -> { RideState.start(); onStart() }
                                SpeechAction.Stop -> { RideState.stop(); onStop() }
                                SpeechAction.ZoomIn -> RideState.zoomIn()
                                SpeechAction.ZoomOut -> RideState.zoomOut()
                                SpeechAction.Status -> status = "Rest ${RideState.remainingLabel}"
                                else -> { }
                            }
                        } else {
                            status = "Sprache nicht verfügbar"
                        }
                    }
                },
                modifier = Modifier.height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2822), contentColor = fg),
            ) { Text("Mikrofon") }
            Button(
                onClick = { RideState.zoomIn() },
                modifier = Modifier.height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2822), contentColor = fg),
            ) { Text("Zoom +") }
            Button(
                onClick = { RideState.zoomOut() },
                modifier = Modifier.height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2822), contentColor = fg),
            ) { Text("Zoom −") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = {
                    bleInfo = "BLE: scan…"
                    AndroidBlePort(context).scan { res ->
                        if (res.kind == BleDeviceKind.bike_motor) {
                            bleInfo = "BLE: " + (res.name ?: res.address)
                        }
                    }
                },
                modifier = Modifier.height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2822), contentColor = fg),
            ) { Text("BLE scan") }
        }
        Text(bleInfo, color = Color(0xFFD5DDD8), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        Text("Zoom ${RideState.zoom}", color = Color(0xFF9AA7A1), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        if (status.isNotEmpty()) {
            Text(status, color = Color(0xFF7CFFB2), fontFamily = FontFamily.Monospace)
        }
        Spacer(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .background(Color(0xFF121816), RoundedCornerShape(8.dp)),
        )
    }
}