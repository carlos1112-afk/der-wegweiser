package de.wegweiser.app

import android.os.Bundle
import android.Manifest
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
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
    private val appRouter = Router()
    private var pendingPermissionAction: ((Boolean) -> Unit)? = null
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val action = pendingPermissionAction
        pendingPermissionAction = null
        action?.invoke(PermissionPolicy.granted(result))
    }

    /** Fordert Laufzeit-Berechtigungen erst bei konkreter Nutzeraktion an. */
    fun requestPermissions(permissions: Array<String>, onResult: (Boolean) -> Unit) {
        pendingPermissionAction = onResult
        permissionLauncher.launch(permissions)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppConfig.load(this)
        savedInstanceState?.getString("routerState")?.let {
            appRouter.onRestoreInstanceState(mapOf("routerState" to it))
        }
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF7CFFB2))) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0B0F0E)) {
                    // WP-B1: App-Navigation über den selbst gebauten Router (Back/Deep-Links aktiv).
                    val router = remember { appRouter }
                    RouterBackHandler(router)
                    RouterHost(router) { route ->
                        ScreenContent(
                            route = route,
                            router = router,
                            requestPermissions = ::requestPermissions,
                        )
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
    }
}

@Composable
private fun ScreenContent(route: Route, router: Router, requestPermissions: (Array<String>, (Boolean) -> Unit) -> Unit) {
    val http = remember { HttpClient(timeoutMs = 20_000L) }
    val baseUrl = AppConfig.baseUrl
    when (route) {
        is Route.StartScreen -> ShellScreen(
            onOpenNavigation = { router.push(Route.ActiveNavigation(it)) },
            onSettings = { router.push(Route.Settings) },
            onArchive = { router.push(Route.RouteArchive) },
            onPlan = { router.push(Route.SimpleRoutePlanner()) },
            requestPermissions = requestPermissions,
        )
        is Route.Settings -> SettingsScreen(router)
        is Route.RouteArchive -> ArchiveScreen(router)
        is Route.SimpleRoutePlanner -> PlannerScreen(http, baseUrl, router, requestPermissions)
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
private fun ShellScreen(onOpenNavigation: (String) -> Unit, onSettings: () -> Unit, onArchive: () -> Unit, onPlan: () -> Unit, requestPermissions: (Array<String>, (Boolean) -> Unit) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf(HudProfile.beeline) }
    var status by remember { mutableStateOf("") }
    var bleInfo by remember { mutableStateOf("BLE: —") }
    val tokens = HudProfiles.tokens(profile)
    val ride = RideState.hud
    val fg = Color(tokens.foreground)
    val bg = Color(tokens.background)
    // Laufende Fahrt wieder öffnen; ohne Route nur Standort-Tracking, und nur mit Berechtigung.
    val startRide: () -> Unit = {
        val active = RideState.session
        if (active != null) {
            onOpenNavigation(active.session.sessionId)
        } else {
            requestPermissions(PermissionPolicy.navigation()) { granted ->
                if (granted && NavigationForegroundService.start(context)) {
                    status = ""
                    RideState.start()
                } else {
                    status = "Standortberechtigung erforderlich"
                }
            }
        }
    }
    val stopRide: () -> Unit = { RideState.stopNavigation(context) }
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
                onClick = startRide,
                modifier = Modifier.height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF14532D)),
            ) { Text("Navigation starten") }
            Button(
                onClick = stopRide,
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
                    val micAction = {
                        scope.launch {
                            val result = AndroidSpeechPort(context).listenOnce()
                            if (result is SpeechResult.Heard) {
                                when (SpeechCommandDispatcher.dispatch(result.text)) {
                                    SpeechAction.Start -> startRide()
                                    SpeechAction.Stop -> stopRide()
                                    SpeechAction.ZoomIn -> RideState.zoomIn()
                                    SpeechAction.ZoomOut -> RideState.zoomOut()
                                    SpeechAction.Status -> status = "Rest ${RideState.remainingLabel}"
                                    else -> { }
                                }
                            } else {
                                status = "Sprache nicht verfügbar"
                            }
                        }
                    }
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO)) { granted ->
                        if (granted) micAction() else status = "Mikrofonberechtigung verweigert"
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
                    val blePerms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
                    } else {
                        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
                    }
                    val scanAction = {
                        bleInfo = "BLE: scan…"
                        AndroidBlePort(context).scan { res ->
                            if (res.kind == BleDeviceKind.bike_motor) {
                                bleInfo = "BLE: " + (res.name ?: res.address)
                            }
                        }
                    }
                    requestPermissions(blePerms) { granted ->
                        if (granted) scanAction() else bleInfo = "BLE: Berechtigung verweigert"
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