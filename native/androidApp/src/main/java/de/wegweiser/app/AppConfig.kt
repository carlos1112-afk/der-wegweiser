package de.wegweiser.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.wegweiser.core.ui.HudProfile
import java.net.URI

/** Zentrale Laufzeit-Konfiguration (keine verstreuten Hardcodes für die Server-URL). */
object AppConfig {
    private const val EMULATOR_HOST = "10.0.2.2"
    private const val PREFS = "wegweiser_config"
    private const val KEY_BASE_URL = "base_url"
    private const val KEY_HUD_PROFILE = "hud_profile"
    private const val KEY_KEEP_RIDES = "keep_rides"
    private const val KEY_VOICE = "voice"

    /** Dev-Default für den Emulator; auf echtem Gerät in den Einstellungen überschreiben. */
    const val DEFAULT_BASE_URL = "http://$EMULATOR_HOST:8080"

    /** Basis-URL des Wegweiser-Servers (Emulator: 10.0.2.2, Gerät: eigene HTTPS-URL). */
    var baseUrl: String by mutableStateOf(DEFAULT_BASE_URL)
        private set

    /** Anzeige während der Fahrt; gilt für alle Screens und übersteht einen Neustart. */
    var hudProfile: HudProfile by mutableStateOf(HudProfile.cockpit)
        private set

    /** Beendete Fahrten im Archiv auf diesem Gerät behalten. */
    var keepRides: Boolean by mutableStateOf(true)
        private set

    /** Abbiegungen beim Fahren ansagen. */
    var voice: Boolean by mutableStateOf(true)
        private set

    fun load(context: Context) {
        keepRides = prefs(context).getBoolean(KEY_KEEP_RIDES, true)
        voice = prefs(context).getBoolean(KEY_VOICE, true)
        hudProfile = parseHudProfile(prefs(context).getString(KEY_HUD_PROFILE, null))
        val stored = prefs(context).getString(KEY_BASE_URL, null)
        baseUrl = stored?.let(::normalizeBaseUrl) ?: DEFAULT_BASE_URL
    }

    /** Speichert eine gültige Adresse dauerhaft; false lässt die bisherige unverändert. */
    fun saveBaseUrl(context: Context, input: String): Boolean {
        val normalized = normalizeBaseUrl(input) ?: return false
        prefs(context).edit().putString(KEY_BASE_URL, normalized).apply()
        baseUrl = normalized
        return true
    }

    fun saveHudProfile(context: Context, profile: HudProfile) {
        prefs(context).edit().putString(KEY_HUD_PROFILE, profile.name).apply()
        hudProfile = profile
    }

    fun saveKeepRides(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_KEEP_RIDES, on).apply()
        keepRides = on
    }

    fun saveVoice(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_VOICE, on).apply()
        voice = on
    }

    /** Unbekannte oder fehlende Werte fallen auf die Kartenansicht zurück. */
    internal fun parseHudProfile(stored: String?): HudProfile =
        HudProfile.entries.firstOrNull { it.name == stored } ?: HudProfile.cockpit

    /**
     * HTTPS überall; HTTP nur zum Emulator-Host, passend zu network_security_config.xml.
     * null = ungültig.
     */
    fun normalizeBaseUrl(input: String): String? {
        val trimmed = input.trim().trimEnd('/')
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val host = uri.host ?: return null
        val schemeOk = when (uri.scheme?.lowercase()) {
            "https" -> true
            "http" -> host == EMULATOR_HOST
            else -> false
        }
        val clean = uri.userInfo == null && uri.query == null && uri.fragment == null
        return trimmed.takeIf { schemeOk && clean && (uri.port == -1 || uri.port in 1..65535) }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
