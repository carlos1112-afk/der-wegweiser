package de.wegweiser.app.planning

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import de.wegweiser.app.device.AndroidLocationPort
import de.wegweiser.app.ui.Format
import de.wegweiser.core.device.LocationFix
import de.wegweiser.core.device.LocationUpdatesPort
import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.platform.HttpClient
import der.wegweiser.georouter.platform.HttpResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/** Ein Ende der Route: ein fester Ort oder der eigene Standort, der erst beim Berechnen bestimmt wird. */
internal sealed interface Spot

internal data object MyLocation : Spot {
    const val LABEL = "Mein Standort"
}

/** Gemessener Standort. [place] liegt wie bei gefundenen Orten auf dem nächsten Weg, falls dieser weiter weg ist. */
internal data class Position(val place: Place, val accuracyM: Double, val atMs: Long)

internal enum class LocationProblem { NOT_ALLOWED, NOT_ALLOWED_TO_RIDE, OFF, NO_SIGNAL, INACCURATE }

internal sealed interface Located {
    data class At(val position: Position) : Located
    data class Failed(val problem: LocationProblem) : Located
}

/** Bestimmt den Standort einmal. Der Aufrufer hat die Berechtigung schon eingeholt. */
internal suspend fun locateMe(context: Context, http: HttpClient, baseUrl: String): Located {
    if (!isLocationOn(context)) return Located.Failed(LocationProblem.OFF)
    return when (val found = bestFix(AndroidLocationPort(context).fixes())) {
        is Located.Failed -> found
        is Located.At -> Located.At(found.position.copy(place = onNearestWay(http, baseUrl, found.position.place)))
    }
}

private fun LocationUpdatesPort.fixes(): Flow<LocationFix> = callbackFlow {
    val updates = requestUpdates { trySend(it) }
    awaitClose { updates.close() }
}

/**
 * Nimmt den ersten genauen Standort; kommt in [waitMs] keiner, den genauesten brauchbaren. Ein grober Standort
 * (etwa nur aus dem Funknetz) wird nie als Start ausgegeben.
 */
internal suspend fun bestFix(fixes: Flow<LocationFix>, waitMs: Long = LOCATE_MS): Located {
    var best: Position? = null
    withTimeoutOrNull(waitMs) {
        fixes.firstOrNull { fix ->
            val accuracy = fix.accuracyMeters.value?.takeIf { it.isFinite() && it >= 0.0 } ?: return@firstOrNull false
            if (accuracy <= (best?.accuracyM ?: accuracy)) {
                best = Position(Place(MyLocation.LABEL, "", fix.point.lat, fix.point.lon), accuracy, fix.timestampEpochMs)
            }
            accuracy <= GOOD_M
        }
    }
    val found = best ?: return Located.Failed(LocationProblem.NO_SIGNAL)
    return if (found.accuracyM <= USABLE_M) Located.At(found) else Located.Failed(LocationProblem.INACCURATE)
}

/** Nur eine Hilfe: Ohne brauchbare Antwort bleibt der Standort, wo er ist. Er steht im Body, denn Adressen landen in Logs. */
private suspend fun onNearestWay(http: HttpClient, baseUrl: String, here: Place): Place = try {
    withTimeoutOrNull(WAY_MS) { wayAnswer(http.postJson(baseUrl.trimEnd('/') + "/v1/ways/nearest", """{"lat":${here.lat},"lon":${here.lon}}"""), here) } ?: here
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    here
}

internal fun wayAnswer(response: HttpResponse, here: Place): Place {
    val root = runCatching { RoutingJson.parseToJsonElement(response.body) as? JsonObject }.getOrNull()
    val way = root?.get("way") as? JsonObject
    if (!response.isSuccessful || root.primitive("ok")?.booleanOrNull != true) return here
    val distance = way.primitive("wayDistanceM")?.intOrNull?.takeIf { it > 0 } ?: return here
    val lat = way.primitive("lat")?.doubleOrNull?.takeIf { it in -MAX_LAT..MAX_LAT } ?: return here
    val lon = way.primitive("lon")?.doubleOrNull?.takeIf { it in -MAX_LON..MAX_LON } ?: return here
    return here.copy(lat = lat, lon = lon, wayDistanceM = distance)
}

/** Von wann und wie genau: Wer inzwischen weitergefahren ist, sieht, dass der Standort älter ist. */
internal fun positionNote(position: Position?, nowMs: Long = System.currentTimeMillis()): String = position?.let {
    val day = Format.day(it.atMs, nowMs).takeIf { day -> day != Format.day(nowMs, nowMs) }
    "${day?.plus(",") ?: "Stand"} ${Format.time(it.atMs)} Uhr, auf ${Format.distance(it.accuracyM.coerceAtLeast(1.0))} genau"
} ?: "Wird beim Berechnen bestimmt"

/** true, wenn der Grund der Meldung inzwischen weg ist, etwa nach einem Besuch in den Einstellungen. */
internal fun isSolved(problem: LocationProblem, context: Context): Boolean = when (problem) {
    LocationProblem.NOT_ALLOWED, LocationProblem.NOT_ALLOWED_TO_RIDE ->
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    LocationProblem.OFF -> isLocationOn(context)
    LocationProblem.NO_SIGNAL, LocationProblem.INACCURATE -> false
}

private fun isLocationOn(context: Context): Boolean =
    context.getSystemService(LocationManager::class.java)?.let(LocationManagerCompat::isLocationEnabled) == true

/** Überschrift und Hilfe; [end] ist das Ende der Route, das der Standort sein sollte. */
internal fun problemText(problem: LocationProblem, end: RouteEnd): Pair<String, String> {
    val other = if (end == RouteEnd.GOAL) "suche das Ziel" else "suche den Start"
    return when (problem) {
        LocationProblem.NOT_ALLOWED -> "Standort nicht erlaubt" to "Erlaube den genauen Standort oder $other."
        LocationProblem.NOT_ALLOWED_TO_RIDE -> "Standort nicht erlaubt" to "Zum Fahren ist der genaue Standort nötig."
        LocationProblem.OFF -> "Standort ist ausgeschaltet" to "Schalte ihn am Handy ein oder $other."
        LocationProblem.NO_SIGNAL -> "Standort nicht gefunden" to "Versuch es im Freien noch einmal oder $other."
        LocationProblem.INACCURATE -> "Standort zu ungenau" to "Versuch es im Freien noch einmal oder $other."
    }
}

private const val GOOD_M = 30.0
private const val USABLE_M = 100.0
private const val LOCATE_MS = 10_000L
private const val WAY_MS = 6_000L
