package de.wegweiser.app.ui

import android.text.InputType
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

/**
 * Eingabe auf einer Linie statt im Kasten, bündig mit dem übrigen Text. Beim Antippen ist der ganze Wert
 * markiert, denn fast immer wird er ersetzt; ein zweiter Tipp setzt den Cursor.
 */
@Composable
fun LineField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    invalid: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
    action: ImeAction = ImeAction.Done,
    onDone: (() -> Unit)? = null,
    clearable: Boolean = false,
    spokenLabel: String = label,
) {
    val interaction = remember { MutableInteractionSource() }
    val focus = LocalFocusManager.current
    val focused by interaction.collectIsFocusedAsState()
    var field by remember { mutableStateOf(TextFieldValue(value)) }
    val shown = if (field.text == value) field else TextFieldValue(value, TextRange(value.length))
    LaunchedEffect(focused) { field = TextFieldValue(value, if (focused) TextRange(0, value.length) else TextRange.Zero) }
    // Zuletzt gemeldeter oder von außen gesetzter Wert; das Feld selbst kann nach „Löschen“ noch den alten kennen.
    val known = remember { arrayOf(value) }
    known[0] = value
    val rule by animateColorAsState(
        when {
            invalid -> Palette.Amber
            focused -> Palette.Volt
            enabled -> Palette.Edge
            else -> Palette.Rule
        },
        Motion.quick(), label = "Feldlinie",
    )
    SignedNumbers(keyboard == KeyboardType.Decimal) {
        BasicTextField(
            value = shown,
            onValueChange = {
                val changed = it.text != known[0]
                known[0] = it.text
                field = it
                if (changed) onChange(it.text)
            },
            // Enter auf einer echten Tastatur erst beim Loslassen: Sonst löst das Loslassen noch das nächste Element aus.
            modifier = modifier.onPreviewKeyEvent { event ->
                if (event.key != Key.Enter && event.key != Key.NumPadEnter) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyUp) {
                    if (action == ImeAction.Next) focus.moveFocus(FocusDirection.Next) else { focus.clearFocus(); onDone?.invoke() }
                }
                true
            }.semantics { if (invalid) error("Ungültig") },
            enabled = enabled,
            singleLine = true,
            textStyle = LocalTextStyle.current.copy(
                fontSize = Type.Title, color = if (enabled) Palette.Paper else Palette.Muted,
                fontFeatureSettings = if (keyboard == KeyboardType.Decimal) "tnum" else null,
            ),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = action, autoCorrectEnabled = false),
            keyboardActions = if (onDone == null) KeyboardActions.Default else KeyboardActions(onDone = { defaultKeyboardAction(ImeAction.Done); onDone() }),
            interactionSource = interaction,
            cursorBrush = SolidColor(Palette.Volt),
        ) { input ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp).drawBehind {
                    val width = if (focused || invalid) 3.dp.toPx() else Weight.Hair.toPx()
                    val y = size.height - width / 2
                    drawLine(rule, Offset(0f, y), Offset(size.width, y), width)
                },
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(Modifier.weight(1f).padding(top = Space.XS, bottom = 6.dp)) {
                    // Am Label statt am Feld: Sonst liest TalkBack den Namen anstelle des Werts.
                    Note(label, Modifier.semantics { contentDescription = spokenLabel }, maxLines = 1)
                    Box { input() }
                }
                if (clearable && focused && value.isNotEmpty()) IconAction(WegweiserIcons.Clear, "$spokenLabel löschen", { onChange("") })
            }
        }
    }
}

/** Zahlentastaturen zeigen das Minus nur, wenn das Feld es ausdrücklich verlangt; Compose kennt dafür keine Option. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SignedNumbers(active: Boolean, content: @Composable () -> Unit) {
    InterceptPlatformTextInput(
        interceptor = { request, next ->
            val signed = if (!active) request else PlatformTextInputMethodRequest { attributes ->
                request.createInputConnection(attributes).also {
                    attributes.inputType = attributes.inputType or InputType.TYPE_NUMBER_FLAG_SIGNED
                }
            }
            next.startInputMethod(signed)
        },
        content = content,
    )
}
