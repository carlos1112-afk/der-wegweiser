package de.wegweiser.core.ui

import kotlin.math.pow

enum class HudProfile { beeline, cockpit }

data class HudTokens(
    val profile: HudProfile,
    val background: Long,
    val foreground: Long,
    val minTapDp: Int,
)

enum class RideHudState { idle, waiting_for_fix, navigating }

object HudProfiles {
    fun tokens(profile: HudProfile): HudTokens = when (profile) {
        HudProfile.beeline -> HudTokens(profile, 0xFF000000, 0xFFEAF3EE, 56)
        HudProfile.cockpit -> HudTokens(profile, 0xFF05090F, 0xFFEAF3EE, 56)
    }

    /** Relative luminance contrast, sRGB 0xAARRGGBB. Floor is 7:1 for sunlight/handlebar. */
    fun contrastRatio(background: Long, foreground: Long): Double {
        val l1 = luminance(foreground)
        val l2 = luminance(background)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    fun accepts(tokens: HudTokens): Boolean =
        tokens.minTapDp >= 48 && contrastRatio(tokens.background, tokens.foreground) >= 7.0

    /** Never show navigating without a fix. A placeholder map is not a ride state. */
    fun rideState(hasFix: Boolean, rideStarted: Boolean): RideHudState = when {
        !rideStarted -> RideHudState.idle
        !hasFix -> RideHudState.waiting_for_fix
        else -> RideHudState.navigating
    }

    private fun luminance(argb: Long): Double {
        fun channel(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        val r = channel(((argb shr 16) and 0xFF).toInt())
        val g = channel(((argb shr 8) and 0xFF).toInt())
        val b = channel((argb and 0xFF).toInt())
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }
}
