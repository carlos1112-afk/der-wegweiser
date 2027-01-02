package de.wegweiser.app.planning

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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import der.wegweiser.georouter.contracts.Coordinate
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import kotlin.math.ln
import kotlin.math.max

/** D5: echte Tile-Karte (MapLibre + OpenStreetMap-Raster-Tiles) mit Routen-Polyline. */
@Composable
fun RouteTileMap(points: List<Coordinate>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context)
    }
    val mapRef = remember { arrayOfNulls<MapLibreMap>(1) }
    val shownPoints = remember { arrayOf(points) }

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
                        map.setStyle(Style.Builder().fromJson(routeStyleJson(points)))
                        fitCamera(map, points)
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().height(280.dp),
            update = {
                val map = mapRef[0] ?: return@AndroidView
                val source = map.getStyle()?.getSourceAs<GeoJsonSource>("route") ?: return@AndroidView
                // Nur bei neuer Geometrie (z. B. Rejoin) neu einpassen; sonst bleibt der Ausschnitt des Nutzers.
                if (shownPoints[0] != points) {
                    shownPoints[0] = points
                    source.setGeoJson(lineGeoJson(points))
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
    """{"version":8,"sources":{"osm":{"type":"raster","tiles":["https://a.tile.openstreetmap.org/{z}/{x}/{y}.png","https://b.tile.openstreetmap.org/{z}/{x}/{y}.png","https://c.tile.openstreetmap.org/{z}/{x}/{y}.png"],"tileSize":256,"attribution":"© OpenStreetMap contributors"},"route":{"type":"geojson","data":${lineGeoJson(points)}}},"layers":[{"id":"osm","type":"raster","source":"osm"},{"id":"route","type":"line","source":"route","layout":{"line-cap":"round","line-join":"round"},"paint":{"line-color":"#7CFFB2","line-width":4}}]}"""

private fun lineGeoJson(points: List<Coordinate>): String {
    val coords = if (points.size >= 2) {
        points.joinToString(",") { "[${it.lng},${it.lat}]" }
    } else {
        val p = points.firstOrNull() ?: Coordinate(0.0, 0.0)
        "[${p.lng},${p.lat}]"
    }
    return """{"type":"LineString","coordinates":[$coords]}"""
}

/** Kamera auf Routen-Bounding-Box: Mitte + Zoom aus Längenbreite (keine erfundene feste Zoom-Stufe). */
private fun fitCamera(map: MapLibreMap, points: List<Coordinate>) {
    if (points.isEmpty()) return
    val minLat = points.minOf { it.lat }; val maxLat = points.maxOf { it.lat }
    val minLng = points.minOf { it.lng }; val maxLng = points.maxOf { it.lng }
    val center = LatLng((minLat + maxLat) / 2, (minLng + maxLng) / 2)
    val span = max(maxLat - minLat, maxLng - minLng).coerceAtLeast(1e-6)
    val zoom = (ln(360.0 / span) / ln(2.0) - 1).coerceIn(2.0, 18.0)
    map.moveCamera(CameraUpdateFactory.newLatLngZoom(center, zoom))
}