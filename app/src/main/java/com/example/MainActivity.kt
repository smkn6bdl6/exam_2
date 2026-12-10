package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.data.ExamSecurityPolicy
import com.example.security.ExamSecurityManager
import com.example.ui.components.ProctorPinDialog
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.ExamBrowserScreen
import com.example.ui.screens.ProctorSettingsScreen
import com.example.ui.screens.SecurityReadinessScreen
import com.example.ui.theme.ExamSmkn6Theme
import com.example.viewmodel.ExamViewModel
import com.example.viewmodel.ViolationType

object ExamRoutes {
    const val DASHBOARD = "dashboard"
    const val READINESS = "security_readiness"
    const val EXAM_BROWSER = "exam_browser"
    const val PROCTOR_SETTINGS = "proctor_settings"
}

class MainActivity : ComponentActivity() {

    private val examViewModel: ExamViewModel by viewModels()
    private var examStartGraceTimestampMs: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            ExamSmkn6Theme {
                val uiState by examViewModel.uiState.collectAsStateWithLifecycle()
                val navController = rememberNavController()
                var showProctorSettingsGate by remember { mutableStateOf(false) }
                var proctorGateError by remember { mutableStateOf<String?>(null) }

                NavHost(
                    navController = navController,
                    startDestination = ExamRoutes.DASHBOARD,
                ) {
                    composable(ExamRoutes.DASHBOARD) {
                        DashboardScreen(
                            uiState = uiState,
                            onStartExamReadiness = {
                                navController.navigate(ExamRoutes.READINESS)
                            },
                            onOpenProctorSettings = {
                                proctorGateError = null
                                showProctorSettingsGate = true
                            },
                        )
                    }

                    composable(ExamRoutes.READINESS) {
                        SecurityReadinessScreen(
                            uiState = uiState,
                            onRunPreflight = {
                                examViewModel.runSslAndSecurityPreflight(this@MainActivity)
                            },
                            onRefreshSnapshot = {
                                examViewModel.refreshDeviceSecuritySnapshot(this@MainActivity)
                            },
                            onRefreshGeofence = {
                                examViewModel.refreshGeofenceCheck(showLoadingIndicator = true)
                            },
                            onBack = {
                                navController.popBackStack()
                            },
                            onLaunchSafeExam = {
                                examStartGraceTimestampMs = System.currentTimeMillis()
                                examViewModel.startSafeExamSession(this@MainActivity)
                                navController.navigate(ExamRoutes.EXAM_BROWSER) {
                                    popUpTo(ExamRoutes.DASHBOARD) { inclusive = false }
                                    launchSingleTop = true
                                }
                            },
                        )
                    }

                    composable(ExamRoutes.EXAM_BROWSER) {
                        ExamBrowserScreen(
                            uiState = uiState,
                            onRefreshSnapshot = {
                                examViewModel.refreshDeviceSecuritySnapshot(this@MainActivity)
                            },
                            onRefreshGeofence = {
                                examViewModel.refreshGeofenceCheck(showLoadingIndicator = false)
                            },
                            onReEngagePinning = { activity ->
                                examStartGraceTimestampMs = System.currentTimeMillis()
                                examViewModel.reEngageScreenPinning(activity)
                            },
                            onRecordViolation = { type, detail ->
                                examViewModel.recordViolation(type, detail)
                            },
                            onBlockedNotice = { msg ->
                                examViewModel.showBlockedActionNotice(msg)
                            },
                            onDismissBanner = {
                                examViewModel.dismissBlockedBanner()
                            },
                            onProgressChanged = { progress, loading ->
                                examViewModel.updateWebLoadProgress(progress, loading)
                            },
                            onTitleChanged = { title ->
                                examViewModel.updateWebPageTitle(title)
                            },
                            onSslError = { detail ->
                                examViewModel.setWebSslError(detail)
                            },
                            onPageError = { detail ->
                                examViewModel.setWebPageError(detail)
                            },
                            onTriggerReload = {
                                examViewModel.triggerWebViewReload()
                            },
                            onUnlockViolation = { pin ->
                                examViewModel.unlockViolationWithPin(pin)
                            },
                            onExitExamWithPin = { activity, pin ->
                                val success = examViewModel.exitExamWithPin(activity, pin)
                                if (success) {
                                    navController.popBackStack(ExamRoutes.DASHBOARD, inclusive = false)
                                }
                                success
                            },
                        )
                    }

                    composable(ExamRoutes.PROCTOR_SETTINGS) {
                        ProctorSettingsScreen(
                            uiState = uiState,
                            onBack = { navController.popBackStack() },
                            onToggleStrictPinning = { examViewModel.setStrictScreenPinning(it) },
                            onToggleDndBlocking = { examViewModel.setBlockNotificationsDnd(it) },
                            onToggleClearCache = { examViewModel.setClearSessionCache(it) },
                            onToggleAllowSchoolSslFallback = { examViewModel.setAllowOfficialSchoolSslFallback(it) },
                            onToggleGeofenceEnabled = { examViewModel.setGeofenceEnabled(it) },
                            onSetGeofenceRadiusMeters = { examViewModel.setGeofenceRadiusMeters(it) },
                            onSetMaxViolations = { examViewModel.setMaxAllowedViolations(it) },
                            onUpdateProctorPin = { current, next, onResult ->
                                examViewModel.updateProctorPin(current, next, onResult)
                            },
                            onUpdateExitPassword = { proctorPin, nextPass, onResult ->
                                examViewModel.updateExamExitPassword(proctorPin, nextPass, onResult)
                            },
                        )
                    }
                }

                if (showProctorSettingsGate) {
                    ProctorPinDialog(
                        title = "Akses Pengawas",
                        subtitle = "Masukkan PIN Pengawas untuk mengakses konfigurasi keamanan ujian.",
                        confirmLabel = "Masuk",
                        isError = proctorGateError != null,
                        errorMessage = proctorGateError,
                        onDismiss = { showProctorSettingsGate = false },
                        onConfirm = { entered ->
                            if (examViewModel.verifyProctorPin(entered)) {
                                showProctorSettingsGate = false
                                navController.navigate(ExamRoutes.PROCTOR_SETTINGS)
                            } else {
                                proctorGateError = "PIN Pengawas salah."
                            }
                        },
                    )
                }
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val withinPinGrace = System.currentTimeMillis() - examStartGraceTimestampMs < 5000L
        if (examViewModel.uiState.value.examSession.isActive && !withinPinGrace) {
            examViewModel.onAppFocusOrBackgroundLost(
                ViolationType.APP_BACKGROUND,
                "Siswa menekan Home / Recent Apps saat ujian berlangsung.",
            )
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        val active = examViewModel.uiState.value.examSession.isActive
        if (!active) return

        if (hasFocus) {
            ExamSecurityManager.setImmersiveExamMode(this, true)
            examViewModel.refreshDeviceSecuritySnapshot(this)
        } else {
            val withinPinGrace = System.currentTimeMillis() - examStartGraceTimestampMs < 5000L
            if (!withinPinGrace) {
                examViewModel.onAppFocusOrBackgroundLost(
                    ViolationType.FOCUS_LOST,
                    "Fokus layar teralihkan (panel notifikasi / jendela sistem).",
                )
            }
        }
    }
}
