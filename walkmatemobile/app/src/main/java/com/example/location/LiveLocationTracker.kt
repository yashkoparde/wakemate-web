package com.example.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.domain.model.GeoPoint
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class LiveLocationTracker(private val context: Context) {

    private val fusedClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)

    private val locationManager: LocationManager? =
        context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private val _currentLocation = MutableStateFlow<GeoPoint?>(null)
    val currentLocation: StateFlow<GeoPoint?> = _currentLocation.asStateFlow()

    private val _isTracking = MutableStateFlow(false)
    val isTracking: StateFlow<Boolean> = _isTracking.asStateFlow()

    private var fusedCallback: LocationCallback? = null
    private var legacyListener: LocationListener? = null

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    fun startTracking() {
        if (!hasLocationPermission()) return
        if (_isTracking.value) {
            if (_currentLocation.value == null) requestImmediateFix()
            return
        }
        _isTracking.value = true

        // 1. Seed immediately from ANY available cached system location (Fused + GPS + Network + Passive)
        seedFromCachedLocations()

        // 2. Start FusedLocationProviderClient updates
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000L)
            .setMinUpdateIntervalMillis(1500L)
            .setMinUpdateDistanceMeters(2f)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { emitLocation(it) }
            }
        }
        fusedCallback = callback

        runCatching {
            fusedClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
        }

        // 3. Also run native Android LocationManager in parallel so emulators and AOSP builds always emit fixes
        startLegacyListeners()

        // 4. Trigger active single-shot fix requests
        requestImmediateFix()
    }

    @SuppressLint("MissingPermission")
    private fun seedFromCachedLocations() {
        val lm = locationManager
        if (lm != null) {
            val providers = listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            )
            val bestCached = providers.mapNotNull { provider ->
                runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
            }.maxByOrNull { it.time }

            if (bestCached != null) {
                emitLocation(bestCached)
            }
        }

        runCatching {
            fusedClient.lastLocation.addOnSuccessListener { loc ->
                if (loc != null) emitLocation(loc)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun requestImmediateFix() {
        if (!hasLocationPermission()) return
        seedFromCachedLocations()
        runCatching {
            fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                .addOnSuccessListener { loc ->
                    if (loc != null) emitLocation(loc)
                }
        }
        runCatching {
            fusedClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
                .addOnSuccessListener { loc ->
                    if (loc != null && _currentLocation.value == null) emitLocation(loc)
                }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLegacyListeners() {
        val lm = locationManager ?: return
        if (legacyListener != null) return
        val listener = LocationListener { loc -> emitLocation(loc) }
        legacyListener = listener
        runCatching {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    2500L,
                    2f,
                    listener,
                    Looper.getMainLooper()
                )
            }
        }
        runCatching {
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    4000L,
                    5f,
                    listener,
                    Looper.getMainLooper()
                )
            }
        }
    }

    fun stopTracking() {
        _isTracking.value = false
        fusedCallback?.let { cb ->
            runCatching { fusedClient.removeLocationUpdates(cb) }
        }
        fusedCallback = null
        legacyListener?.let { listener ->
            runCatching { locationManager?.removeUpdates(listener) }
        }
        legacyListener = null
    }

    private fun emitLocation(location: Location) {
        if (location.latitude == 0.0 && location.longitude == 0.0) return
        _currentLocation.value = GeoPoint(
            lat = location.latitude,
            lng = location.longitude,
            accuracyMeters = location.accuracy,
            speedMps = location.speed,
            bearing = location.bearing,
            timestampMs = location.time
        )
    }
}
