package com.example.feature.attendance.geofence

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight, lifecycle-safe network connectivity monitor backed by Android ConnectivityManager.
 * Used exclusively by the attendance geofence offline queue to detect real connectivity state
 * and trigger server reconciliation without polling or battery drain.
 */
interface GeofenceConnectivityProvider {
  fun isNetworkAvailable(): Boolean
}

class AndroidGeofenceNetworkMonitor(context: Context) : GeofenceConnectivityProvider {
  private val appContext = context.applicationContext
  private val connectivityManager =
    appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

  private val _isOnline = MutableStateFlow(checkCurrentlyOnline())
  val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

  private var registered = false

  private val callback =
    object : ConnectivityManager.NetworkCallback() {
      override fun onAvailable(network: Network) {
        _isOnline.value = checkCurrentlyOnline()
      }

      override fun onLost(network: Network) {
        _isOnline.value = checkCurrentlyOnline()
      }

      override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
        _isOnline.value =
          networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
      }
    }

  override fun isNetworkAvailable(): Boolean = checkCurrentlyOnline().also { _isOnline.value = it }

  private fun checkCurrentlyOnline(): Boolean {
    val cm = connectivityManager ?: return false
    return runCatching {
      val active = cm.activeNetwork ?: return@runCatching false
      val caps = cm.getNetworkCapabilities(active) ?: return@runCatching false
      caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)
  }

  fun start() {
    val cm = connectivityManager ?: return
    if (registered) return
    runCatching {
      val request =
        NetworkRequest.Builder()
          .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
          .build()
      cm.registerNetworkCallback(request, callback)
      registered = true
      _isOnline.value = checkCurrentlyOnline()
    }
  }

  fun stop() {
    val cm = connectivityManager ?: return
    if (!registered) return
    runCatching {
      cm.unregisterNetworkCallback(callback)
    }
    registered = false
  }
}
