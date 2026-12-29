package de.wegweiser.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Zentrale Laufzeit-Konfiguration (keine verstreuten Hardcodes für die Server-URL). */
object AppConfig {
    /** Dev-Default für den Emulator; auf echtem Gerät in den Einstellungen überschreiben. */
    const val DEFAULT_BASE_URL = "http://10.0.2.2:8080"

    /** Basis-URL des Wegweiser-Servers (Emulator: 10.0.2.2, Gerät: eigene HTTPS-URL). */
    var baseUrl: String by mutableStateOf(DEFAULT_BASE_URL)
}