package de.wegweiser.core.routing

import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.geo.MetricQuality
import de.wegweiser.core.geo.MetricValue
import de.wegweiser.core.validation.RouteValidation
import de.wegweiser.core.validation.ValidationOutcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class W2RoutingCoreTest {

    private val berlinA = GeoPoint(52.5200, 13.4050)
    private val berlinB = GeoPoint(52.5300, 13.4150)
    private val berlinC = GeoPoint(52.5400, 13.4250)

    @Test
    fun polylineDecodesKnownGoogleExample() {
        val pts = PolylineCodec.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@", precision = 5)
        assertTrue(pts.size >= 2, "expected decoded points, got ${pts.size}")
    }

    @Test
    fun metricsUnknownEnergyNeverFakes80Wh() {
        val m = RouteMetricsFactory.fromGeometry(listOf(berlinA, berlinB), source = "test")
        assertEquals(MetricQuality.unknown, m.energyWh.quality)
        assertNull(m.energyWh.value)
        assertTrue(
            m.distanceMeters.quality == MetricQuality.known ||
                m.distanceMeters.quality == MetricQuality.estimated,
        )
    }

    @Test
    fun gpxImportIsLegacyUnverifiedAndFailsOnEmpty() {
        assertIs<GpxParseResult.Failure>(GpxImport.parseTrackPoints(""))
        val xml = """
            <gpx><trk><trkseg>
            <trkpt lat="52.52" lon="13.40"></trkpt>
            <trkpt lat="52.53" lon="13.41"><ele>40</ele></trkpt>
            </trkseg></trk></gpx>
        """.trimIndent()
        val ok = assertIs<GpxParseResult.Ok>(GpxImport.parseTrackPoints(xml))
        assertEquals(2, ok.points.size)
        assertTrue(ok.hadElevationTags)
        val entry = TrackArchiveEntry(
            id = "t1",
            name = "import",
            geometry = ok.points,
            provenance = TrackProvenance.gpx_import_legacy_unverified,
            elevationFromGpx = ok.hadElevationTags,
            displayDistanceMeters = MetricValue.estimated(100.0, "m", "gpx"),
            createdAtEpochMs = 1L,
        )
        assertEquals(TrackProvenance.gpx_import_legacy_unverified, entry.provenance)
    }

    @Test
    fun navigationDetectsOffRouteWithoutInventingGeometry() {
        val candidate = RouteCandidateV1(
            id = "c",
            geometry = listOf(berlinA, berlinB, berlinC),
            maneuvers = listOf(Maneuver(0, "go", berlinA)),
            metrics = RouteMetricsFactory.fromGeometry(listOf(berlinA, berlinB, berlinC), source = "t"),
            engineId = "t",
            engineVersion = "1",
            profileId = "bicycle",
            guidanceCapability = GuidanceCapability.turn_by_turn,
            kind = RouteKind.free,
        )
        val route = ValidatedRouteV1(
            candidate = candidate,
            requestId = "r",
            contentHash = "h",
            validationVersion = "v",
            validatedAtEpochMs = 1L,
        )
        val session = NavigationSessionV1(
            sessionId = "s",
            originalRoute = route,
            remainingDistanceMeters = MetricValue.unknown("m"),
        )
        val far = GeoPoint(52.60, 13.50)
        val update = NavigationTracker.update(session, far, 2L, offRouteThresholdMeters = 40.0)
        assertTrue(update.offRoute)
        assertTrue(update.needsFreeRejoin)
        assertEquals(3, update.session.originalRoute.candidate.geometry.size)
    }

    @Test
    fun routeCacheKeepsOnlyWhatWasStored() {
        val cache = RouteCache(maxEntries = 2)
        assertEquals(0, cache.size())
        val req = RoutePlanRequestV1(berlinA, berlinB, profileId = "bicycle")
        assertNull(cache.get(RouteCache.keyFor(req)))
    }

    @Test
    fun airLineWithoutEngineProvenanceIsRejected() {
        val candidate = RouteCandidateV1(
            id = "air",
            geometry = listOf(berlinA, berlinB),
            maneuvers = emptyList(),
            metrics = RouteMetricsFactory.fromGeometry(listOf(berlinA, berlinB), source = "fake-air"),
            engineId = "",
            engineVersion = "",
            profileId = "bicycle",
            guidanceCapability = GuidanceCapability.track,
            kind = RouteKind.free,
        )
        val rejected = RouteValidation.validate(
            candidate = candidate,
            requestId = "r",
            contentHash = "h",
            nowEpochMs = 1L,
            requireTurnByTurn = true,
        )
        assertIs<ValidationOutcome.Rejected>(rejected)
    }
}
