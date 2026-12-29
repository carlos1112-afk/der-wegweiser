package de.wegweiser.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import der.wegweiser.georouter.archive.ArchiveEntry
import der.wegweiser.georouter.archive.ArchiveType
import der.wegweiser.georouter.archive.FileRouteArchive
import der.wegweiser.georouter.archive.initRouteArchive
import der.wegweiser.georouter.archive.platformArchiveStore
import der.wegweiser.router.Router

/** B2: Archiv mit echten Einträgen aus dem lokalen FileRouteArchive (leerer Zustand erlaubt). */
@Composable
fun ArchiveScreen(router: Router) {
    val context = LocalContext.current
    var entries by remember { mutableStateOf<List<ArchiveEntry>?>(null) }

    LaunchedEffect(Unit) {
        initRouteArchive(context)
        val archive = FileRouteArchive(platformArchiveStore()) { System.currentTimeMillis() }
        entries = (archive.list(ArchiveType.PLANNED_ROUTE) + archive.list(ArchiveType.RIDE))
            .sortedByDescending { it.savedAtMs }
    }

    Column(
        modifier = Modifier.fillMaxSize().systemBarsPadding().background(Color(0xFF0B0F0E)).verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Archiv", color = Color(0xFF7CFFB2), fontSize = 24.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        when (val list = entries) {
            null -> Text("Lade…", color = Color(0xFF9AA7A1), fontFamily = FontFamily.Monospace)
            else -> if (list.isEmpty()) {
                Text("Keine Einträge im lokalen Archiv.", color = Color(0xFF9AA7A1), fontFamily = FontFamily.Monospace)
            } else {
                list.forEach { e ->
                    Text("${e.type.name} · ${e.savedAtMs} · ${e.id.take(20)}", color = Color(0xFFD5DDD8), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                }
            }
        }
        Button(
            onClick = { router.pop() },
            modifier = Modifier.height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2822), contentColor = Color(0xFF7CFFB2)),
        ) { Text("Zurück") }
    }
}