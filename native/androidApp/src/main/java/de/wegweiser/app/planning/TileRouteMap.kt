package de.wegweiser.app.planning

import android.animation.ValueAnimator
import android.content.res.Resources
import android.graphics.Bitmap
import android.util.DisplayMetrics
import android.view.Gravity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.doOnLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import de.wegweiser.app.ui.CONTENT_END
import de.wegweiser.app.ui.IconAction
import de.wegweiser.app.ui.OutlineAction
import de.wegweiser.app.ui.Palette
import de.wegweiser.app.ui.Radius
import de.wegweiser.app.ui.Space
import de.wegweiser.app.ui.Touch
import de.wegweiser.app.ui.WegweiserIcons
import de.wegweiser.app.ui.Weight
import de.wegweiser.app.ui.isCompactHeight
import de.wegweiser.app.ui.milestone
import de.wegweiser.app.ui.rider
import der.wegweiser.georouter.contracts.Coordinate
import kotlin.math.roundToInt
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.gestures.MoveGestureDetector
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource

/**
 * D5: echte Tile-Karte (MapLibre + OpenStreetMap-Raster-Tiles) mit Routen-Polyline.
 * [position] ist der letzte echte GPS-Fix; null zeigt keinen Punkt.
 * [riddenM] ist die auf [points] schon zurückgelegte Strecke; sie wird dünn wie hinter dem Fahrerpfeil.
 * [connector] ist ein gefundener, noch nicht übernommener Weg zurück (gestrichelt).
 * [showGoal] setzt den Zielstein ans Ende; eine gefahrene Strecke endet nicht unbedingt am Ziel.
 * Mit [follow] läuft der Ausschnitt dem Standort nach, bis der Nutzer die Karte verschiebt.
 */
@Composable
fun RouteTileMap(
    points: List<Coordinate>,
    modifier: Modifier = Modifier,
    position: Coordinate? = null,
    follow: Boolean = false,
    connector: List<Coordinate> = emptyList(),
    riddenM: Double = 0.0,
    showGoal: Boolean = true,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember {
        MapLibre.getInstance(context)
        // Dunkel schon beim Laden: Die helle Vorgabe der Bibliothek würde nachts blenden.
        MapView(context, MapLibreMapOptions.createFromAttributes(context).foregroundLoadColor(MAP_GROUND.toArgb()))
    }
    val mapRef = remember { arrayOfNulls<MapLibreMap>(1) }
    val shownPoints = remember { arrayOf(points) }
    val latestPosition = remember { arrayOf(position) }
    latestPosition[0] = position
    val courses = remember { CourseTracker() }
    val course = remember(position) { courses.update(position) }
    val ridden = remember(points, riddenM) { riddenPart(points, riddenM) }
    val latest = remember { arrayOf<() -> Unit>({}) }
    val images = remember(density) { mapImages(density) }
    var mode by rememberSaveable { mutableStateOf(if (follow) MapMode.FOLLOW else MapMode.OVERVIEW) }
    val camera = remember { MapCameraController() }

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

    Box(modifier.clipToBounds()) {
        AndroidView(
            factory = {
                mapView.apply {
                    getMapAsync { map ->
                        mapRef[0] = map
                        map.uiSettings.apply {
                            // Die Herkunft der Karte steht als eigener, lesbarer Text darunter.
                            isLogoEnabled = false
                            isAttributionEnabled = false
                            compassGravity = Gravity.TOP or Gravity.START
                        }
                        val style = Style.Builder().fromJson(routeStyleJson(shownPoints[0], showGoal))
                        images.forEach { (name, image) -> style.withImage(name, image) }
                        // Während des Ladens eingetroffene Route und Position nachziehen.
                        map.setStyle(style) { latest[0]() }
                        // Die Einpassung braucht die echte Kartengröße, also erst nach dem Layout.
                        doOnLayout { applyCamera(map, camera.next(mode, shownPoints[0], latestPosition[0]), shownPoints[0], latestPosition[0]) }
                        // Ansage und Knöpfe ändern die Kartenhöhe; die Übersicht muss danach neu eingepasst werden.
                        addOnLayoutChangeListener { _, l, t, r, b, ol, ot, oR, ob ->
                            val resized = r - l != oR - ol || b - t != ob - ot
                            val showsRoute = mode == MapMode.OVERVIEW || (mode == MapMode.FOLLOW && !camera.centered)
                            if (resized && showsRoute) post { fitCamera(map, shownPoints[0]) }
                        }
                        map.addOnMoveListener(object : MapLibreMap.OnMoveListener {
                            override fun onMoveBegin(detector: MoveGestureDetector) {
                                mode = MapMode.FREE
                            }

                            override fun onMove(detector: MoveGestureDetector) = Unit

                            override fun onMoveEnd(detector: MoveGestureDetector) = Unit
                        })
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
            update = {
                val currentMode = mode
                val geometryChanged = shownPoints[0] != points
                shownPoints[0] = points
                val sync = { all: Boolean ->
                    mapRef[0]?.style?.run {
                        getSourceAs<GeoJsonSource>("position")?.setGeoJson(positionGeoJson(position, course))
                        getSourceAs<GeoJsonSource>("connector")?.setGeoJson(connectorGeoJson(connector))
                        getSourceAs<GeoJsonSource>("ridden")?.setGeoJson(connectorGeoJson(ridden))
                        if (all) {
                            getSourceAs<GeoJsonSource>("route")?.setGeoJson(lineGeoJson(points))
                            getSourceAs<GeoJsonSource>("goal")?.setGeoJson(positionGeoJson(points.lastOrNull().takeIf { showGoal }))
                        }
                    }
                    Unit
                }
                latest[0] = { sync(true) }
                val map = mapRef[0] ?: return@AndroidView
                sync(geometryChanged)
                applyCamera(map, camera.next(currentMode, points, position), points, position)
            },
        )
        Text(
            "© OpenStreetMap contributors",
            modifier = Modifier.align(Alignment.BottomStart).background(Palette.Ink).padding(horizontal = 6.dp, vertical = 2.dp),
            color = Palette.Muted,
            // Wächst mit, verdeckt aber bei sehr großer Schrift nicht die Karte.
            fontSize = 12.sp * (density.fontScale.coerceAtMost(1.3f) / density.fontScale),
            lineHeight = 1.25.em,
        )
        if (follow && position != null) {
            val following = mode == MapMode.FOLLOW
            val label = if (following) "Ganze Route" else "Standort folgen"
            val icon = if (following) WegweiserIcons.Overview else WegweiserIcons.Follow
            val switch = { mode = if (following) MapMode.OVERVIEW else MapMode.FOLLOW }
            val corner = Modifier.align(Alignment.TopEnd).padding(top = Space.M, end = CONTENT_END)
            // Beim Folgen nur das Symbol: Mit Text läge der Knopf auf der Strecke vor dem Fahrer.
            if (following || density.fontScale > 1.3f || isCompactHeight()) {
                val shape = RoundedCornerShape(Radius.Control)
                IconAction(icon, label, switch, corner.background(Palette.Ink, shape).border(Weight.Frame, Palette.Edge, shape), size = Touch.Ride)
            } else {
                OutlineAction(label, switch, corner, icon = icon, background = Palette.Ink, minHeight = Touch.Ride)
            }
        }
    }
}

/**
 * Raster-Style: OSM-Kacheln + Routen-Linie; Attribution gemäß OSM-Nutzungsbedingungen.
 *
 * Die Kacheln sind in der Helligkeit umgekehrt (brightness-min > max), damit die Karte nachts nicht blendet: Straßen
 * werden fast schwarz, ihre Namen weiß. Erst [MapTone.CONTRAST] hebt Häuser und Flächen davon ab.
 *
 * Beim Fahren ([NEAR_ZOOM] und näher) erscheint jede Kachel doppelt so groß: Straßennamen sind auf einen Blick lesbar,
 * und es gibt weniger Symbole. Die Übersicht behält die feinen Kacheln, sonst fehlten dort die Ortsnamen.
 * Sie bleibt unter den großen Kacheln liegen: Ohne sie wäre die Karte beim Hineinzoomen dunkel, bis diese geladen sind.
 */
internal fun routeStyleJson(points: List<Coordinate>, showGoal: Boolean = true): String {
    val goal = points.lastOrNull().takeIf { showGoal }
    val sources = listOf(
        """"osm":${tileSourceJson(256, NEAR_ZOOM + 1)}""",
        """"osm-near":${tileSourceJson(512, 19)}""",
        """"route":{"type":"geojson","data":${lineGeoJson(points)}}""",
        """"ridden":{"type":"geojson","data":${connectorGeoJson(emptyList())}}""",
        """"connector":{"type":"geojson","data":${connectorGeoJson(emptyList())}}""",
        """"goal":{"type":"geojson","data":${positionGeoJson(goal)}}""",
        """"position":{"type":"geojson","data":${positionGeoJson(null)}}""",
    )
    val tone = """"paint":{"raster-hue-rotate":180,"raster-saturation":${MapTone.SATURATION},"raster-contrast":${MapTone.CONTRAST},"raster-brightness-min":${MapTone.AT_BLACK},"raster-brightness-max":${MapTone.AT_WHITE},"raster-fade-duration":150}"""
    val layers = listOf(
        """{"id":"ground","type":"background","paint":{"background-color":"$MAP_GROUND_HEX"}}""",
        """{"id":"osm","type":"raster","source":"osm",$tone}""",
        """{"id":"osm-near","type":"raster","source":"osm-near","minzoom":$NEAR_ZOOM,$tone}""",
        lineLayer("route-edge", "route", "#05090F", 15),
        lineLayer("route", "route", "#C8F135", 8),
        lineLayer("ridden-gap", "ridden", "#05090F", 10),
        lineLayer("ridden", "ridden", "#C8F135", 3),
        lineLayer("connector-edge", "connector", "#05090F", 15),
        lineLayer("connector", "connector", "#FFB020", 8, dashed = true),
        """{"id":"goal","type":"symbol","source":"goal","layout":{"icon-image":"$GOAL_IMAGE","icon-anchor":"bottom","icon-allow-overlap":true,"icon-ignore-placement":true}}""",
        """{"id":"position","type":"symbol","source":"position","layout":{"icon-image":["case",["has","course"],"$RIDER_IMAGE","$STILL_IMAGE"],"icon-rotate":["coalesce",["get","course"],0],"icon-rotation-alignment":"map","icon-allow-overlap":true,"icon-ignore-placement":true}}""",
    )
    return """{"version":8,"sources":{${sources.joinToString(",")}},"layers":[${layers.joinToString(",")}]}"""
}

/** OSM bietet Kacheln bis Stufe 19; ohne Grenze fragte die App beim Hineinzoomen nach Kacheln, die es nicht gibt. */
private fun tileSourceJson(size: Int, maxZoom: Int): String {
    val urls = listOf("a", "b", "c").joinToString(",") { """"https://$it.tile.openstreetmap.org/{z}/{x}/{y}.png"""" }
    return """{"type":"raster","tiles":[$urls],"tileSize":$size,"maxzoom":$maxZoom,"attribution":"© OpenStreetMap contributors"}"""
}

/** Umrechnung der Kachelfarben; die Abstände zwischen Straße, Haus und Name sichert MapToneTest. */
internal object MapTone {
    const val SATURATION = -0.45
    const val CONTRAST = 0.66
    const val AT_BLACK = 1.0
    const val AT_WHITE = 0.51
}

/** Darunter zeichnet OSM in großen Kacheln noch kaum Straßennamen; muss unter [FOLLOW_ZOOM] liegen. */
internal const val NEAR_ZOOM = 16

private const val GOAL_IMAGE = "ziel"
private const val RIDER_IMAGE = "fahrer"
private const val STILL_IMAGE = "fahrer-ohne-richtung"

/** Dieselben Zeichen wie auf der Linie: Meilenstein = Ziel, Pfeilspitze = du, Scheibe = du, Richtung unbekannt. */
private fun mapImages(density: Density): Map<String, Bitmap> = mapOf(
    GOAL_IMAGE to density.image(40.dp, 44.dp) { milestone(size.width / 2, 23.dp.toPx()) },
    RIDER_IMAGE to density.image(52.dp, 52.dp) { rider(size.width / 2, 27.dp.toPx(), 1f) },
    STILL_IMAGE to density.image(32.dp, 32.dp) {
        drawCircle(Palette.Ink, 15.dp.toPx())
        drawCircle(Palette.Paper, 10.dp.toPx())
    },
)

private fun Density.image(width: Dp, height: Dp, draw: DrawScope.() -> Unit): Bitmap {
    val image = ImageBitmap(width.roundToPx(), height.roundToPx())
    CanvasDrawScope().draw(this, LayoutDirection.Ltr, Canvas(image), Size(image.width.toFloat(), image.height.toFloat()), draw)
    return image.asAndroidBitmap().also { it.density = (density * DisplayMetrics.DENSITY_DEFAULT).roundToInt() }
}

/** Dunkle Kante unter jeder Linie: Volt allein wäre auf den hellen Kacheln kaum zu sehen. */
private fun lineLayer(id: String, source: String, color: String, width: Int, dashed: Boolean = false): String {
    val dash = if (dashed) ""","line-dasharray":[1.6,1]""" else ""
    val cap = if (dashed) "butt" else "round"
    return """{"id":"$id","type":"line","source":"$source","layout":{"line-cap":"$cap","line-join":"round"},"paint":{"line-color":"$color","line-width":$width$dash}}"""
}

/** Ohne gefundenen Weg eine leere Sammlung, keine Linie. */
internal fun connectorGeoJson(points: List<Coordinate>): String =
    if (points.size < 2) """{"type":"FeatureCollection","features":[]}""" else lineGeoJson(points)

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
internal fun positionGeoJson(position: Coordinate?, course: Double? = null): String {
    val properties = course?.let { """"course":$it""" }.orEmpty()
    val features = position?.let {
        """{"type":"Feature","properties":{$properties},"geometry":{"type":"Point","coordinates":[${it.lng},${it.lat}]}}"""
    }.orEmpty()
    return """{"type":"FeatureCollection","features":[$features]}"""
}

private fun applyCamera(map: MapLibreMap, action: CameraAction, points: List<Coordinate>, position: Coordinate?) {
    when (action) {
        CameraAction.NONE -> Unit
        CameraAction.FIT_ROUTE -> fitCamera(map, points)
        // Sofort springen: Ein Zoom-Übergang würde vom nächsten Fix unterbrochen und bliebe halb stehen.
        CameraAction.START_FOLLOW -> position?.let {
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(it.lat, it.lng), FOLLOW_ZOOM))
        }
        // Zoomstufe des Nutzers beibehalten, nur die Mitte nachführen.
        CameraAction.MOVE_ALONG -> position?.let {
            val target = CameraUpdateFactory.newLatLng(LatLng(it.lat, it.lng))
            if (ValueAnimator.areAnimatorsEnabled()) map.easeCamera(target, FOLLOW_ANIMATION_MS, false) else map.moveCamera(target)
        }
    }
}

/** Passt die ganze Route mit Rand in die tatsächliche Kartengröße ein. */
private fun fitCamera(map: MapLibreMap, points: List<Coordinate>) {
    val first = points.firstOrNull() ?: return
    if (points.all { it == first }) {
        map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(first.lat, first.lng), SINGLE_POINT_ZOOM))
        return
    }
    val bounds = LatLngBounds.Builder().includes(points.map { LatLng(it.lat, it.lng) }).build()
    val dp = Resources.getSystem().displayMetrics.density
    val side = (MAP_PADDING_DP * dp).toInt()
    // Oben liegen Knopf und Meilenstein, unten die Herkunftsangabe; auf flachen Karten geht die Route vor.
    val top = (MAP_TOP_DP * dp).coerceAtMost(map.height * 0.32f).toInt()
    val bottom = (MAP_BOTTOM_DP * dp).coerceAtMost(map.height * 0.16f).toInt()
    map.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, side, top, side, bottom))
}

private const val MAP_GROUND_HEX = "#0B1119"
private val MAP_GROUND = Color(0xFF0B1119)
private const val MAP_PADDING_DP = 32
private const val MAP_TOP_DP = 116
private const val MAP_BOTTOM_DP = 48
private const val SINGLE_POINT_ZOOM = 16.0
internal const val FOLLOW_ZOOM = 16.5
private const val FOLLOW_ANIMATION_MS = 800
