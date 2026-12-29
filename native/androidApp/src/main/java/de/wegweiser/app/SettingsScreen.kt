package de.wegweiser.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.wegweiser.core.data.ConsentFeature
import de.wegweiser.core.device.WakeWordGate
import de.wegweiser.core.ui.HudProfile
import der.wegweiser.router.Router

/** B2: Einstellungen mit echten Inhalten (HUD-Profil, Wake-Word, Consent fail-closed lokal). */
@Composable
fun SettingsScreen(router: Router) {
    var profile by rememberSaveable { mutableStateOf(HudProfile.beeline) }
    var consents by rememberSaveable { mutableStateOf(emptyMap<ConsentFeature, Boolean>()) }

    Column(
        modifier = Modifier.fillMaxSize().systemBarsPadding().background(Color(0xFF0B0F0E)).verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Einstellungen", color = Color(0xFF7CFFB2), fontSize = 24.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        Button(
            onClick = { profile = if (profile == HudProfile.beeline) HudProfile.cockpit else HudProfile.beeline },
            modifier = Modifier.height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2822), contentColor = Color(0xFF7CFFB2)),
        ) { Text("HUD-Profil: ${profile.name}") }
        Text("Wake-Word: ${WakeWordGate.REASON}", color = Color(0xFF9AA7A1), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        Text("Einwilligungen (lokal, fail-closed — nicht serverseitig synchronisiert):", color = Color(0xFFD5DDD8), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        ConsentFeature.entries.forEach { feature ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Switch(
                    checked = consents[feature] == true,
                    onCheckedChange = { consents = consents + (feature to it) },
                )
                Text(feature.name, color = Color(0xFFD5DDD8), fontFamily = FontFamily.Monospace)
            }
        }
        Button(
            onClick = { router.pop() },
            modifier = Modifier.height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2822), contentColor = Color(0xFF7CFFB2)),
        ) { Text("Zurück") }
    }
}