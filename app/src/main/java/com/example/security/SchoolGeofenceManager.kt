package com.example.security

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.data.ExamSecurityPolicy
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

sealed interface GeofenceCheckResult {
    data object Idle : GeofenceCheckResult
    data object Checking : GeofenceCheckResult
    data object DisabledByProctor : GeofenceCheckResult
    data object PermissionRequired : GeofenceCheckResult
    data object GpsDisabled : GeofenceCheckResult
    data object MockLocationDetected : GeofenceCheckResult
    data class SignalUnavailable(val reason: String) : GeofenceCheckResult
    data class WithinRadius(
        val distanceMeters: Double,
        val accuracyMeters: Float,
        val radiusMeters: Double,
    ) : GeofenceCheckResult

    data class OutsideRadius(
        val distanceMeters: Double,
        val accuracyMeters: Float,
        val radiusMeters: Double,
    ) : GeofenceCheckResult
}

object SchoolGeofenceManager {

    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun hasLocationPermission(context: Context): Boolean {
        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return fineGranted || coarseGranted
    }

    fun isLocationServiceEnabled(context: Context): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            @Suppress("DEPRECATION")
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    fun openLocationSettings(context: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    @Suppress("DEPRECATION")
    fun isMockLocation(location: Location): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            location.isMock
        } else {
            location.isFromMockProvider
        }
    }

    /**
     * Pure-Kotlin Haversine great-circle distance in meters.
     */
    fun calculateDistanceMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)

        val a = sin(dLat / 2).pow(2) +
            cos(rLat1) * cos(rLat2) * sin(dLon / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_METERS * c
    }

    suspend fun verifySchoolGeofence(
        context: Context,
        schoolLatitude: Double = ExamSecurityPolicy.SCHOOL_LATITUDE,
        schoolLongitude: Double = ExamSecurityPolicy.SCHOOL_LONGITUDE,
        radiusMeters: Double = ExamSecurityPolicy.SCHOOL_GEOFENCE_RADIUS_METERS,
    ): GeofenceCheckResult {
        if (!hasLocationPermission(context)) {
            return GeofenceCheckResult.PermissionRequired
        }
        if (!isLocationServiceEnabled(context)) {
            return GeofenceCheckResult.GpsDisabled
        }

        val location = fetchCurrentLocation(context)
            ?: return GeofenceCheckResult.SignalUnavailable(
                "Sinyal GPS belum terdeteksi. Pastikan GPS aktif dan coba muat ulang lokasi.",
            )

        if (isMockLocation(location)) {
            return GeofenceCheckResult.MockLocationDetected
        }

        val distance = calculateDistanceMeters(
            lat1 = location.latitude,
            lon1 = location.longitude,
            lat2 = schoolLatitude,
            lon2 = schoolLongitude,
        )

        return if (distance <= radiusMeters) {
            GeofenceCheckResult.WithinRadius(
                distanceMeters = distance,
                accuracyMeters = location.accuracy,
                radiusMeters = radiusMeters,
            )
        } else {
            GeofenceCheckResult.OutsideRadius(
                distanceMeters = distance,
                accuracyMeters = location.accuracy,
                radiusMeters = radiusMeters,
            )
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchCurrentLocation(context: Context): Location? =
        withContext(Dispatchers.IO) {
            val fusedClient = LocationServices.getFusedLocationProviderClient(context)
            val cts = CancellationTokenSource()

            val freshLocation = withTimeoutOrNull(7000L) {
                runCatching {
                    fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
                        .awaitNullable()
                }.getOrNull()
            }
            if (freshLocation != null) return@withContext freshLocation

            val fusedLast = withTimeoutOrNull(2500L) {
                runCatching { fusedClient.lastLocation.awaitNullable() }.getOrNull()
            }
            if (fusedLast != null && isRecentLocation(fusedLast)) {
                return@withContext fusedLast
            }

            // Fallback to platform LocationManager when Google Play Services is unavailable
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            val gpsLast = runCatching { lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
            val netLast = runCatching { lm?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()

            listOfNotNull(fusedLast, gpsLast, netLast)
                .filter { isRecentLocation(it) }
                .minByOrNull { it.accuracy }
                ?: listOfNotNull(fusedLast, gpsLast, netLast).maxByOrNull { it.time }
        }

    private fun isRecentLocation(location: Location): Boolean {
        val ageMs = System.currentTimeMillis() - location.time
        return ageMs in 0..180_000L
    }

    private suspend fun <T> Task<T>.awaitNullable(): T? =
        suspendCancellableCoroutine { cont ->
            addOnSuccessListener { result ->
                if (cont.isActive) cont.resume(result)
            }
            addOnFailureListener {
                if (cont.isActive) cont.resume(null)
            }
            addOnCanceledListener {
                if (cont.isActive) cont.resume(null)
            }
        }
}
