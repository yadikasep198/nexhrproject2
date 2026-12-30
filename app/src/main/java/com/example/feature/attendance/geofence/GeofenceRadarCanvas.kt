package com.example.feature.attendance.geofence

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apartment
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GpsNotFixed
import androidx.compose.material.icons.rounded.GpsOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.dimension.NexElevation
import com.example.core.designsystem.shape.NexRadius
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max

/**
 * Interactive radar & geofence visualization built with Compose Canvas.
 * Supports CIRCLE, POLYGON, and HYBRID geofences.
 * Strictly honest: never plots an employee location marker unless real coordinates are present.
 */
@Composable
fun GeofenceRadarCanvas(
  locationName: String,
  locationTypeLabel: String,
  workplaceLat: Double?,
  workplaceLng: Double?,
  employeeLat: Double?,
  employeeLng: Double?,
  distanceMeters: Int?,
  radiusMeters: Int,
  accuracyMeters: Float?,
  acquisitionState: LocationAcquisitionState,
  decision: GeofenceDecision?,
  isAcquiring: Boolean,
  modifier: Modifier = Modifier,
  geometryType: GeofenceGeometryType = GeofenceGeometryType.CIRCLE,
  polygonPoints: List<GeoPoint> = emptyList(),
  confidenceLevel: GpsConfidenceLevel? = null,
) {
  val hasRealFix = employeeLat != null && employeeLng != null && distanceMeters != null
  val isInside = hasRealFix && decision == GeofenceDecision.INSIDE_GEOFENCE
  val isOutside = hasRealFix && decision == GeofenceDecision.OUTSIDE_GEOFENCE
  val isWarning =
    acquisitionState == LocationAcquisitionState.PERMISSION_REQUIRED ||
      acquisitionState == LocationAcquisitionState.PRECISE_LOCATION_REQUIRED ||
      acquisitionState == LocationAcquisitionState.GPS_DISABLED ||
      acquisitionState == LocationAcquisitionState.LOW_ACCURACY ||
      acquisitionState == LocationAcquisitionState.TIMEOUT ||
      acquisitionState == LocationAcquisitionState.LOCATION_UNAVAILABLE ||
      decision == GeofenceDecision.LOCATION_INACCURATE ||
      decision == GeofenceDecision.LOCATION_REQUIRES_REVIEW ||
      confidenceLevel == GpsConfidenceLevel.LOCATION_UNCERTAIN

  val accentColor =
    when {
      isAcquiring -> NexColors.Secondary
      isInside -> NexColors.Primary
      isOutside -> NexColors.Error
      isWarning -> NexColors.Warning
      else -> NexColors.Secondary
    }

  val badgePair: Pair<String, NexBadgeStyle> =
    when {
      isAcquiring -> "Mencari" to NexBadgeStyle.Info
      acquisitionState == LocationAcquisitionState.PERMISSION_REQUIRED -> "Izin GPS" to NexBadgeStyle.Warning
      acquisitionState == LocationAcquisitionState.GPS_DISABLED -> "GPS Mati" to NexBadgeStyle.Warning
      acquisitionState == LocationAcquisitionState.PRECISE_LOCATION_REQUIRED -> "Perlu Presisi" to NexBadgeStyle.Warning
      acquisitionState == LocationAcquisitionState.TIMEOUT -> "Timeout" to NexBadgeStyle.Warning
      acquisitionState == LocationAcquisitionState.LOCATION_UNAVAILABLE -> "Tdk Tersedia" to NexBadgeStyle.Warning
      confidenceLevel == GpsConfidenceLevel.LOCATION_UNCERTAIN -> "Batas" to NexBadgeStyle.Warning
      decision == GeofenceDecision.INSIDE_GEOFENCE -> "Valid" to NexBadgeStyle.Success
      decision == GeofenceDecision.OUTSIDE_GEOFENCE -> "Di Luar" to NexBadgeStyle.Error
      decision == GeofenceDecision.LOCATION_INACCURATE -> "Akurasi Rendah" to NexBadgeStyle.Warning
      decision == GeofenceDecision.LOCATION_REQUIRES_REVIEW -> "Tinjauan" to NexBadgeStyle.Warning
      decision == GeofenceDecision.LOCATION_NOT_ALLOWED -> "Ditolak" to NexBadgeStyle.Error
      hasRealFix && distanceMeters <= radiusMeters -> "Dalam Radius" to NexBadgeStyle.Success
      hasRealFix -> "Di Luar" to NexBadgeStyle.Error
      else -> "Menunggu" to NexBadgeStyle.Neutral
    }

  val statusSummary =
    when {
      isAcquiring -> "Memindai sinyal GPS perangkat..."
      hasRealFix && geometryType == GeofenceGeometryType.POLYGON ->
        "Jarak pusat ${distanceMeters}m • Poligon (${polygonPoints.size} titik)"
      hasRealFix -> "Jarak ${distanceMeters}m • Radius ${radiusMeters}m"
      acquisitionState == LocationAcquisitionState.PERMISSION_REQUIRED -> "Izin lokasi diperlukan (Radius ${radiusMeters}m)"
      acquisitionState == LocationAcquisitionState.GPS_DISABLED -> "Aktifkan GPS perangkat (Radius ${radiusMeters}m)"
      acquisitionState == LocationAcquisitionState.PRECISE_LOCATION_REQUIRED -> "Butuh lokasi presisi (Radius ${radiusMeters}m)"
      else -> "Koordinat belum tersedia (${geometryType.label})"
    }

  val infiniteTransition = rememberInfiniteTransition(label = "geofence_radar_pulse")
  val pulseProgress by
    infiniteTransition.animateFloat(
      initialValue = 0f,
      targetValue = 1f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = if (isAcquiring) 1400 else 2800, easing = FastOutSlowInEasing),
          repeatMode = RepeatMode.Restart,
        ),
      label = "radar_wave",
    )

  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .height(252.dp)
        .clip(RoundedCornerShape(NexRadius.Large))
        .background(NexColors.MapCanvasBg)
        .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(NexRadius.Large))
        .testTag("geofence_radar_canvas"),
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val w = size.width
      val h = size.height
      val center = Offset(w * 0.5f, h * 0.47f)
      val geofenceRadius = minOf(w, h) * 0.29f
      val outerLimit = minOf(w, h) * 0.42f

      drawLine(Color.White.copy(alpha = 0.85f), Offset(0f, h * 0.22f), Offset(w, h * 0.30f), strokeWidth = 14f)
      drawLine(Color.White.copy(alpha = 0.85f), Offset(0f, h * 0.72f), Offset(w, h * 0.62f), strokeWidth = 12f)
      drawLine(Color.White.copy(alpha = 0.80f), Offset(w * 0.20f, 0f), Offset(w * 0.14f, h), strokeWidth = 10f)
      drawLine(Color.White.copy(alpha = 0.80f), Offset(w * 0.80f, 0f), Offset(w * 0.86f, h), strokeWidth = 10f)

      drawCircle(
        color = NexColors.Border.copy(alpha = 0.65f),
        radius = geofenceRadius * 1.45f,
        center = center,
        style = Stroke(width = 1.5f),
      )

      val waveRadius = geofenceRadius * (0.45f + pulseProgress * 0.85f)
      val waveAlpha = (1f - pulseProgress) * if (isAcquiring) 0.38f else 0.18f
      drawCircle(
        color = accentColor.copy(alpha = waveAlpha),
        radius = waveRadius,
        center = center,
        style = Stroke(width = if (isAcquiring) 3.5f else 2f),
      )

      val showPolygon =
        (geometryType == GeofenceGeometryType.POLYGON || geometryType == GeofenceGeometryType.HYBRID) &&
          polygonPoints.size >= 3
      if (!showPolygon || geometryType == GeofenceGeometryType.HYBRID) {
        drawCircle(
          brush =
            Brush.radialGradient(
              colors = listOf(accentColor.copy(alpha = 0.18f), accentColor.copy(alpha = 0.05f)),
              center = center,
              radius = geofenceRadius,
            ),
          radius = geofenceRadius,
          center = center,
        )
        drawCircle(
          color = accentColor.copy(alpha = 0.85f),
          radius = geofenceRadius,
          center = center,
          style = Stroke(width = 3.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
        )
      }

      if (showPolygon && workplaceLat != null && workplaceLng != null) {
        val cosLat = cos(Math.toRadians(workplaceLat)).coerceAtLeast(0.01)
        val rawOffsets =
          polygonPoints.map { pt ->
            val dx = (pt.longitude - workplaceLng) * cosLat * 111_320.0
            val dy = -(pt.latitude - workplaceLat) * 111_320.0
            dx to dy
          }
        val maxSpan = max(rawOffsets.maxOf { hypot(it.first, it.second) }, radiusMeters.toDouble()).coerceAtLeast(20.0)
        val polyPath = Path()
        rawOffsets.forEachIndexed { idx, (dx, dy) ->
          val px = center.x + (dx / maxSpan * geofenceRadius * 1.05).toFloat()
          val py = center.y + (dy / maxSpan * geofenceRadius * 1.05).toFloat()
          if (idx == 0) polyPath.moveTo(px, py) else polyPath.lineTo(px, py)
        }
        polyPath.close()
        drawPath(path = polyPath, color = accentColor.copy(alpha = 0.17f))
        drawPath(
          path = polyPath,
          color = accentColor.copy(alpha = 0.9f),
          style = Stroke(width = 3.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 8f))),
        )
      }

      drawCircle(color = accentColor.copy(alpha = 0.18f), radius = 22f, center = center)
      drawCircle(color = Color.White, radius = 13f, center = center)
      drawCircle(color = NexColors.Primary, radius = 8.5f, center = center)

      if (hasRealFix && workplaceLat != null && workplaceLng != null) {
        val safeRadius = radiusMeters.coerceAtLeast(1).toFloat()
        val ratio = (distanceMeters / safeRadius).coerceIn(0f, 1.45f)
        val rawDx = (employeeLng - workplaceLng) * cos(Math.toRadians(workplaceLat))
        val rawDy = -(employeeLat - workplaceLat)
        val mag = hypot(rawDx, rawDy)
        val dirX = if (mag > 1e-7) (rawDx / mag).toFloat() else 0.78f
        val dirY = if (mag > 1e-7) (rawDy / mag).toFloat() else -0.62f

        val visualDist = (ratio * geofenceRadius).coerceAtMost(outerLimit)
        val empPos = Offset(center.x + dirX * visualDist, center.y + dirY * visualDist)

        drawLine(
          color = accentColor.copy(alpha = 0.7f),
          start = center,
          end = empPos,
          strokeWidth = 2.5f,
          pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
        )

        val accPx =
          ((accuracyMeters ?: 10f) / safeRadius * geofenceRadius)
            .coerceIn(14f, geofenceRadius * 0.65f)
        drawCircle(color = NexColors.Secondary.copy(alpha = 0.16f), radius = accPx, center = empPos)
        drawCircle(
          color = NexColors.Secondary.copy(alpha = 0.45f),
          radius = accPx,
          center = empPos,
          style = Stroke(width = 1.5f),
        )

        val dotColor = if (isOutside) NexColors.Error else NexColors.Secondary
        drawCircle(color = Color.White, radius = 11f, center = empPos)
        drawCircle(color = dotColor, radius = 7f, center = empPos)
      }
    }

    Surface(
      modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
      shape = RoundedCornerShape(NexRadius.Pill),
      color = NexColors.Surface.copy(alpha = 0.94f),
      shadowElevation = NexElevation.Low,
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Apartment,
          contentDescription = null,
          tint = NexColors.Primary,
          modifier = Modifier.size(15.dp),
        )
        Text(
          text = "$locationName • $locationTypeLabel",
          style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }

    if (confidenceLevel != null && hasRealFix) {
      Surface(
        modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
        shape = RoundedCornerShape(NexRadius.Pill),
        color = NexColors.Surface.copy(alpha = 0.94f),
        shadowElevation = NexElevation.Low,
      ) {
        Text(
          text = confidenceLevel.label,
          style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
          color =
            when (confidenceLevel) {
              GpsConfidenceLevel.HIGH_CONFIDENCE -> NexColors.Success
              GpsConfidenceLevel.ACCEPTABLE_CONFIDENCE -> NexColors.PrimaryDark
              else -> NexColors.Warning
            },
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
      }
    }

    Surface(
      modifier =
        Modifier.align(Alignment.BottomCenter)
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 12.dp),
      shape = RoundedCornerShape(14.dp),
      color = NexColors.Surface,
      shadowElevation = NexElevation.Low,
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f).padding(end = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          val icon =
            when {
              hasRealFix -> Icons.Rounded.GpsFixed
              acquisitionState == LocationAcquisitionState.PERMISSION_REQUIRED ||
                acquisitionState == LocationAcquisitionState.GPS_DISABLED -> Icons.Rounded.GpsOff
              else -> Icons.Rounded.GpsNotFixed
            }
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accentColor,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = statusSummary,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = NexColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        NexStatusBadge(text = badgePair.first, style = badgePair.second)
      }
    }
  }
}
