package de.wegweiser.app.planning

import android.content.res.Resources
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.doOnLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import der.wegweiser.georouter.contracts.Coordinate
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource

/**
 * D5: echte Tile-Karte (MapLibre + OpenStreetMap-Raster-Tiles) mit Routen-Polyline.
 * [position] ist der letzte echte GPS-Fix; null zeigt keinen Punkt.
 */
@Composable
fun RouteTileMap(points: List<Coordinate>, modifier: Modifier = Modifier, position: Coordinate? = null) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context)
    }
    val mapRef = remember { arrayOfNulls<MapLibreMap>(1) }
    val shownPoints = remember { arrayOf(points) }
    val latestPosition = remember { arrayOf(position) }
    latestPosition[0] = position

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDestroy()
        }
    }

    Column(modifier = modifier) {
        AndroidView(
            factory = {
                mapView.apply {
                    getMapAsync { map ->
                        mapRef[0] = map
                        map.setStyle(Style.Builder().fromJson(routeStyleJson(shownPoints[0]))) { style ->
                            // Während des Ladens eingetroffene Route und Position nachziehen.
                            style.getSourceAs<GeoJsonSource>("route")?.setGeoJson(lineGeoJson(shownPoints[0]))
                            style.getSourceAs<GeoJsonSource>("position")?.setGeoJson(positionGeoJson(latestPosition[0]))
                        }
                        // Die Einpassung braucht die echte Kartengröße, also erst nach dem Layout.
                        doOnLayout { fitCamera(map, shownPoints[0]) }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().height(280.dp),
            update = {
                // Nur bei neuer Geometrie (z. B. Rejoin) neu einpassen; sonst bleibt der Ausschnitt des Nutzers.
                val geometryChanged = shownPoints[0] != points
                shownPoints[0] = points
                val map = mapRef[0] ?: return@AndroidView
                map.style?.getSourceAs<GeoJsonSource>("position")?.setGeoJson(positionGeoJson(position))
                if (geometryChanged) {
                    map.style?.getSourceAs<GeoJsonSource>("route")?.setGeoJson(lineGeoJson(points))
                    fitCamera(map, points)
                }
            },
        )
        Text(
            "© OpenStreetMap contributors",
            color = Color(0xFF9AA7A1),
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
}

/** Raster-Style: OSM-Kacheln + Routen-Linie; Attribution gemäß OSM-Nutzungsbedingungen. */
private fun routeStyleJson(points: List<Coordinate>): String =
    """{"version":8,"sources":{"osm":{"type":"raster","tiles":["https://a.tile.openstreetmap.org/{z}/{x}/{y}.png","https://b.tile.openstreetmap.org/{z}/{x}/{y}.png","https://c.tile.openstreetmap.org/{z}/{x}/{y}.png"],"tileSize":256,"attribution":"© OpenStreetMap contributors"},"route":{"type":"geojson","data":${lineGeoJson(points)}},"position":{"type":"geojson","data":${positionGeoJson(null)}}},"layers":[{"id":"osm","type":"raster","source":"osm"},{"id":"route","type":"line","source":"route","layout":{"line-cap":"round","line-join":"round"},"paint":{"line-color":"#7CFFB2","line-width":4}},{"id":"position","type":"circle","source":"position","paint":{"circle-radius":8,"circle-color":"#1E88E5","circle-stroke-width":3,"circle-stroke-color":"#FFFFFF"}}]}"""

private fun lineGeoJson(points: List<Coordinate>): String {
    val coords = if (points.size >= 2) {
        points.joinToString(",") { "[${it.lng},${it.lat}]" }
    } else {
        val p = points.firstOrNull() ?: Coordinate(0.0, 0.0)
        "[${p.lng},${p.lat}]"
    }
    return """{"type":"LineString","coordinates":[$coords]}"""
}

/** Standortpunkt als GeoJSON; ohne Fix eine leere Sammlung statt einer erfundenen Position. */
internal fun positionGeoJson(position: Coordinate?): String {
    val features = position?.let {
        """{"type":"Feature","properties":{},"geometry":{"type":"Point","coordinates":[${it.lng},${it.lat}]}}"""
    }.orEmpty()
    return """{"type":"FeatureCollection","features":[$features]}"""
}

/** Passt die ganze Route mit Rand in die tatsächliche Kartengröße ein. */
private fun fitCamera(map: MapLibreMap, points: List<Coordinate>) {
    val first = points.firstOrNull() ?: return
    if (points.all { it == first }) {
        map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(first.lat, first.lng), SINGLE_POINT_ZOOM))
        return
    }
    val bounds = LatLngBounds.Builder().includes(points.map { LatLng(it.lat, it.lng) }).build()
    val paddingPx = (MAP_PADDING_DP * Resources.getSystem().displayMetrics.density).toInt()
    map.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, paddingPx))
}

private const val MAP_PADDING_DP = 24
private const val SINGLE_POINT_ZOOM = 16.0
