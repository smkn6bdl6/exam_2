package com.example.viewmodel

import android.app.Activity
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ExamPreferences
import com.example.data.ExamPreferencesRepository
import com.example.data.ExamSecurityPolicy
import com.example.security.ExamSecurityManager
import com.example.security.GeofenceCheckResult
import com.example.security.SchoolGeofenceManager
import com.example.security.SslCheckResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ViolationType(val label: String) {
    APP_BACKGROUND("Meninggalkan Aplikasi Ujian"),
    FOCUS_LOST("Kehilangan Fokus Layar"),
    SPLIT_SCREEN("Mode Layar Belah (Split Screen)"),
    UNPINNED_SCREEN("Screen Pinning Dinonaktifkan"),
    EXTERNAL_DISPLAY("Layar Eksternal / Mirroring Terdeteksi"),
    BLOCKED_NAVIGATION("Percobaan Membuka Tautan / Tab Terlarang"),
    SSL_UNTRUSTED("Sertifikat SSL Tidak Terpercaya"),
    OUTSIDE_SCHOOL_AREA("Di Luar Area Sekolah (Radius 500 m)"),
    MOCK_LOCATION("Lokasi Palsu / Fake GPS Terdeteksi"),
}

data class SecurityViolation(
    val type: ViolationType,
    val detail: String,
    val timestamp: String,
)

data class ExamSessionState(
    val isActive: Boolean = false,
    val elapsedSeconds: Long = 0L,
    val pageTitle: String = "Portal Ujian LMS SMKN 6",
    val isLoadingPage: Boolean = false,
    val loadProgress: Int = 0,
    val sslErrorDetail: String? = null,
    val pageLoadError: String? = null,
    val violationCount: Int = 0,
    val violations: List<SecurityViolation> = emptyList(),
    val isSessionLockedByViolation: Boolean = false,
    val lastBlockedBanner: String? = null,
    val reloadTrigger: Int = 0,
)

data class ExamUiState(
    val preferences: ExamPreferences = ExamPreferences(),
    val sslCheckResult: SslCheckResult = SslCheckResult.Idle,
    val geofenceCheckResult: GeofenceCheckResult = GeofenceCheckResult.Idle,
    val isNetworkConnected: Boolean = true,
    val isScreenPinned: Boolean = false,
    val isDndAccessGranted: Boolean = false,
    val isMultiWindowDetected: Boolean = false,
    val isExternalDisplayDetected: Boolean = false,
    val androidVersionLabel: String = ExamSecurityManager.getAndroidVersionLabel(),
    val examSession: ExamSessionState = ExamSessionState(),
)

sealed interface PinUpdateResult {
    data object Success : PinUpdateResult
    data class Error(val message: String) : PinUpdateResult
}

class ExamViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ExamPreferencesRepository(application.applicationContext)

    private val _uiState = MutableStateFlow(ExamUiState())
    val uiState: StateFlow<ExamUiState> = _uiState.asStateFlow()

    private var timerJob: Job? = null
    private var previousDndFilter: Int? = null
    private var lastLeaveViolationMs: Long = 0L
    private var lastMockViolationMs: Long = 0L
    private var lastOutsideViolationMs: Long = 0L

    init {
        viewModelScope.launch {
            repository.preferencesFlow.collect { prefs ->
                _uiState.update { it.copy(preferences = prefs) }
            }
        }
    }

    fun refreshDeviceSecuritySnapshot(activity: Activity?) {
        val context = getApplication<Application>().applicationContext
        val networkConnected = ExamSecurityManager.isNetworkConnected(context)
        val screenPinned = ExamSecurityManager.isScreenPinned(context)
        val dndGranted = ExamSecurityManager.hasNotificationPolicyAccess(context)
        val multiWindow = activity?.let { ExamSecurityManager.isInSplitOrMultiWindow(it) } ?: false
        val externalDisplay = ExamSecurityManager.hasExternalPresentationDisplay(context)

        _uiState.update { state ->
            state.copy(
                isNetworkConnected = networkConnected,
                isScreenPinned = screenPinned,
                isDndAccessGranted = dndGranted,
                isMultiWindowDetected = multiWindow,
                isExternalDisplayDetected = externalDisplay,
            )
        }
    }

    fun runSslAndSecurityPreflight(activity: Activity?) {
        refreshDeviceSecuritySnapshot(activity)
        _uiState.update { it.copy(sslCheckResult = SslCheckResult.Checking) }
        viewModelScope.launch {
            val result = ExamSecurityManager.verifyTrustedSslCertificate(ExamSecurityPolicy.LOGIN_PORTAL_URL)
            _uiState.update { it.copy(sslCheckResult = result) }
        }
        refreshGeofenceCheck(showLoadingIndicator = true)
    }

    fun refreshGeofenceCheck(showLoadingIndicator: Boolean = false) {
        val prefs = _uiState.value.preferences
        val context = getApplication<Application>().applicationContext
        if (!prefs.geofenceEnabled) {
            viewModelScope.launch {
                val mockDetected = SchoolGeofenceManager.isMockLocationActive(context)
                val result = if (mockDetected) {
                    GeofenceCheckResult.MockLocationDetected
                } else {
                    GeofenceCheckResult.DisabledByProctor
                }
                _uiState.update { it.copy(geofenceCheckResult = result) }
                handleActiveExamGeofenceViolations(result)
            }
            return
        }
        if (showLoadingIndicator || _uiState.value.geofenceCheckResult is GeofenceCheckResult.Idle) {
            _uiState.update { it.copy(geofenceCheckResult = GeofenceCheckResult.Checking) }
        }
        viewModelScope.launch {
            val result = SchoolGeofenceManager.verifySchoolGeofence(
                context = context,
                schoolLatitude = ExamSecurityPolicy.SCHOOL_LATITUDE,
                schoolLongitude = ExamSecurityPolicy.SCHOOL_LONGITUDE,
                radiusMeters = _uiState.value.preferences.geofenceRadiusMeters,
            )
            _uiState.update { it.copy(geofenceCheckResult = result) }
            handleActiveExamGeofenceViolations(result)
        }
    }

    private fun handleActiveExamGeofenceViolations(result: GeofenceCheckResult) {
        if (!_uiState.value.examSession.isActive) return
        val now = System.currentTimeMillis()
        when (result) {
            is GeofenceCheckResult.MockLocationDetected -> {
                if (now - lastMockViolationMs >= 10_000L) {
                    lastMockViolationMs = now
                    recordViolation(
                        ViolationType.MOCK_LOCATION,
                        "Penggunaan Fake GPS / Mock Location terdeteksi dan ditolak oleh sistem.",
                    )
                }
            }
            is GeofenceCheckResult.OutsideRadius -> {
                if (now - lastOutsideViolationMs >= 15_000L) {
                    lastOutsideViolationMs = now
                    recordViolation(
                        ViolationType.OUTSIDE_SCHOOL_AREA,
                        "Posisi terdeteksi di luar radius ${result.radiusMeters.toInt()} m area SMKN 6 Bandar Lampung.",
                    )
                }
            }
            else -> Unit
        }
    }

    fun startSafeExamSession(activity: Activity) {
        val currentState = _uiState.value
        val prefs = currentState.preferences
        if (currentState.geofenceCheckResult is GeofenceCheckResult.MockLocationDetected) {
            refreshGeofenceCheck(showLoadingIndicator = true)
            return
        }
        if (prefs.geofenceEnabled && currentState.geofenceCheckResult !is GeofenceCheckResult.WithinRadius) {
            refreshGeofenceCheck(showLoadingIndicator = true)
            return
        }

        ExamSecurityManager.setScreenCaptureBlocked(activity, true)
        ExamSecurityManager.setImmersiveExamMode(activity, true)

        if (prefs.blockNotificationsDnd && previousDndFilter == null) {
            previousDndFilter = ExamSecurityManager.enableNotificationShield(activity)
        }

        if (prefs.strictScreenPinning) {
            ExamSecurityManager.startScreenPinning(activity)
        }

        lastMockViolationMs = 0L
        lastOutsideViolationMs = 0L

        _uiState.update { state ->
            state.copy(
                examSession = ExamSessionState(
                    isActive = true,
                    elapsedSeconds = 0L,
                    isLoadingPage = true,
                ),
            )
        }

        refreshDeviceSecuritySnapshot(activity)
        startExamTimer()
    }

    fun reEngageScreenPinning(activity: Activity) {
        ExamSecurityManager.startScreenPinning(activity)
        ExamSecurityManager.setImmersiveExamMode(activity, true)
        refreshDeviceSecuritySnapshot(activity)
    }

    fun onAppFocusOrBackgroundLost(reason: ViolationType, detail: String) {
        val session = _uiState.value.examSession
        if (!session.isActive) return

        val now = System.currentTimeMillis()
        if (now - lastLeaveViolationMs < 1500L) return
        lastLeaveViolationMs = now

        recordViolation(reason, detail)
    }

    fun recordViolation(type: ViolationType, detail: String) {
        val session = _uiState.value.examSession
        if (!session.isActive) return

        val timeText = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val newViolation = SecurityViolation(type = type, detail = detail, timestamp = timeText)
        val newCount = session.violationCount + 1
        val maxAllowed = _uiState.value.preferences.maxAllowedViolations
        val shouldLock = newCount >= maxAllowed

        _uiState.update { state ->
            state.copy(
                examSession = state.examSession.copy(
                    violationCount = newCount,
                    violations = (listOf(newViolation) + state.examSession.violations).take(20),
                    isSessionLockedByViolation = state.examSession.isSessionLockedByViolation || shouldLock,
                    lastBlockedBanner = detail,
                ),
            )
        }
    }

    fun showBlockedActionNotice(message: String) {
        _uiState.update { state ->
            state.copy(
                examSession = state.examSession.copy(lastBlockedBanner = message),
            )
        }
    }

    fun dismissBlockedBanner() {
        _uiState.update { state ->
            state.copy(
                examSession = state.examSession.copy(lastBlockedBanner = null),
            )
        }
    }

    fun updateWebLoadProgress(progress: Int, isLoading: Boolean) {
        _uiState.update { state ->
            state.copy(
                examSession = state.examSession.copy(
                    loadProgress = progress,
                    isLoadingPage = isLoading,
                ),
            )
        }
    }

    fun updateWebPageTitle(title: String?) {
        if (title.isNullOrBlank()) return
        val containsHiddenHost = ExamSecurityPolicy.ALLOWED_EXAM_HOSTS.any { host ->
            title.contains(host, ignoreCase = true)
        } || title.startsWith("http", ignoreCase = true)
        val sanitized = if (containsHiddenHost) {
            "Portal Ujian Aman SMKN 6"
        } else {
            title
        }
        _uiState.update { state ->
            state.copy(
                examSession = state.examSession.copy(pageTitle = sanitized),
            )
        }
    }

    fun setWebSslError(detail: String?) {
        _uiState.update { state ->
            state.copy(
                examSession = state.examSession.copy(sslErrorDetail = detail),
            )
        }
        if (detail != null) {
            recordViolation(ViolationType.SSL_UNTRUSTED, detail)
        }
    }

    fun setWebPageError(detail: String?) {
        _uiState.update { state ->
            state.copy(
                examSession = state.examSession.copy(pageLoadError = detail),
            )
        }
    }

    fun triggerWebViewReload() {
        _uiState.update { state ->
            state.copy(
                examSession = state.examSession.copy(
                    pageLoadError = null,
                    sslErrorDetail = null,
                    reloadTrigger = state.examSession.reloadTrigger + 1,
                ),
            )
        }
    }

    fun verifyProctorPin(inputPin: String): Boolean {
        return inputPin.trim() == _uiState.value.preferences.proctorPin
    }

    fun unlockViolationWithPin(inputPin: String): Boolean {
        if (!verifyProctorPin(inputPin)) return false
        _uiState.update { state ->
            state.copy(
                examSession = state.examSession.copy(
                    isSessionLockedByViolation = false,
                    violationCount = 0,
                    lastBlockedBanner = null,
                ),
            )
        }
        return true
    }

    fun verifyExamExitPassword(inputPassword: String): Boolean {
        return inputPassword.trim() == _uiState.value.preferences.examExitPassword
    }

    fun exitExamWithPin(activity: Activity, inputPin: String): Boolean {
        if (!verifyExamExitPassword(inputPin)) return false
        endExamSession(activity)
        return true
    }

    fun endExamSession(activity: Activity) {
        timerJob?.cancel()
        timerJob = null
        ExamSecurityManager.stopScreenPinning(activity)
        ExamSecurityManager.setImmersiveExamMode(activity, false)
        ExamSecurityManager.restoreNotificationShield(activity, previousDndFilter)
        previousDndFilter = null
        // Keep FLAG_SECURE enabled across app or clear only on dashboard? Keeping FLAG_SECURE
        // on dashboard prevents leaking exam settings/PINs, or we keep it active on exam only.
        ExamSecurityManager.setScreenCaptureBlocked(activity, false)

        SchoolGeofenceManager.resetLocationHistory()
        _uiState.update { state ->
            state.copy(
                examSession = ExamSessionState(isActive = false),
            )
        }
        refreshDeviceSecuritySnapshot(activity)
    }

    fun updateProctorPin(currentPin: String, newPin: String, onResult: (PinUpdateResult) -> Unit) {
        val trimmedNew = newPin.trim()
        if (!verifyProctorPin(currentPin)) {
            onResult(PinUpdateResult.Error("PIN saat ini tidak sesuai."))
            return
        }
        if (trimmedNew.length !in ExamSecurityPolicy.MIN_PROCTOR_PIN_LENGTH..ExamSecurityPolicy.MAX_PROCTOR_PIN_LENGTH ||
            trimmedNew.any { it.isWhitespace() }
        ) {
            onResult(PinUpdateResult.Error("PIN baru harus 4–24 karakter tanpa spasi."))
            return
        }
        viewModelScope.launch {
            repository.updateProctorPin(trimmedNew)
            onResult(PinUpdateResult.Success)
        }
    }

    fun updateExamExitPassword(
        proctorPin: String,
        newPassword: String,
        onResult: (PinUpdateResult) -> Unit,
    ) {
        val trimmedNew = newPassword.trim()
        if (!verifyProctorPin(proctorPin)) {
            onResult(PinUpdateResult.Error("PIN Pengawas saat ini tidak sesuai."))
            return
        }
        if (trimmedNew.length !in ExamSecurityPolicy.MIN_PROCTOR_PIN_LENGTH..ExamSecurityPolicy.MAX_PROCTOR_PIN_LENGTH ||
            trimmedNew.any { it.isWhitespace() }
        ) {
            onResult(PinUpdateResult.Error("Password keluar harus 4–24 karakter tanpa spasi."))
            return
        }
        viewModelScope.launch {
            repository.updateExamExitPassword(trimmedNew)
            onResult(PinUpdateResult.Success)
        }
    }

    fun setStrictScreenPinning(enabled: Boolean) {
        viewModelScope.launch { repository.updateStrictScreenPinning(enabled) }
    }

    fun setBlockNotificationsDnd(enabled: Boolean) {
        viewModelScope.launch { repository.updateBlockNotificationsDnd(enabled) }
    }

    fun setMaxAllowedViolations(limit: Int) {
        viewModelScope.launch { repository.updateMaxAllowedViolations(limit) }
    }

    fun setClearSessionCache(enabled: Boolean) {
        viewModelScope.launch { repository.updateClearSessionCache(enabled) }
    }

    fun setAllowOfficialSchoolSslFallback(enabled: Boolean) {
        viewModelScope.launch { repository.updateAllowOfficialSchoolSslFallback(enabled) }
    }

    fun setGeofenceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateGeofenceEnabled(enabled)
        }
    }

    fun setGeofenceRadiusMeters(radiusMeters: Int) {
        viewModelScope.launch {
            repository.updateGeofenceRadiusMeters(radiusMeters)
        }
    }

    private fun startExamTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (true) {
                delay(1000L)
                _uiState.update { state ->
                    if (!state.examSession.isActive || state.examSession.isSessionLockedByViolation) {
                        state
                    } else {
                        state.copy(
                            examSession = state.examSession.copy(
                                elapsedSeconds = state.examSession.elapsedSeconds + 1L,
                            ),
                        )
                    }
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
    }
}
