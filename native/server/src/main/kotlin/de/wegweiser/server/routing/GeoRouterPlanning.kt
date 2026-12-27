package de.wegweiser.server.routing

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.CriteriaV1
import der.wegweiser.georouter.contracts.CriteriaWeightsV1
import der.wegweiser.georouter.contracts.Engine
import der.wegweiser.georouter.contracts.ExecutionMode
import der.wegweiser.georouter.contracts.LocationSource
import der.wegweiser.georouter.contracts.ManeuverV1
import der.wegweiser.georouter.contracts.MetricQuality
import der.wegweiser.georouter.contracts.MetricV1
import der.wegweiser.georouter.contracts.PlanningMode
import der.wegweiser.georouter.contracts.ProfileSnapshotV1
import der.wegweiser.georouter.contracts.RouteCandidateV1
import der.wegweiser.georouter.contracts.RouteLocation
import der.wegweiser.georouter.contracts.RouteMetricsV1
import der.wegweiser.georouter.contracts.RouteProvenance
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.SurfacePreference
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.validation.RouteValidator

/**
 * S1-Migration: georouter-native Erzeugung von Request/Kandidat/Validierung.
 * Keine erfundenen Messwerte: unbekannte Metriken bleiben UNKNOWN, nie 80 Wh.
 * Start-Location = MANUAL (explizit eingegebene Koordinaten, kein GPS-Fix).
 */
object GeoRouterPlanning {

    /** Neutraler Server-Default fuer Planungs-Kriterien (Präferenz, kein Messwert). */
    private fun defaultCriteria() = CriteriaV1(
        hard = emptyList(),
        surfacePreference = SurfacePreference.ANY,
        wishes = "",
        weights = CriteriaWeightsV1(asphalt = 0.5, nature = 0.5, flat = 0.5),
    )

    private fun profile(nowEpochMs: Long) = ProfileSnapshotV1(
        bike = "bicycle",
        batteryPercent = null,
        batteryCapacityWh = null,
        confirmedAt = nowEpochMs,
        consentVersion = "v1",
    )

    fun buildDestinationRequest(
        requestId: String,
        originLat: Double,
        originLon: Double,
        destinationLat: Double,
        destinationLon: Double,
        nowEpochMs: Long,
        mandatoryStops: List<Coordinate> = emptyList(),
    ): RouteRequestV1.Destination = RouteRequestV1.Destination(
        version = 1,
        requestId = requestId,
        planning = PlanningMode.STANDARD,
        start = RouteLocation(
            lat = originLat,
            lng = originLon,
            source = LocationSource.MANUAL,
            observedAt = nowEpochMs,
            accuracyM = null,
            confirmed = true,
        ),
        destination = Coordinate(destinationLat, destinationLon),
        mandatoryStops = mandatoryStops,
        interests = emptyList(),
        criteria = defaultCriteria(),
        profile = profile(nowEpochMs),
    )

    /** Kandidat aus bereits geparsten Valhalla-Daten (Geometrie/Distanz/Dauer/Manöver). */
    fun valhallaCandidate(
        requestId: String,
        id: String,
        geometry: List<Coordinate>,
        distanceMeters: Double,
        durationSeconds: Double,
        maneuvers: List<ManeuverV1>,
        engineVersion: String,
        profile: String,
    ): RouteCandidateV1 = RouteCandidateV1(
        version = 1,
        id = id,
        requestId = requestId,
        execution = ExecutionMode.ONLINE,
        geometry = geometry,
        metrics = RouteMetricsV1(
            distanceM = MetricV1(distanceMeters, MetricQuality.KNOWN, "valhalla"),
            ascentM = MetricV1(null, MetricQuality.UNKNOWN),
            durationS = MetricV1(durationSeconds, MetricQuality.ESTIMATED, "valhalla"),
            energyWh = MetricV1(null, MetricQuality.UNKNOWN),
        ),
        maneuvers = maneuvers,
        provenance = RouteProvenance(
            engine = Engine.VALHALLA,
            engineVersion = engineVersion,
            dataVersion = engineVersion,
            profile = profile,
        ),
        criteriaFindings = emptyList(),
    )

    /** Kanonische Validierung (SHA256-RequestHash). Wirft RoutingError bei Verstoß. */
    suspend fun validate(request: RouteRequestV1, candidate: RouteCandidateV1): ValidatedRouteV1 =
        RouteValidator.validate(request, candidate)
}