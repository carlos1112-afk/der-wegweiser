package de.wegweiser.app.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Farben der „Linie“. Text auf Ink und Schwarz liegt überall bei mindestens 7:1. */
object Palette {
    val Ink = Color(0xFF05090F)
    val Black = Color(0xFF000000)
    val Paper = Color(0xFFEAF3EE)
    val Muted = Color(0xFFA3B5C5)
    val Volt = Color(0xFFC8F135)
    val Amber = Color(0xFFFFB020)

    /** Nur für Linien und Rahmen, nicht für Text. */
    val Edge = Color(0xFF6F8498)
    val Rule = Color(0xFF2A3B4E)
}

/** Die Linie läuft in fester Spur; Inhalt beginnt rechts daneben. */
val LINE_X = 45.dp
val CONTENT_START = 76.dp
val CONTENT_END = 20.dp

/** Erster Knoten unter dem Seitennamen: auf jeder Seite gleich hoch, damit er beim Wechsel nicht springt. */
val FIRST_NODE_Y = 44.dp

/** Breiter wird eine Seite nicht, sonst reißt im Querformat der Zusammenhang zwischen Linie und rechtem Rand. */
val PAGE_WIDTH = 600.dp

/** Abstände im 4er-Raster. */
object Space {
    val XS = 4.dp
    val S = 8.dp
    val M = 12.dp
    val L = 16.dp
    val XL = 24.dp
    val XXL = 32.dp
}

/** Schriftgrößen: Leiste, Nebentext, Text, Titel, Seitenname, Aussage, Aussage in der reinen Pfeilansicht. */
object Type {
    val Label = 14.sp
    val Note = 16.sp
    val Body = 18.sp
    val Title = 22.sp
    val Page = 26.sp
    val Statement = 30.sp
    val StatementLarge = 38.sp
}

/** Messzahlen in dp: Sie sind schon so groß, dass sie nicht mit der Systemschrift wachsen müssen. */
object Digits {
    val Small = 36.dp
    val Fact = 72.dp
    val Aside = 56.dp
    val Turn = 84.dp
    val TurnLarge = 128.dp
}

/** Strichstärken der Linie und der Rahmen. */
object Weight {
    val Hair = 1.dp
    val Frame = 2.dp
    val Thin = 4.dp
    val Ridden = 6.dp
    val Dashed = 8.dp
    val Route = 10.dp
}

object Radius {
    /** Ecken der Schilder und Symbole: passend zu den runden Enden der Schrift. */
    val Sign = 3.dp
    val Control = 8.dp
}

/** Mindestgrößen zum Tippen: im Stand, beim Fahren, Hauptaktion. */
object Touch {
    val Base = 48.dp
    val Ride = 56.dp
    val Main = 64.dp
}

/** Bewegung erklärt einen Wechsel, sie hält nichts auf. Bei abgeschalteten Animationen springt alles ans Ende. */
object Motion {
    private val ease = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** Loslassen, Farbwechsel. */
    fun <T> quick(): FiniteAnimationSpec<T> = tween(120, easing = ease)

    /** Inhalt und Linie in der Leiste. */
    fun <T> calm(): FiniteAnimationSpec<T> = tween(240, easing = ease)

    /** Die Linie zeichnet sich vom Start zum Ziel. */
    fun <T> draw(): FiniteAnimationSpec<T> = tween(700, easing = CubicBezierEasing(0.4f, 0f, 0.1f, 1f))
}
