package de.wegweiser.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import der.wegweiser.georouter.contracts.ManeuverAction

/** Eigene Symbole im 24er-Raster. Farbe kommt vom Aufrufer (Icon tint). */
object WegweiserIcons {
    val Straight = line("Straight", "M12 21V4 M6 10l6-6 6 6", MANEUVER)
    val TurnLeft = line("TurnLeft", "M18 21v-8a4 4 0 0 0-4-4H4 M9 4L4 9l5 5", MANEUVER)
    val TurnRight = line("TurnRight", "M6 21v-8a4 4 0 0 1 4-4h10 M15 4l5 5-5 5", MANEUVER)
    val SlightLeft = line("SlightLeft", "M15 21v-7L6 5 M6 12V5h7", MANEUVER)
    val SlightRight = line("SlightRight", "M9 21v-7l9-9 M11 5h7v7", MANEUVER)
    val Roundabout = line("Roundabout", "M12 22v-5 M12 17a5 5 0 1 1 5-5 M14 9.5l3 2.5 3-2.5", MANEUVER)
    val Arrive = line("Arrive", "M6 22V3 M6 4h13l-3 4.5 3 4.5H6", MANEUVER)

    val Start = line("Start", "M4 11l8-7 8 7 M6 9.5V20h12V9.5")
    val Plan = line("Plan", "M6 20a2 2 0 1 0 0-4 2 2 0 0 0 0 4z M18 8a2 2 0 1 0 0-4 2 2 0 0 0 0 4z M8 18h7a3 3 0 0 0 0-6H9a3 3 0 0 1 0-6h7")
    val Ride = line("Ride", "M12 3l8 18-8-4.5L4 21z")
    val RideRunning = solid("RideRunning", "M12 3l8 18-8-4.5L4 21z")
    val Archive = line("Archive", "M4 5h16v4H4z M6 9v10h12V9 M10 13h4")
    val Settings = line("Settings", "M4 7h9 M17 7h3 M15 9a2 2 0 1 0 0-4 2 2 0 0 0 0 4z M4 17h3 M11 17h9 M9 19a2 2 0 1 0 0-4 2 2 0 0 0 0 4z")
    val Back = line("Back", "M20 12H5 M11 6l-6 6 6 6")
    val Microphone = line("Microphone", "M12 15a3 3 0 0 0 3-3V6a3 3 0 0 0-6 0v6a3 3 0 0 0 3 3z M6 11.5a6 6 0 0 0 12 0 M12 17.5V21")
    val Bluetooth = line("Bluetooth", "M7 7.5l10 9-5 4.5V3l5 4.5-10 9")
    val Stop = line("Stop", "M6 6h12v12H6z")
    val Follow = line("Follow", "M12 18a6 6 0 1 0 0-12 6 6 0 0 0 0 12z M12 2v4 M12 18v4 M2 12h4 M18 12h4")
    val Overview = line("Overview", "M4 9V4h5 M15 4h5v5 M20 15v5h-5 M9 20H4v-5")
    val Warning = line("Warning", "M12 4L2.5 20h19z M12 10v4.5 M12 17.2v.1")
    val Search = line("Search", "M10.5 17a6.5 6.5 0 1 0 0-13 6.5 6.5 0 0 0 0 13z M15.5 15.5L20.5 20.5")
    val Voice = line("Voice", "M4 9.5v5h3.5L13 19V5L7.5 9.5z M16 9a4.2 4.2 0 0 1 0 6 M18.5 6.5a7.8 7.8 0 0 1 0 11")
    val VoiceOff = line("VoiceOff", "M4 9.5v5h3.5L13 19V5L7.5 9.5z M16.5 9.5l5 5 M21.5 9.5l-5 5")
    val Swap = line("Swap", "M8 20V4 M4 8l4-4 4 4 M16 4v16 M12 16l4 4 4-4")
    val Clear = line("Clear", "M7 7l10 10 M17 7L7 17")

    fun maneuver(action: ManeuverAction): ImageVector = when (action) {
        ManeuverAction.STRAIGHT -> Straight
        ManeuverAction.TURN_LEFT -> TurnLeft
        ManeuverAction.TURN_RIGHT -> TurnRight
        ManeuverAction.SLIGHT_LEFT -> SlightLeft
        ManeuverAction.SLIGHT_RIGHT -> SlightRight
        ManeuverAction.ROUNDABOUT -> Roundabout
        ManeuverAction.ARRIVE -> Arrive
    }

    /** Kurzer deutscher Text, auch als Beschreibung für Screenreader. */
    fun maneuverLabel(action: ManeuverAction): String = when (action) {
        ManeuverAction.STRAIGHT -> "Geradeaus"
        ManeuverAction.TURN_LEFT -> "Links abbiegen"
        ManeuverAction.TURN_RIGHT -> "Rechts abbiegen"
        ManeuverAction.SLIGHT_LEFT -> "Leicht links"
        ManeuverAction.SLIGHT_RIGHT -> "Leicht rechts"
        ManeuverAction.ROUNDABOUT -> "Kreisverkehr"
        ManeuverAction.ARRIVE -> "Ziel"
    }

    private fun line(name: String, path: String, width: Float = REGULAR): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(path),
            pathFillType = PathFillType.NonZero,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()

    private fun solid(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(path),
            fill = SolidColor(Color.Black),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = REGULAR,
            strokeLineJoin = StrokeJoin.Round,
        ).build()

    private const val REGULAR = 2f
    private const val MANEUVER = 3f
}
