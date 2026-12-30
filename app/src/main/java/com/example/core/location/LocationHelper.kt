package com.example.core.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class GeofenceCheckResult(
  val distanceMeters: Int,
  val accuracyMeters: Int?,
  val isWithinRadius: Boolean,
  val isLiveGps: Boolean,
  val statusMessage: String,
)

object LocationHelper {
  fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val earthRadius = 6371000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a =
      sin(dLat / 2).pow(2.0) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2.0)
    val c = 2 * atan2(sqrt(a), sqrt(1 - a))
    return earthRadius * c
  }

  @SuppressLint("MissingPermission")
  fun fetchCurrentDistance(
    context: Context,
    targetLat: Double,
    targetLng: Double,
    allowedRadiusMeters: Int,
    onResult: (GeofenceCheckResult) -> Unit,
    onUnavailable: (String) -> Unit,
  ) {
    runCatching {
      val fusedClient = LocationServices.getFusedLocationProviderClient(context)
      val cts = CancellationTokenSource()
      fusedClient
        .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
        .addOnSuccessListener { location: Location? ->
          if (location != null) {
            val distance = haversineMeters(location.latitude, location.longitude, targetLat, targetLng).toInt()
            val accuracy = location.accuracy.toInt()
            val within = distance <= allowedRadiusMeters
            onResult(
              GeofenceCheckResult(
                distanceMeters = distance,
                accuracyMeters = accuracy,
                isWithinRadius = within,
                isLiveGps = true,
                statusMessage =
                  if (within) "GPS Verified • ${distance}m (akurasi ±${accuracy}m)"
                  else "Di luar radius • ${distance}m (maks ${allowedRadiusMeters}m)",
              )
            )
          } else {
            onUnavailable("Lokasi GPS belum tersedia pada perangkat.")
          }
        }
        .addOnFailureListener {
          onUnavailable("Gagal membaca sensor GPS: ${it.localizedMessage ?: "tidak diketahui"}")
        }
    }.onFailure {
      onUnavailable("Layanan lokasi tidak tersedia di perangkat ini.")
    }
  }
}
