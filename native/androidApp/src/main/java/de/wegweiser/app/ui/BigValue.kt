package de.wegweiser.app.ui

import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.em
import androidx.core.content.res.ResourcesCompat
import de.wegweiser.app.R

/**
 * Große Messzahl mit halb so großer Einheit auf derselben Grundlinie. Das Maß endet genau an Ober- und
 * Unterkante der Ziffern und beginnt an deren sichtbarem linken Rand, damit Abstände stimmen, wie man sie
 * sieht. [live]: gleich breite Ziffern, damit laufende Entfernungen nicht zittern. Schrumpft nur aus Platznot.
 */
@Composable
fun BigValue(value: String, size: Dp, modifier: Modifier = Modifier, color: Color = Palette.Paper, live: Boolean = false) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val context = LocalContext.current
    val typeface = remember { ResourcesCompat.getFont(context, R.font.national_park_bold) }
    val base = LocalTextStyle.current
    val figures = if (live) "tnum" else "pnum"
    BoxWithConstraints(modifier.then(KnownHeight(size * CAP_HEIGHT)).semantics { text = AnnotatedString(value); contentDescription = Format.spoken(value) }) {
        val available = constraints.maxWidth.toFloat()
        val number = value.substringBeforeLast(' ', value)
        val unit = if (number == value) "" else value.substringAfterLast(' ')
        fun parts(px: Float) = with(density) {
            val style = base.copy(
                fontSize = px.toSp(), fontWeight = FontWeight.Bold, lineHeight = 1.em, letterSpacing = (-0.015).em,
                color = color, hyphens = Hyphens.None, fontFeatureSettings = figures,
            )
            BigParts(measurer, number, unit, style, px, bearing(typeface, if (live) "0" else number, px, figures))
        }
        val wanted = with(density) { size.toPx() }
        val parts = remember(value, size, color, live, available, density) {
            val full = parts(wanted)
            if (full.width > available) parts(wanted * available / full.width) else full
        }
        val box = with(density) { Modifier.size(parts.width.toDp(), (parts.px * CAP_HEIGHT).toDp()) }
        Spacer(
            box.drawBehind {
                val baseline = this.size.height
                drawText(parts.number, topLeft = Offset(-parts.bearing, baseline - parts.number.firstBaseline))
                parts.unit?.let { drawText(it, topLeft = Offset(parts.unitX, baseline - it.firstBaseline)) }
            },
        )
    }
}

/** Macht die Höhe vorab abfragbar; BoxWithConstraints kann das selbst nicht. */
private data class KnownHeight(val height: Dp) : LayoutModifier {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val content = measurable.measure(constraints)
        return layout(content.width, content.height) { content.place(0, 0) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) = height.roundToPx()
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) = height.roundToPx()
}

private class BigParts(measurer: TextMeasurer, number: String, unit: String, style: TextStyle, val px: Float, val bearing: Float) {
    val number = measurer.measure(number, style, softWrap = false, maxLines = 1)
    val unit = unit.takeIf { it.isNotEmpty() }?.let { measurer.measure(it, style.copy(fontSize = style.fontSize * 0.46f, letterSpacing = 0.em), softWrap = false, maxLines = 1) }
    val unitX = this.number.size.width - bearing + px * 0.07f
    val width = this.unit?.let { unitX + it.size.width } ?: (this.number.size.width - bearing)
}

/** Leerraum links im ersten Zeichen. */
private fun bearing(typeface: android.graphics.Typeface?, text: String, px: Float, figures: String): Float {
    val bounds = Rect()
    Paint().apply { this.typeface = typeface; textSize = px; fontFeatureSettings = "\"$figures\"" }.getTextBounds(text, 0, 1, bounds)
    return bounds.left.toFloat()
}

/** Ziffernhöhe der National Park im Verhältnis zur Schriftgröße. */
private const val CAP_HEIGHT = 0.7f
