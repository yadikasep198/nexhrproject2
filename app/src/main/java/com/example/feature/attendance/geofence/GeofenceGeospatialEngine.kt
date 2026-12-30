package com.example.feature.attendance.geofence

import com.example.core.location.LocationHelper
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * NEXHR ENTERPRISE GEOSPATIAL, MULTI-SAMPLE GPS QUALITY & BOUNDARY INTELLIGENCE
 *
 * Pure deterministic geospatial algorithms (no paid SDK or PostGIS hard dependency):
 * - Polygon validation (minimum vertices, WGS-84 range, finite, non-zero area, self-intersection check).
 * - Ray-casting point-in-polygon + point-to-edge distance in meters.
 * - Nested & overlapping geofence detection and deterministic priority selection.
 * - Multi-sample GPS stability filtering, outlier rejection & confidence scoring.
 * - Boundary hysteresis to prevent status flapping from minor GPS jitter.
 * - Privacy-safe SHA-256 device reference hashing & Play Integrity verifier interface.
 */
object GeofenceGeospatialEngine {

  private const val EARTH_METERS_PER_DEG_LAT = 111_320.0

  data class PolygonValidationResult(
    val isValid: Boolean,
    val normalizedPoints: List<GeoPoint> = emptyList(),
    val errorMessage: String? = null,
    val approxAreaSquareMeters: Double = 0.0,
  )

  data class MultiSampleAggregation(
    val selectedLat: Double,
    val selectedLng: Double,
    val accuracyMeters: Float,
    val timestampMs: Long,
    val provider: String?,
    val speedMetersPerSecond: Float?,
    val isMockSuspected: Boolean,
    val sampleCount: Int,
    val keptSampleCount: Int,
    val outliersRejected: Int,
    val spreadMeters: Float,
    val elapsedRealtimeNanos: Long?,
  )

  /**
   * Validates and normalizes polygon coordinates. Rejects malformed, self-intersecting,
   * out-of-range, duplicate-collapsed, or zero-area polygons.
   */
  fun validatePolygon(rawPoints: List<GeoPoint>): PolygonValidationResult {
    if (rawPoints.size < 3) {
      return PolygonValidationResult(false, errorMessage = "Poligon geofence minimal membutuhkan 3 titik koordinat.")
    }
    if (rawPoints.size > 200) {
      return PolygonValidationResult(false, errorMessage = "Poligon geofence maksimal 200 titik koordinat.")
    }
    for ((idx, pt) in rawPoints.withIndex()) {
      if (pt.latitude.isNaN() || pt.latitude.isInfinite() || pt.latitude !in -90.0..90.0) {
        return PolygonValidationResult(false, errorMessage = "Latitude titik #${idx + 1} tidak valid.")
      }
      if (pt.longitude.isNaN() || pt.longitude.isInfinite() || pt.longitude !in -180.0..180.0) {
        return PolygonValidationResult(false, errorMessage = "Longitude titik #${idx + 1} tidak valid.")
      }
    }

    // Remove closing duplicate if caller supplied closed ring
    val cleaned =
      if (rawPoints.size >= 4 &&
        abs(rawPoints.first().latitude - rawPoints.last().latitude) < 1e-7 &&
        abs(rawPoints.first().longitude - rawPoints.last().longitude) < 1e-7
      ) {
        rawPoints.dropLast(1)
      } else {
        rawPoints
      }.map { pt ->
        GeoPoint(
          latitude = Math.round(pt.latitude * 1_000_000.0) / 1_000_000.0,
          longitude = Math.round(pt.longitude * 1_000_000.0) / 1_000_000.0,
        )
      }

    // Remove consecutive duplicate vertices
    val deduped = mutableListOf<GeoPoint>()
    for (pt in cleaned) {
      val prev = deduped.lastOrNull()
      if (prev == null || LocationHelper.haversineMeters(prev.latitude, prev.longitude, pt.latitude, pt.longitude) > 0.2) {
        deduped += pt
      }
    }
    if (deduped.size < 3) {
      return PolygonValidationResult(false, errorMessage = "Poligon memiliki terlalu banyak titik duplikat (minimal 3 titik unik).")
    }

    val area = approximatePolygonAreaSqMeters(deduped)
    if (area < 25.0) {
      return PolygonValidationResult(false, errorMessage = "Luas poligon terlalu kecil (${area.roundToInt()} m², minimal 25 m²).")
    }

    if (hasSelfIntersection(deduped)) {
      return PolygonValidationResult(false, errorMessage = "Garis poligon saling berpotongan (self-intersecting). Perbaiki urutan titik.")
    }

    return PolygonValidationResult(
      isValid = true,
      normalizedPoints = deduped,
      approxAreaSquareMeters = area,
    )
  }

  /**
   * Computes approximate polygon area in square meters using local equirectangular projection + shoelace formula.
   */
  fun approximatePolygonAreaSqMeters(points: List<GeoPoint>): Double {
    if (points.size < 3) return 0.0
    val refLat = points.map { it.latitude }.average()
    val refLng = points.map { it.longitude }.average()
    val metersPerDegLng = EARTH_METERS_PER_DEG_LAT * cos(Math.toRadians(refLat)).coerceAtLeast(0.01)

    var sum = 0.0
    for (i in points.indices) {
      val a = points[i]
      val b = points[(i + 1) % points.size]
      val ax = (a.longitude - refLng) * metersPerDegLng
      val ay = (a.latitude - refLat) * EARTH_METERS_PER_DEG_LAT
      val bx = (b.longitude - refLng) * metersPerDegLng
      val by = (b.latitude - refLat) * EARTH_METERS_PER_DEG_LAT
      sum += (ax * by) - (bx * ay)
    }
    return abs(sum) * 0.5
  }

  /**
   * Ray-casting point-in-polygon check (handles vertices/edges via small tolerance).
   */
  fun isPointInPolygon(lat: Double, lng: Double, polygon: List<GeoPoint>): Boolean {
    if (polygon.size < 3) return false
    var inside = false
    var j = polygon.size - 1
    for (i in polygon.indices) {
      val pi = polygon[i]
      val pj = polygon[j]
      val intersects =
        ((pi.latitude > lat) != (pj.latitude > lat)) &&
          (lng < (pj.longitude - pi.longitude) * (lat - pi.latitude) / ((pj.latitude - pi.latitude).takeIf { abs(it) > 1e-12 } ?: 1e-12) + pi.longitude)
      if (intersects) inside = !inside
      j = i
    }
    return inside
  }

  /**
   * Returns shortest signed/unsigned distance in meters from point to nearest polygon edge.
   * Returns 0.0 when directly on an edge.
   */
  fun distanceToPolygonBoundaryMeters(lat: Double, lng: Double, polygon: List<GeoPoint>): Double {
    if (polygon.size < 3) return Double.MAX_VALUE
    val metersPerDegLng = EARTH_METERS_PER_DEG_LAT * cos(Math.toRadians(lat)).coerceAtLeast(0.01)
    var minDist = Double.MAX_VALUE
    for (i in polygon.indices) {
      val a = polygon[i]
      val b = polygon[(i + 1) % polygon.size]
      val ax = (a.longitude - lng) * metersPerDegLng
      val ay = (a.latitude - lat) * EARTH_METERS_PER_DEG_LAT
      val bx = (b.longitude - lng) * metersPerDegLng
      val by = (b.latitude - lat) * EARTH_METERS_PER_DEG_LAT
      val dx = bx - ax
      val dy = by - ay
      val lenSq = dx * dx + dy * dy
      val t = if (lenSq > 1e-9) ((-(ax * dx + ay * dy)) / lenSq).coerceIn(0.0, 1.0) else 0.0
      val projX = ax + t * dx
      val projY = ay + t * dy
      val d = hypot(projX, projY)
      if (d < minDist) minDist = d
    }
    return minDist
  }

  /**
   * Evaluates a point against a WorkLocation's geometry (CIRCLE, POLYGON, or HYBRID).
   * Returns `(isInside, distanceFromCenterMeters, distanceToBoundaryMeters)`.
   * For `distanceToBoundaryMeters`: positive = distance outside boundary; negative = margin inside boundary.
   */
  fun evaluateGeometry(
    lat: Double,
    lng: Double,
    location: WorkLocation,
  ): Triple<Boolean, Double, Double> {
    val centerDist = LocationHelper.haversineMeters(lat, lng, location.latitude, location.longitude)
    val circleMargin = centerDist - location.geofenceRadiusMeters

    val hasValidPolygon = location.polygonPoints.size >= 3
    return when (location.geometryType) {
      GeofenceGeometryType.CIRCLE -> Triple(centerDist <= location.geofenceRadiusMeters, centerDist, circleMargin)
      GeofenceGeometryType.POLYGON -> {
        if (!hasValidPolygon) {
          Triple(centerDist <= location.geofenceRadiusMeters, centerDist, circleMargin)
        } else {
          val inside = isPointInPolygon(lat, lng, location.polygonPoints)
          val edgeDist = distanceToPolygonBoundaryMeters(lat, lng, location.polygonPoints)
          Triple(inside, centerDist, if (inside) -edgeDist else edgeDist)
        }
      }
      GeofenceGeometryType.HYBRID -> {
        val insideCircle = centerDist <= location.geofenceRadiusMeters
        val insidePoly = hasValidPolygon && isPointInPolygon(lat, lng, location.polygonPoints)
        val polyMargin =
          if (hasValidPolygon) {
            val edgeDist = distanceToPolygonBoundaryMeters(lat, lng, location.polygonPoints)
            if (insidePoly) -edgeDist else edgeDist
          } else {
            Double.MAX_VALUE
          }
        val inside = insideCircle || insidePoly
        Triple(inside, centerDist, min(circleMargin, polyMargin))
      }
    }
  }

  /**
   * Estimates an effective area metric (m²) used to prefer smaller/nested zones during overlap tie-breaking.
   */
  fun effectiveAreaSqMeters(location: WorkLocation): Double =
    when (location.geometryType) {
      GeofenceGeometryType.POLYGON ->
        if (location.polygonPoints.size >= 3) approximatePolygonAreaSqMeters(location.polygonPoints)
        else Math.PI * location.geofenceRadiusMeters * location.geofenceRadiusMeters
      GeofenceGeometryType.CIRCLE ->
        Math.PI * location.geofenceRadiusMeters * location.geofenceRadiusMeters
      GeofenceGeometryType.HYBRID -> {
        val circleArea = Math.PI * location.geofenceRadiusMeters * location.geofenceRadiusMeters
        val polyArea =
          if (location.polygonPoints.size >= 3) approximatePolygonAreaSqMeters(location.polygonPoints)
          else 0.0
        max(circleArea, polyArea)
      }
    }

  /**
   * Detects overlapping or nested active work locations inside a tenant.
   */
  fun detectOverlaps(locations: List<WorkLocation>): List<GeofenceOverlapPair> {
    val active = locations.filter { it.isActive }
    val overlaps = mutableListOf<GeofenceOverlapPair>()
    for (i in active.indices) {
      for (j in i + 1 until active.size) {
        val a = active[i]
        val b = active[j]
        val centerDist = LocationHelper.haversineMeters(a.latitude, a.longitude, b.latitude, b.longitude)
        val sumRadii = (a.geofenceRadiusMeters + b.geofenceRadiusMeters).toDouble()
        val isExplicitNested = a.nestedParentLocationId == b.id || b.nestedParentLocationId == a.id
        val isGeometricNested =
          centerDist + min(a.geofenceRadiusMeters, b.geofenceRadiusMeters) <= max(a.geofenceRadiusMeters, b.geofenceRadiusMeters)
        if (centerDist < sumRadii || isExplicitNested) {
          overlaps +=
            GeofenceOverlapPair(
              firstLocationId = a.id,
              firstLocationName = a.name,
              secondLocationId = b.id,
              secondLocationName = b.name,
              centerDistanceMeters = centerDist.roundToInt(),
              isNested = isExplicitNested || isGeometricNested,
            )
        }
      }
    }
    return overlaps
  }

  /**
   * Aggregates multiple GPS samples, rejecting spatial outliers relative to the median coordinate.
   */
  fun aggregateSamples(samples: List<LocationSample>): MultiSampleAggregation? {
    if (samples.isEmpty()) return null
    if (samples.size == 1) {
      val s = samples.first()
      return MultiSampleAggregation(
        selectedLat = s.latitude,
        selectedLng = s.longitude,
        accuracyMeters = s.accuracyMeters,
        timestampMs = s.timestampMs,
        provider = s.provider,
        speedMetersPerSecond = s.speedMetersPerSecond,
        isMockSuspected = s.isMockSuspected,
        sampleCount = 1,
        keptSampleCount = 1,
        outliersRejected = 0,
        spreadMeters = 0f,
        elapsedRealtimeNanos = s.elapsedRealtimeNanos,
      )
    }

    val sortedLats = samples.map { it.latitude }.sorted()
    val sortedLngs = samples.map { it.longitude }.sorted()
    val medLat = sortedLats[sortedLats.size / 2]
    val medLng = sortedLngs[sortedLngs.size / 2]

    val distances = samples.map { LocationHelper.haversineMeters(medLat, medLng, it.latitude, it.longitude) }
    val sortedDists = distances.sorted()
    val medianDev = sortedDists[sortedDists.size / 2]
    val outlierCutoff = max(25.0, medianDev * 2.5)

    val kept =
      samples.zip(distances).filter { (_, d) -> d <= outlierCutoff }.map { it.first }
        .ifEmpty { samples }
    val rejectedCount = samples.size - kept.size

    // Inverse-variance weighting (prefer tighter accuracy fixes)
    val weights = kept.map { 1.0 / max(it.accuracyMeters.toDouble(), 1.0).let { acc -> acc * acc } }
    val weightSum = weights.sum()
    val avgLat = kept.zip(weights).sumOf { (s, w) -> s.latitude * w } / weightSum
    val avgLng = kept.zip(weights).sumOf { (s, w) -> s.longitude * w } / weightSum
    val bestSample = kept.minBy { it.accuracyMeters }
    val spread = kept.maxOf { LocationHelper.haversineMeters(avgLat, avgLng, it.latitude, it.longitude) }.toFloat()
    val latestTs = kept.maxOf { it.timestampMs }
    val latestElapsed = kept.mapNotNull { it.elapsedRealtimeNanos }.maxOrNull()
    val anyMock = samples.any { it.isMockSuspected }

    return MultiSampleAggregation(
      selectedLat = avgLat,
      selectedLng = avgLng,
      accuracyMeters = bestSample.accuracyMeters,
      timestampMs = latestTs,
      provider = bestSample.provider,
      speedMetersPerSecond = bestSample.speedMetersPerSecond,
      isMockSuspected = anyMock,
      sampleCount = samples.size,
      keptSampleCount = kept.size,
      outliersRejected = rejectedCount,
      spreadMeters = spread,
      elapsedRealtimeNanos = latestElapsed,
    )
  }

  /**
   * Grades GPS confidence honestly based on accuracy, sample stability, boundary uncertainty,
   * and availability. Never fabricates higher confidence than sensor evidence supports.
   */
  fun evaluateConfidence(
    hasCoordinates: Boolean,
    accuracyMeters: Float?,
    maxAccuracyMeters: Int,
    highConfidenceAccuracyMeters: Int,
    signedBoundaryMarginMeters: Double?,
    boundaryToleranceMeters: Int,
    sampleSpreadMeters: Float?,
    maxSampleSpreadMeters: Int,
  ): GpsConfidenceLevel {
    if (!hasCoordinates || accuracyMeters == null || accuracyMeters < 0f) {
      return GpsConfidenceLevel.LOCATION_UNAVAILABLE
    }
    if (accuracyMeters > maxAccuracyMeters) {
      return GpsConfidenceLevel.LOW_ACCURACY
    }
    if (sampleSpreadMeters != null && sampleSpreadMeters > maxSampleSpreadMeters) {
      return GpsConfidenceLevel.LOCATION_UNCERTAIN
    }
    if (signedBoundaryMarginMeters != null) {
      // Straddling boundary when uncertainty band (accuracy or tolerance) crosses edge 0.0
      val band = max(accuracyMeters.toDouble() * 0.65, boundaryToleranceMeters.toDouble())
      if (abs(signedBoundaryMarginMeters) <= band && signedBoundaryMarginMeters > -band && accuracyMeters > highConfidenceAccuracyMeters) {
        return GpsConfidenceLevel.LOCATION_UNCERTAIN
      }
    }
    return if (accuracyMeters <= highConfidenceAccuracyMeters) {
      GpsConfidenceLevel.HIGH_CONFIDENCE
    } else {
      GpsConfidenceLevel.ACCEPTABLE_CONFIDENCE
    }
  }

  /**
   * Applies hysteresis to stabilize INSIDE/OUTSIDE state near a geofence boundary
   * so small GPS jitter (±few meters) does not cause repeated status flapping.
   */
  fun stabilizeBoundaryState(
    previousState: GeofenceBoundaryState,
    signedMarginMeters: Double,
    hysteresisMeters: Int,
  ): GeofenceBoundaryState {
    val h = max(0, hysteresisMeters).toDouble()
    return when {
      signedMarginMeters <= -h -> GeofenceBoundaryState.INSIDE
      signedMarginMeters >= h -> GeofenceBoundaryState.OUTSIDE
      previousState == GeofenceBoundaryState.INSIDE && signedMarginMeters <= h -> GeofenceBoundaryState.INSIDE
      previousState == GeofenceBoundaryState.OUTSIDE && signedMarginMeters >= -h -> GeofenceBoundaryState.OUTSIDE
      else -> GeofenceBoundaryState.BOUNDARY_UNCERTAIN
    }
  }

  /**
   * Parses a user-entered polygon coordinate list (`lat,lng` per line).
   */
  fun parsePolygonText(text: String): Result<List<GeoPoint>> {
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    if (lines.isEmpty()) return Result.success(emptyList())
    val points = mutableListOf<GeoPoint>()
    for ((idx, line) in lines.withIndex()) {
      val parts = line.split(',', ';').map { it.trim() }
      if (parts.size != 2) {
        return Result.failure(IllegalArgumentException("Baris #${idx + 1} harus berformat 'latitude, longitude'."))
      }
      val lat = parts[0].toDoubleOrNull()
      val lng = parts[1].toDoubleOrNull()
      if (lat == null || lng == null) {
        return Result.failure(IllegalArgumentException("Koordinat baris #${idx + 1} bukan angka yang valid."))
      }
      points += GeoPoint(lat, lng)
    }
    return Result.success(points)
  }

  fun formatPolygonText(points: List<GeoPoint>): String =
    points.joinToString("\n") { "${"%.6f".format(it.latitude)}, ${"%.6f".format(it.longitude)}" }

  /**
   * Produces a privacy-safe truncated SHA-256 hash so raw hardware IDs are never stored.
   */
  fun hashDeviceReference(rawIdentifier: String?): String? {
    val clean = rawIdentifier?.trim().orEmpty()
    if (clean.isEmpty()) return null
    val digest = MessageDigest.getInstance("SHA-256").digest(clean.toByteArray(Charsets.UTF_8))
    return digest.take(8).joinToString("") { "%02x".format(it) }
  }

  private fun hasSelfIntersection(points: List<GeoPoint>): Boolean {
    val n = points.size
    if (n < 4) return false
    for (i in 0 until n) {
      val a1 = points[i]
      val a2 = points[(i + 1) % n]
      for (j in i + 1 until n) {
        // Skip identical and adjacent segments
        if (i == j || (i + 1) % n == j || (j + 1) % n == i) continue
        val b1 = points[j]
        val b2 = points[(j + 1) % n]
        if (segmentsIntersect(a1, a2, b1, b2)) return true
      }
    }
    return false
  }

  private fun segmentsIntersect(a: GeoPoint, b: GeoPoint, c: GeoPoint, d: GeoPoint): Boolean {
    fun orient(p: GeoPoint, q: GeoPoint, r: GeoPoint): Double =
      (q.longitude - p.longitude) * (r.latitude - p.latitude) -
        (q.latitude - p.latitude) * (r.longitude - p.longitude)

    val o1 = orient(a, b, c)
    val o2 = orient(a, b, d)
    val o3 = orient(c, d, a)
    val o4 = orient(c, d, b)
    return (o1 > 0 && o2 < 0 || o1 < 0 && o2 > 0) &&
      (o3 > 0 && o4 < 0 || o3 < 0 && o4 > 0)
  }
}

/**
 * Play Integrity integration boundary.
 * Never claims integrity passed unless a real Play Integrity provider + backend verdict is wired.
 */
interface PlayIntegrityVerifier {
  suspend fun requestIntegritySignal(nonce: String): Pair<PlayIntegritySignalStatus, String?>
}

object UnconfiguredPlayIntegrityVerifier : PlayIntegrityVerifier {
  override suspend fun requestIntegritySignal(nonce: String): Pair<PlayIntegritySignalStatus, String?> =
    PlayIntegritySignalStatus.NOT_CONFIGURED to null
}
