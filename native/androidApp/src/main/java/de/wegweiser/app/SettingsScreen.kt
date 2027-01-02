package de.wegweiser.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.wegweiser.app.device.AndroidSpeechPort
import de.wegweiser.app.ui.Body
import de.wegweiser.app.ui.CONTENT_END
import de.wegweiser.app.ui.CONTENT_START
import de.wegweiser.app.ui.Gap
import de.wegweiser.app.ui.Heading
import de.wegweiser.app.ui.LineField
import de.wegweiser.app.ui.LineRow
import de.wegweiser.app.ui.LineScreen
import de.wegweiser.app.ui.LineSwitch
import de.wegweiser.app.ui.Node
import de.wegweiser.app.ui.Note
import de.wegweiser.app.ui.OutlineAction
import de.wegweiser.app.ui.Palette
import de.wegweiser.app.ui.PressIndication
import de.wegweiser.app.ui.ScreenHeader
import de.wegweiser.app.ui.Segment
import de.wegweiser.app.ui.Space
import de.wegweiser.app.ui.Strong
import de.wegweiser.app.ui.Touch
import de.wegweiser.app.ui.Type
import de.wegweiser.app.ui.announced
import de.wegweiser.app.ui.hyphensFor
import de.wegweiser.app.ui.line
import de.wegweiser.core.data.ConsentFeature
import de.wegweiser.core.ui.HudProfile
import kotlinx.coroutines.launch

private val PROFILES = listOf(
    Triple(HudProfile.cockpit, "Karte", "Karte und nächste Abbiegung"),
    Triple(HudProfile.beeline, "Nur Pfeil", "Große Abbiegung auf Schwarz"),
)

/** Einstellungen: eine durchgehende Linie, die an der gewählten Anzeige einrastet. */
private const val NO_VOICE = "Die Ansage ließ sich nicht abspielen. Prüf in den Systemeinstellungen, ob die Sprachausgabe eine deutsche Stimme hat."

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var consents by rememberSaveable { mutableStateOf(emptyMap<ConsentFeature, Boolean>()) }
    var serverUrl by rememberSaveable { mutableStateOf(AppConfig.baseUrl) }
    var serverMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var serverError by rememberSaveable { mutableStateOf(false) }
    val saveServer = {
        serverError = !AppConfig.saveBaseUrl(context, serverUrl)
        if (!serverError) serverUrl = AppConfig.baseUrl
        serverMessage = if (serverError) "Nicht gespeichert. Die Adresse muss mit https:// beginnen." else "Gespeichert"
    }

    val scope = rememberCoroutineScope()
    var voiceMessage by remember { mutableStateOf<String?>(null) }
    val speech = remember { AndroidSpeechPort(context.applicationContext) { voiceMessage = NO_VOICE } }
    DisposableEffect(speech) {
        speech.warmUp()
        onDispose(speech::shutdown)
    }
    val tryVoice: () -> Unit = {
        scope.launch {
            voiceMessage = if (speech.speak("In 200 Metern: Links abbiegen.")) null else NO_VOICE
        }
    }

    LineScreen(tabs = false) {
        ScreenHeader("Einstellungen", line = Segment.THIN, onBack = onBack)
        Section("Anzeige beim Fahren", first = true)
        PROFILES.forEach { (profile, name, detail) ->
            val chosen = profile == AppConfig.hudProfile
            LineRow(
                Segment.THIN,
                Modifier.selectable(chosen, interactionSource = null, indication = PressIndication(RectangleShape, onVolt = false), role = Role.RadioButton) {
                    AppConfig.saveHudProfile(context, profile)
                },
                node = if (chosen) Node.CHOSEN else Node.OPTION,
                minHeight = 72.dp,
            ) { Strong(name); Note(detail) }
        }

        Section("Ansagen beim Fahren")
        SwitchRow("Abbiegungen ansagen", AppConfig.voice) { AppConfig.saveVoice(context, it) }
        LineRow(Segment.THIN) {
            voiceMessage?.let { Body(it, Modifier.announced().padding(top = Space.S), color = Palette.Amber) }
            OutlineAction("Ansage anhören", tryVoice, Modifier.padding(top = Space.S))
        }

        Section("Fahrten", "Ziel, Weg und Zeit bleiben auf diesem Gerät.")
        SwitchRow("Beendete Fahrten speichern", AppConfig.keepRides) { AppConfig.saveKeepRides(context, it) }

        Section("Server")
        LineRow(Segment.THIN) {
            LineField(
                "Adresse", serverUrl, { serverUrl = it; serverMessage = null; serverError = false }, Modifier.fillMaxWidth(),
                invalid = serverError, keyboard = KeyboardType.Uri, onDone = saveServer, clearable = true,
            )
            serverMessage?.let { Body(it, Modifier.announced().padding(top = Space.S), color = if (serverError) Palette.Amber else Palette.Paper) }
            OutlineAction("Adresse speichern", saveServer, Modifier.padding(top = Space.L), enabled = serverUrl != AppConfig.baseUrl)
        }

        Section("Einwilligungen", "Werden noch nicht gespeichert und haben noch keine Wirkung.")
        ConsentFeature.entries.filter { it != ConsentFeature.rideHistory }.forEach { feature ->
            SwitchRow(feature.label(), consents[feature] == true) { consents = consents + (feature to it) }
        }

        Section("Aktivierungswort", "Noch nicht verfügbar. Sprechen startest du auf der Startseite.")
        LineRow(Segment.THIN, below = Segment.NONE) { Gap(Space.XXL) }
    }
}

@Composable
private fun Section(title: String, note: String? = null, first: Boolean = false) =
    LineRow(Segment.THIN) {
        Heading(title, Modifier.padding(top = if (first) Space.M else 40.dp, bottom = Space.XS))
        note?.let { Note(it, Modifier.padding(bottom = Space.XS)) }
    }

private fun ConsentFeature.label(): String = when (this) {
    ConsentFeature.rideHistory -> "Fahrtverlauf"
    ConsentFeature.personalization -> "Personalisierung"
    ConsentFeature.communitySync -> "Community"
    ConsentFeature.analytics -> "Nutzungsdaten"
}

@Composable
private fun SwitchRow(name: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().line(Segment.THIN)
        .toggleable(on, interactionSource = null, indication = PressIndication(RectangleShape, onVolt = false), role = Role.Switch, onValueChange = onChange)
        .heightIn(min = Touch.Ride).padding(start = CONTENT_START, end = CONTENT_END),
    horizontalArrangement = Arrangement.spacedBy(Space.M),
    verticalAlignment = Alignment.CenterVertically,
) {
    // Neben Zustand und Schalter bleibt weniger Platz als in einer normalen Zeile.
    Body(name, Modifier.weight(1f), hyphens = hyphensFor(name, Type.Body, 140.dp))
    Note(if (on) "An" else "Aus", color = if (on) Palette.Paper else Palette.Muted)
    LineSwitch(on)
}
