package de.wegweiser.app

import android.Manifest
import android.os.Build

/** Welche Laufzeit-Berechtigungen angefragt werden und wann eine Anfrage als erteilt gilt. */
object PermissionPolicy {
    /** Wird mit angefragt, blockiert die Funktion bei Ablehnung aber nicht. */
    private val optional = setOf(
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.POST_NOTIFICATIONS,
    )

    /**
     * Android 12+ verlangt COARSE zusammen mit FINE. POST_NOTIFICATIONS gibt es erst ab Android 13;
     * ältere Versionen melden sie immer als abgelehnt.
     */
    fun navigation(sdkInt: Int = Build.VERSION.SDK_INT): Array<String> = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (sdkInt >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    /** Nur für den eigenen Standort beim Planen. */
    fun location(): Array<String> = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    /** Ein leeres Ergebnis bedeutet: Dialog abgebrochen, also nicht erteilt. */
    fun granted(result: Map<String, Boolean>): Boolean =
        result.isNotEmpty() && result.filterKeys { it !in optional }.values.all { it }
}
