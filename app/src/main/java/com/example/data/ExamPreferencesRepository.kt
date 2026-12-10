package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.examDataStore: DataStore<Preferences> by preferencesDataStore(name = "exam_smkn6_prefs")

object ExamSecurityPolicy {
    const val LOGIN_PORTAL_URL = "https://lms.smkn6-bdl.sch.id"
    const val HIDDEN_DASHBOARD_HOST = "lms.smkn6-bdl.sch.id"
    val ALLOWED_EXAM_HOSTS = setOf("smkn6-bdl.sch.id", "smkn6bdl.sch.id")
    const val DEFAULT_PROCTOR_PIN = "Esemk4_6"
    const val DEFAULT_EXAM_EXIT_PASSWORD = "10809707"
    const val MIN_PROCTOR_PIN_LENGTH = 4
    const val MAX_PROCTOR_PIN_LENGTH = 24
    const val SCHOOL_LATITUDE = -5.472111
    const val SCHOOL_LONGITUDE = 105.245624
    const val SCHOOL_GEOFENCE_RADIUS_METERS = 500.0
}

data class ExamPreferences(
    val proctorPin: String = ExamSecurityPolicy.DEFAULT_PROCTOR_PIN,
    val examExitPassword: String = ExamSecurityPolicy.DEFAULT_EXAM_EXIT_PASSWORD,
    val strictScreenPinning: Boolean = true,
    val blockNotificationsDnd: Boolean = true,
    val strictSslVerification: Boolean = true,
    val allowOfficialSchoolSslFallback: Boolean = true,
    val maxAllowedViolations: Int = 3,
    val clearSessionCacheOnStart: Boolean = true,
    val geofenceEnabled: Boolean = true,
    val geofenceRadiusMeters: Double = ExamSecurityPolicy.SCHOOL_GEOFENCE_RADIUS_METERS,
)

class ExamPreferencesRepository(private val context: Context) {

    private object Keys {
        val PROCTOR_PIN = stringPreferencesKey("proctor_pin")
        val EXAM_EXIT_PASSWORD = stringPreferencesKey("exam_exit_password")
        val STRICT_SCREEN_PINNING = booleanPreferencesKey("strict_screen_pinning")
        val BLOCK_NOTIFICATIONS_DND = booleanPreferencesKey("block_notifications_dnd")
        val STRICT_SSL_VERIFICATION = booleanPreferencesKey("strict_ssl_verification")
        val ALLOW_SCHOOL_SSL_FALLBACK = booleanPreferencesKey("allow_school_ssl_fallback")
        val MAX_ALLOWED_VIOLATIONS = intPreferencesKey("max_allowed_violations")
        val CLEAR_SESSION_CACHE = booleanPreferencesKey("clear_session_cache")
        val GEOFENCE_ENABLED = booleanPreferencesKey("geofence_enabled")
        val GEOFENCE_RADIUS_METERS = intPreferencesKey("geofence_radius_meters")
    }

    val preferencesFlow: Flow<ExamPreferences> = context.examDataStore.data.map { prefs ->
        ExamPreferences(
            proctorPin = prefs[Keys.PROCTOR_PIN] ?: ExamSecurityPolicy.DEFAULT_PROCTOR_PIN,
            examExitPassword = prefs[Keys.EXAM_EXIT_PASSWORD]
                ?: ExamSecurityPolicy.DEFAULT_EXAM_EXIT_PASSWORD,
            strictScreenPinning = prefs[Keys.STRICT_SCREEN_PINNING] ?: true,
            blockNotificationsDnd = prefs[Keys.BLOCK_NOTIFICATIONS_DND] ?: true,
            strictSslVerification = prefs[Keys.STRICT_SSL_VERIFICATION] ?: true,
            allowOfficialSchoolSslFallback = prefs[Keys.ALLOW_SCHOOL_SSL_FALLBACK] ?: true,
            maxAllowedViolations = (prefs[Keys.MAX_ALLOWED_VIOLATIONS] ?: 3).coerceIn(1, 5),
            clearSessionCacheOnStart = prefs[Keys.CLEAR_SESSION_CACHE] ?: true,
            geofenceEnabled = prefs[Keys.GEOFENCE_ENABLED] ?: true,
            geofenceRadiusMeters = (prefs[Keys.GEOFENCE_RADIUS_METERS] ?: 500)
                .coerceIn(100, 2000)
                .toDouble(),
        )
    }

    suspend fun updateProctorPin(newPin: String) {
        context.examDataStore.edit { prefs ->
            prefs[Keys.PROCTOR_PIN] = newPin
        }
    }

    suspend fun updateStrictScreenPinning(enabled: Boolean) {
        context.examDataStore.edit { prefs ->
            prefs[Keys.STRICT_SCREEN_PINNING] = enabled
        }
    }

    suspend fun updateBlockNotificationsDnd(enabled: Boolean) {
        context.examDataStore.edit { prefs ->
            prefs[Keys.BLOCK_NOTIFICATIONS_DND] = enabled
        }
    }

    suspend fun updateMaxAllowedViolations(limit: Int) {
        context.examDataStore.edit { prefs ->
            prefs[Keys.MAX_ALLOWED_VIOLATIONS] = limit.coerceIn(1, 5)
        }
    }

    suspend fun updateClearSessionCache(enabled: Boolean) {
        context.examDataStore.edit { prefs ->
            prefs[Keys.CLEAR_SESSION_CACHE] = enabled
        }
    }

    suspend fun updateAllowOfficialSchoolSslFallback(enabled: Boolean) {
        context.examDataStore.edit { prefs ->
            prefs[Keys.ALLOW_SCHOOL_SSL_FALLBACK] = enabled
        }
    }

    suspend fun updateExamExitPassword(newPassword: String) {
        context.examDataStore.edit { prefs ->
            prefs[Keys.EXAM_EXIT_PASSWORD] = newPassword
        }
    }

    suspend fun updateGeofenceEnabled(enabled: Boolean) {
        context.examDataStore.edit { prefs ->
            prefs[Keys.GEOFENCE_ENABLED] = enabled
        }
    }

    suspend fun updateGeofenceRadiusMeters(radiusMeters: Int) {
        context.examDataStore.edit { prefs ->
            prefs[Keys.GEOFENCE_RADIUS_METERS] = radiusMeters.coerceIn(100, 2000)
        }
    }
}
