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
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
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

data class LocationSample(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val timeMs: Long,
    val isMock: Boolean,
)

object SchoolGeofenceManager {

    private const val EARTH_RADIUS_METERS = 6_371_000.0
    private const val RECENT_LOCATION_MAX_AGE_MS = 180_000L
    private const val PROVIDER_DISCREPANCY_BASE_METERS = 3_000.0
    private const val TELEPORT_MIN_DISTANCE_METERS = 1_500.0
    private const val TELEPORT_MAX_SPEED_MPS = 120.0 // ~432 km/h

    @Volatile
    private var lastVerifiedSample: LocationSample? = null

    fun resetLocationHistory() {
        lastVerifiedSample = null
    }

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
        val systemMockFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            location.isMock
        } else {
            location.isFromMockProvider
        }
        if (systemMockFlag) return true

        val extras = location.extras
        if (extras != null) {
            if (extras.getBoolean("mockLocation", false) ||
                extras.getBoolean("isMock", false) ||
                extras.getBoolean("mock", false)
            ) {
                return true
            }
        }
        return false
    }

    @Suppress("DEPRECATION")
    fun isLegacyMockSettingEnabled(context: Context): Boolean {
        return runCatching {
            Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ALLOW_MOCK_LOCATION,
            ) == "1"
        }.getOrDefault(false)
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

    /**
     * Detects suspicious large discrepancies between GPS and Network location providers
     * recorded within 60 seconds of each other.
     */
    fun hasProviderDiscrepancy(
        gpsSample: LocationSample?,
        networkSample: LocationSample?,
    ): Boolean {
        if (gpsSample == null || networkSample == null) return false
        if (abs(gpsSample.timeMs - networkSample.timeMs) > 60_000L) return false
        if (networkSample.accuracyMeters > 1_500f) return false

        val separation = calculateDistanceMeters(
            lat1 = gpsSample.latitude,
            lon1 = gpsSample.longitude,
            lat2 = networkSample.latitude,
            lon2 = networkSample.longitude,
        )
        val allowedThreshold = PROVIDER_DISCREPANCY_BASE_METERS +
            gpsSample.accuracyMeters.toDouble() +
            networkSample.accuracyMeters.toDouble()
        return separation > allowedThreshold
    }

    /**
     * Detects impossible instantaneous location jumps indicative of GPS spoofing.
     */
    fun isTeleportationAnomaly(
        previous: LocationSample?,
        current: LocationSample,
    ): Boolean {
        if (previous == null) return false
        if (previous.accuracyMeters > 250f || current.accuracyMeters > 250f) return false

        val elapsedMs = current.timeMs - previous.timeMs
        if (elapsedMs !in 1_000L..60_000L) return false

        val distance = calculateDistanceMeters(
            lat1 = previous.latitude,
            lon1 = previous.longitude,
            lat2 = current.latitude,
            lon2 = current.longitude,
        )
        val elapsedSeconds = elapsedMs / 1000.0
        val maxPlausibleDistance = max(
            TELEPORT_MIN_DISTANCE_METERS,
            elapsedSeconds * TELEPORT_MAX_SPEED_MPS,
        )
        return distance > maxPlausibleDistance
    }

    /**
     * Checks whether Fake GPS / Mock Location is active even when radius geofencing is relaxed.
     */
    suspend fun isMockLocationActive(context: Context): Boolean {
        if (isLegacyMockSettingEnabled(context)) return true
        if (!hasLocationPermission(context) || !isLocationServiceEnabled(context)) return false
        val snapshot = collectLocationSnapshot(context)
        return snapshot.isMockDetected
    }

    suspend fun verifySchoolGeofence(
        context: Context,
        schoolLatitude: Double = ExamSecurityPolicy.SCHOOL_LATITUDE,
        schoolLongitude: Double = ExamSecurityPolicy.SCHOOL_LONGITUDE,
        radiusMeters: Double = ExamSecurityPolicy.SCHOOL_GEOFENCE_RADIUS_METERS,
    ): GeofenceCheckResult {
        if (isLegacyMockSettingEnabled(context)) {
            return GeofenceCheckResult.MockLocationDetected
        }
        if (!hasLocationPermission(context)) {
            return GeofenceCheckResult.PermissionRequired
        }
        if (!isLocationServiceEnabled(context)) {
            return GeofenceCheckResult.GpsDisabled
        }

        val snapshot = collectLocationSnapshot(context)
        if (snapshot.isMockDetected) {
            return GeofenceCheckResult.MockLocationDetected
        }

        val location = snapshot.bestLocation
            ?: return GeofenceCheckResult.SignalUnavailable(
                "Sinyal GPS belum terdeteksi. Pastikan GPS aktif dan coba muat ulang lokasi.",
            )

        val currentSample = location.toSample(isMock = false)
        if (isTeleportationAnomaly(lastVerifiedSample, currentSample)) {
            return GeofenceCheckResult.MockLocationDetected
        }
        lastVerifiedSample = currentSample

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

    private data class LocationSnapshot(
        val bestLocation: Location?,
        val isMockDetected: Boolean,
    )

    @SuppressLint("MissingPermission")
    private suspend fun collectLocationSnapshot(context: Context): LocationSnapshot =
        withContext(Dispatchers.IO) {
            val fusedClient = LocationServices.getFusedLocationProviderClient(context)
            val cts = CancellationTokenSource()

            val freshLocation = withTimeoutOrNull(7000L) {
                runCatching {
                    fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
                        .awaitNullable()
                }.getOrNull()
            }

            val fusedLast = withTimeoutOrNull(2500L) {
                runCatching { fusedClient.lastLocation.awaitNullable() }.getOrNull()
            }

            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            val gpsLast = runCatching { lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
            val netLast = runCatching { lm?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
            val passiveLast = runCatching { lm?.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER) }.getOrNull()

            val allCandidates = listOfNotNull(freshLocation, fusedLast, gpsLast, netLast, passiveLast)

            // Reject immediately if ANY recent provider or the fresh fix reports mock location
            val anyMockFlagged = allCandidates.any { candidate ->
                isMockLocation(candidate) && (candidate === freshLocation || isRecentLocation(candidate))
            }
            if (anyMockFlagged) {
                return@withContext LocationSnapshot(
                    bestLocation = null,
                    isMockDetected = true,
                )
            }

            val gpsSample = gpsLast?.takeIf(::isRecentLocation)?.toSample(isMock = false)
            val netSample = netLast?.takeIf(::isRecentLocation)?.toSample(isMock = false)
            if (hasProviderDiscrepancy(gpsSample, netSample)) {
                return@withContext LocationSnapshot(
                    bestLocation = null,
                    isMockDetected = true,
                )
            }

            val best = freshLocation
                ?: allCandidates
                    .filter(::isRecentLocation)
                    .minByOrNull { it.accuracy }
                ?: allCandidates.maxByOrNull { it.time }

            LocationSnapshot(
                bestLocation = best,
                isMockDetected = false,
            )
        }

    private fun Location.toSample(isMock: Boolean): LocationSample = LocationSample(
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = accuracy,
        timeMs = time,
        isMock = isMock,
    )

    private fun isRecentLocation(location: Location): Boolean {
        val ageMs = System.currentTimeMillis() - location.time
        return ageMs in 0..RECENT_LOCATION_MAX_AGE_MS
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
