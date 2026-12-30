package com.example.feature.attendance.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.dimension.NexDimensions
import com.example.core.designsystem.dimension.NexElevation
import com.example.core.designsystem.shape.NexRadius
import com.example.feature.dashboard.domain.GpsValidationStatus

/**
 * Stylized geofence map preview card matching Screenshot 3.
 * Never fabricates live GPS coordinates: when `distanceMeters == null` or GPS isn't live,
 * it honestly displays the actual GPS validation status instead of claiming `Valid`.
 */
@Composable
fun GeofenceMapCanvas(
  branchName: String,
  distanceMeters: Int?,
  radiusMeters: Int,
  isValid: Boolean,
  gpsStatus: GpsValidationStatus = if (isValid) GpsValidationStatus.GPS_OK else GpsValidationStatus.CHECKING,
  isUsingRealGps: Boolean = distanceMeters != null,
  modifier: Modifier = Modifier,
) {
  val hasCoordinates = distanceMeters != null
  val ringColor =
    when {
      hasCoordinates && isValid -> NexColors.Primary
      hasCoordinates && !isValid -> NexColors.Error
      gpsStatus == GpsValidationStatus.PERMISSION_DENIED ||
        gpsStatus == GpsValidationStatus.UNAVAILABLE -> NexColors.Warning
      else -> NexColors.Secondary
    }
  val badgePair =
    when {
      hasCoordinates && isValid -> "Valid" to NexBadgeStyle.Success
      hasCoordinates && !isValid -> "Di Luar" to NexBadgeStyle.Error
      gpsStatus == GpsValidationStatus.PERMISSION_DENIED -> "Izin GPS" to NexBadgeStyle.Warning
      gpsStatus == GpsValidationStatus.UNAVAILABLE -> "Tanpa GPS" to NexBadgeStyle.Warning
      gpsStatus == GpsValidationStatus.LOW_ACCURACY -> "Akurasi Rendah" to NexBadgeStyle.Warning
      else -> "Menunggu" to NexBadgeStyle.Neutral
    }
  val locationText =
    when {
      hasCoordinates -> "Jarak: ${distanceMeters}m (Radius ${radiusMeters}m)"
      gpsStatus == GpsValidationStatus.PERMISSION_DENIED -> "Izin lokasi diperlukan (Radius ${radiusMeters}m)"
      gpsStatus == GpsValidationStatus.UNAVAILABLE -> "GPS tidak tersedia (Radius ${radiusMeters}m)"
      gpsStatus == GpsValidationStatus.LOW_ACCURACY -> "Akurasi GPS rendah (Radius ${radiusMeters}m)"
      else -> "Lokasi belum terbaca (Radius ${radiusMeters}m)"
    }

  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .height(NexDimensions.MapPreviewHeight)
        .clip(RoundedCornerShape(NexRadius.Medium))
        .background(NexColors.MapCanvasBg)
        .border(1.dp, NexColors.PrimaryBorder.copy(alpha = 0.7f), RoundedCornerShape(NexRadius.Medium))
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val w = size.width
      val h = size.height
      val center = Offset(w * 0.5f, h * 0.42f)
      val geofenceRadius = h * 0.34f

      drawLine(Color.White.copy(alpha = 0.9f), Offset(0f, h * 0.25f), Offset(w, h * 0.31f), strokeWidth = 14f)
      drawLine(Color.White.copy(alpha = 0.9f), Offset(0f, h * 0.68f), Offset(w, h * 0.58f), strokeWidth = 12f)
      drawLine(Color.White.copy(alpha = 0.9f), Offset(w * 0.24f, 0f), Offset(w * 0.18f, h), strokeWidth = 12f)
      drawLine(Color.White.copy(alpha = 0.9f), Offset(w * 0.76f, 0f), Offset(w * 0.82f, h), strokeWidth = 10f)

      drawCircle(color = ringColor.copy(alpha = 0.13f), radius = geofenceRadius, center = center)
      drawCircle(
        color = ringColor.copy(alpha = 0.75f),
        radius = geofenceRadius,
        center = center,
        style = Stroke(width = 3.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))),
      )

      drawCircle(color = Color.White, radius = 14f, center = center)
      drawCircle(color = NexColors.Primary, radius = 9.5f, center = center)

      if (hasCoordinates) {
        val employeeOffset =
          if (isValid) Offset(center.x + geofenceRadius * 0.42f, center.y + geofenceRadius * 0.24f)
          else Offset(center.x + geofenceRadius * 1.38f, center.y - geofenceRadius * 0.35f)
        drawCircle(color = NexColors.Secondary.copy(alpha = 0.22f), radius = 18f, center = employeeOffset)
        drawCircle(color = Color.White, radius = 11f, center = employeeOffset)
        drawCircle(color = NexColors.Secondary, radius = 7f, center = employeeOffset)
      }
    }

    Text(
      text = if (isUsingRealGps && hasCoordinates) branchName else "$branchName (Ilustrasi Area)",
      style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
      color = NexColors.TextPrimary,
      modifier = Modifier.align(Alignment.TopCenter).offset(y = 26.dp),
    )

    Surface(
      modifier =
        Modifier.align(Alignment.BottomCenter)
          .fillMaxWidth()
          .padding(horizontal = 10.dp, vertical = 10.dp),
      shape = RoundedCornerShape(12.dp),
      color = NexColors.Surface,
      shadowElevation = NexElevation.Low,
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(5.dp),
          modifier = Modifier.weight(1f).padding(end = 6.dp),
        ) {
          Icon(
            imageVector = if (hasCoordinates) Icons.Outlined.LocationOn else Icons.Outlined.LocationOff,
            contentDescription = null,
            tint = ringColor,
            modifier = Modifier.size(16.dp),
          )
          Text(
            text = locationText,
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
