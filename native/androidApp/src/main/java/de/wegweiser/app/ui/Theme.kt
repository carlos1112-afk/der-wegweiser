package de.wegweiser.app.ui

import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import de.wegweiser.app.R

/** National Park (OFL): einer Wegweiser-Beschilderung nachempfunden, gebündelt statt nachgeladen. */
private val NationalPark = FontFamily(
    Font(R.font.national_park_regular, FontWeight.Normal),
    Font(R.font.national_park_bold, FontWeight.Bold),
)

private val BaseText = TextStyle(
    fontFamily = NationalPark, fontSize = Type.Body, lineHeight = 1.35.em, color = Palette.Paper,
    localeList = LocaleList("de"), lineBreak = LineBreak.Paragraph,
)

@Composable
fun WegweiserTheme(content: @Composable () -> Unit) {
    val base = Typography()
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Volt,
            onPrimary = Palette.Ink,
            background = Palette.Ink,
            onBackground = Palette.Paper,
            surface = Palette.Ink,
            onSurface = Palette.Paper,
            onSurfaceVariant = Palette.Muted,
            outline = Palette.Edge,
            error = Palette.Amber,
        ),
        typography = Typography(
            bodyLarge = base.bodyLarge.copy(fontFamily = NationalPark, fontSize = Type.Body),
            bodySmall = base.bodySmall.copy(fontFamily = NationalPark, fontSize = Type.Note),
        ),
    ) {
        CompositionLocalProvider(
            LocalTextStyle provides BaseText,
            LocalTextSelectionColors provides TextSelectionColors(Palette.Volt, Palette.Volt.copy(alpha = 0.3f)),
            content = content,
        )
    }
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier, size: TextUnit = Type.Title, color: Color = Palette.Paper) =
    Strong(text, modifier.semantics { heading() }, size, color)

@Composable
fun Strong(text: String, modifier: Modifier = Modifier, size: TextUnit = Type.Body, color: Color = Palette.Paper, maxLines: Int = Int.MAX_VALUE) =
    Text(
        text, modifier, color = color, fontSize = size, fontWeight = FontWeight.Bold, lineHeight = 1.18.em, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        style = LocalTextStyle.current.copy(hyphens = hyphensFor(text, size)),
    )

/** Platz neben der Linie; im Querformat teilen sich zwei Spalten die Breite. */
@Composable
private fun textRoom(): Dp = if (isCompactHeight()) 192.dp else LocalConfiguration.current.screenWidthDp.dp - CONTENT_START - CONTENT_END

/** Getrennt wird nur, wenn ein Wort sonst breiter als sein Platz [room] wäre und mitten im Wort abbräche. */
@Composable
internal fun hyphensFor(text: String, size: TextUnit, room: Dp = textRoom()): Hyphens {
    val letter = with(LocalDensity.current) { size.toDp() } * LETTER_WIDTH
    return if (longestWord(text) * letter.value > room.value) Hyphens.Auto else Hyphens.None
}

internal fun longestWord(text: String): Int = text.split(' ', '-').maxOf { it.length }

/** Großzügige mittlere Buchstabenbreite der National Park im Verhältnis zur Schriftgröße. */
private const val LETTER_WIDTH = 0.54f

@Composable
fun Body(text: String, modifier: Modifier = Modifier, color: Color = Palette.Paper, hyphens: Hyphens = hyphensFor(text, Type.Body)) =
    Text(text, modifier, color = color, style = LocalTextStyle.current.copy(hyphens = hyphens))

@Composable
fun Note(text: String, modifier: Modifier = Modifier, color: Color = Palette.Muted, maxLines: Int = Int.MAX_VALUE) =
    Text(text, modifier, color = color, fontSize = Type.Note, lineHeight = 1.3.em, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
