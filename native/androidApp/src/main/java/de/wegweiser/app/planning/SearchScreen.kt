package de.wegweiser.app.planning

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import de.wegweiser.app.ui.Arm
import de.wegweiser.app.ui.CONTENT_END
import de.wegweiser.app.ui.CONTENT_START
import de.wegweiser.app.ui.LineField
import de.wegweiser.app.ui.LineRow
import de.wegweiser.app.ui.LineScreen
import de.wegweiser.app.ui.Node
import de.wegweiser.app.ui.Note
import de.wegweiser.app.ui.Radius
import de.wegweiser.app.ui.ScreenHeader
import de.wegweiser.app.ui.Segment
import de.wegweiser.app.ui.Space
import de.wegweiser.app.ui.Strong
import de.wegweiser.app.ui.Touch
import de.wegweiser.app.ui.Type
import de.wegweiser.app.ui.announced
import de.wegweiser.app.ui.line
import de.wegweiser.app.ui.press
import der.wegweiser.georouter.platform.HttpClient

/** Start oder Ziel per Name, Adresse oder Koordinaten finden. [onClose] = false, wenn die Seite schon zu ist. */
@Composable
fun SearchScreen(http: HttpClient, baseUrl: String, onClose: () -> Boolean) {
    val search = placeSearch
    val state = search.state
    val end = search.end
    val view = LocalView.current
    val focus = LocalFocusManager.current
    val field = remember { FocusRequester() }
    // Mit Treffern oder nach dem Drehen nicht noch einmal die Tastatur darüberlegen.
    LaunchedEffect(Unit) { if (search.query.isEmpty()) field.requestFocus() }
    // Je Fehler einmal spürbar, nicht noch einmal nach dem Drehen.
    val known = remember { search.failures }
    LaunchedEffect(search.failures) { if (search.failures != known) view.feel(Cue.INPUT_REJECTED) }

    val choose: (Spot) -> Unit = { spot ->
        if (onClose()) PlannerModel.choose(end, spot)
    }
    val submit: () -> Unit = {
        focus.clearFocus()
        search.submit { searchPlaces(http, baseUrl, it) }?.let(choose)
    }

    val running = state == SearchState.Running
    LineScreen(
        tabs = false,
        dock = if (state is SearchState.Found && state.places.isNotEmpty()) null else ({
            Arm(if (running) "Einen Moment" else "Suchen", submit, enabled = !running && search.query.isNotBlank(), below = Segment.NONE)
        }),
    ) {
        ScreenHeader("${end.label} suchen", line = Segment.THIN, onBack = { onClose() })
        LineRow(Segment.THIN) {
            LineField(
                "Name oder Adresse", search.query, search::type, Modifier.fillMaxWidth().focusRequester(field),
                invalid = state is SearchState.Failed && state.problem in INPUT_PROBLEMS, action = ImeAction.Search, onDone = submit, clearable = true,
            )
        }
        when (state) {
            SearchState.Idle -> {
                // Start und Ziel können nicht beide hier sein.
                if (PlannerModel.input.mine.let { it == null || it == end }) {
                    Hit(MyLocation.LABEL, listOf(positionNote(null)), Node.RIDER_UNKNOWN, Segment.THIN) { choose(MyLocation) }
                }
                Message { Note("Zum Beispiel Torstraße 1, Berlin. Koordinaten wie 52.52, 13.40 gehen auch.") }
            }
            SearchState.Running -> Message { Strong("Suche läuft", Modifier.announced(), size = Type.Title) }
            is SearchState.Failed -> Message { problemText(state.problem).let { (title, detail) -> Problem(title, detail) } }
            is SearchState.Found -> if (state.places.isEmpty()) {
                Message {
                    Strong("Nichts gefunden", Modifier.announced(), size = Type.Title)
                    Note("Prüfe die Schreibweise oder ergänze den Ort, zum Beispiel Torstraße 1, Berlin.")
                }
            } else {
                Message { Note(if (state.places.size == 1) "1 Treffer" else "${state.places.size} Treffer", Modifier.announced()) }
                state.places.forEachIndexed { i, place ->
                    Hit(place.name, listOfNotNull(place.detail.ifEmpty { null }, wayNote(place, end)), Node.RING, if (i == state.places.lastIndex) Segment.NONE else Segment.THIN) { choose(place) }
                }
                LineRow(Segment.NONE) { Note("Ortsdaten: © OpenStreetMap-Mitwirkende", Modifier.padding(vertical = Space.L)) }
            }
        }
        if (state !is SearchState.Found || state.places.isEmpty()) LineRow(Segment.THIN, Modifier.weight(1f))
    }
}

private val INPUT_PROBLEMS = setOf(SearchProblem.BAD_COORDINATES, SearchProblem.TOO_SHORT)

@Composable
private fun Message(content: @Composable () -> Unit) = LineRow(Segment.THIN) {
    Column(Modifier.padding(top = Space.L, bottom = Space.S)) { content() }
}

@Composable
private fun Hit(name: String, notes: List<String>, node: Node, below: Segment, onChoose: () -> Unit) = Box(
    Modifier.fillMaxWidth().line(Segment.THIN, below, node)
        .padding(start = CONTENT_START - Space.S, end = CONTENT_END - Space.S),
) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = Touch.Main + 8.dp).press(RoundedCornerShape(Radius.Control), onClick = onChoose).padding(Space.S),
        contentAlignment = Alignment.CenterStart,
    ) {
        Column {
            Strong(name)
            notes.forEach { Note(it) }
        }
    }
}
