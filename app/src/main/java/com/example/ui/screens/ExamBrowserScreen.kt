package com.example.ui.screens

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.ExamSecurityPolicy
import com.example.security.ExamSecurityManager
import com.example.security.GeofenceCheckResult
import com.example.security.SchoolGeofenceManager
import com.example.ui.components.ProctorPinDialog
import com.example.ui.components.formatElapsedSeconds
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.AlertCrimsonContainer
import com.example.ui.theme.GoldBright
import com.example.ui.theme.NavyDeep
import com.example.ui.theme.OnAlertCrimsonContainer
import com.example.ui.theme.SafeEmerald
import com.example.viewmodel.ExamUiState
import com.example.viewmodel.ViolationType
import kotlinx.coroutines.delay

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ExamBrowserScreen(
    uiState: ExamUiState,
    onRefreshSnapshot: () -> Unit,
    onRefreshGeofence: () -> Unit,
    onReEngagePinning: (Activity) -> Unit,
    onRecordViolation: (ViolationType, String) -> Unit,
    onBlockedNotice: (String) -> Unit,
    onDismissBanner: () -> Unit,
    onProgressChanged: (Int, Boolean) -> Unit,
    onTitleChanged: (String?) -> Unit,
    onSslError: (String?) -> Unit,
    onPageError: (String?) -> Unit,
    onTriggerReload: () -> Unit,
    onUnlockViolation: (String) -> Boolean,
    onExitExamWithPin: (Activity, String) -> Boolean,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val session = uiState.examSession

    var showExitPinDialog by remember { mutableStateOf(false) }
    var exitPinError by remember { mutableStateOf<String?>(null) }
    var showUnlockViolationDialog by remember { mutableStateOf(false) }
    var unlockPinError by remember { mutableStateOf<String?>(null) }
    var lastPinGraceStartMs by remember { mutableStateOf(System.currentTimeMillis()) }

    // Hard-lock system Back navigation so students cannot return to Dashboard/Home
    BackHandler(enabled = true) {
        onBlockedNotice("Navigasi kembali dikunci selama ujian. Gunakan tombol Keluar Ujian dengan PIN Pengawas.")
    }

    // Monitor lifecycle backgrounding attempts (Requirement 4: prevent leaving app during exam)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    activity?.let { ExamSecurityManager.setImmersiveExamMode(it, true) }
                    onRefreshSnapshot()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    val withinPinGrace = System.currentTimeMillis() - lastPinGraceStartMs < 5000L
                    if (session.isActive && !withinPinGrace) {
                        onRecordViolation(
                            ViolationType.APP_BACKGROUND,
                            "Terdeteksi percobaan meninggalkan aplikasi ujian.",
                        )
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Continuous anti-cheat polling for Screen Pinning, Multi-Window, External Displays, and School Geofence
    LaunchedEffect(session.isActive, uiState.preferences.geofenceEnabled) {
        var tickCount = 0
        while (session.isActive) {
            onRefreshSnapshot()
            activity?.let { act ->
                if (ExamSecurityManager.isInSplitOrMultiWindow(act)) {
                    onRecordViolation(
                        ViolationType.SPLIT_SCREEN,
                        "Mode layar belah (split screen) terdeteksi dan diblokir.",
                    )
                }
            }
            if (uiState.preferences.geofenceEnabled && tickCount % 10 == 0) {
                onRefreshGeofence()
            }
            tickCount++
            delay(1500L)
        }
    }

    // Auto-dismiss transient blocked action banner after 4 seconds
    LaunchedEffect(session.lastBlockedBanner) {
        if (session.lastBlockedBanner != null) {
            delay(4000L)
            onDismissBanner()
        }
    }

    val requiresScreenPinOverlay = uiState.preferences.strictScreenPinning &&
        !uiState.isScreenPinned &&
        (System.currentTimeMillis() - lastPinGraceStartMs > 2500L)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NavyDeep),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Compact Locked Security HUD Bar (no editable URL, hides dashboard route)
            Surface(
                color = NavyDeep,
                contentColor = Color.White,
                tonalElevation = 4.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .displayCutoutPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = "Koneksi SSL Aman",
                        tint = SafeEmerald,
                        modifier = Modifier.size(18.dp),
                    )

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = session.pageTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Mode Aman • SSL Terpercaya • ${formatElapsedSeconds(session.elapsedSeconds)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (session.violationCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = AlertCrimson,
                        ) {
                            Text(
                                text = "${session.violationCount}/${uiState.preferences.maxAllowedViolations}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }

                    IconButton(
                        onClick = onTriggerReload,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("exam_reload_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Muat Ulang Halaman Ujian",
                            tint = Color.White,
                        )
                    }

                    Button(
                        onClick = {
                            exitPinError = null
                            showExitPinDialog = true
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AlertCrimson,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("exam_exit_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Keluar",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            if (session.isLoadingPage) {
                LinearProgressIndicator(
                    progress = { (session.loadProgress / 100f).coerceIn(0.05f, 1f) },
                    color = GoldBright,
                    trackColor = NavyDeep,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                )
            }

            AnimatedVisibility(visible = session.lastBlockedBanner != null) {
                Surface(
                    color = AlertCrimsonContainer,
                    contentColor = OnAlertCrimsonContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Block,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = session.lastBlockedBanner.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            // Hardened WebView Container
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color.White),
            ) {
                HardenedExamWebView(
                    reloadTrigger = session.reloadTrigger,
                    clearCacheOnInit = uiState.preferences.clearSessionCacheOnStart,
                    allowOfficialSchoolSslFallback = uiState.preferences.allowOfficialSchoolSslFallback,
                    onProgressChanged = onProgressChanged,
                    onTitleChanged = onTitleChanged,
                    onSslError = onSslError,
                    onPageError = onPageError,
                    onBlockedNavigation = { url ->
                        onRecordViolation(
                            ViolationType.BLOCKED_NAVIGATION,
                            "Navigasi ke tautan/tab eksternal diblokir oleh Mode Aman.",
                        )
                    },
                )

                // WebView Error Fallback (Offline or SSL Untrusted)
                if (session.sslErrorDetail != null) {
                    SecurityBlockingOverlay(
                        icon = Icons.Filled.Error,
                        accentColor = AlertCrimson,
                        title = "Koneksi SSL Diblokir",
                        message = session.sslErrorDetail,
                        primaryActionLabel = "Muat Ulang Portal",
                        onPrimaryAction = onTriggerReload,
                        secondaryActionLabel = "Keluar (PIN Pengawas)",
                        onSecondaryAction = {
                            exitPinError = null
                            showExitPinDialog = true
                        },
                    )
                } else if (session.pageLoadError != null) {
                    SecurityBlockingOverlay(
                        icon = Icons.Filled.Warning,
                        accentColor = NavyDeep,
                        title = "Halaman Login LMS Belum Terjangkau",
                        message = "${session.pageLoadError}\n\nPastikan perangkat terhubung ke jaringan internet atau Wi-Fi sekolah.",
                        primaryActionLabel = "Coba Muat Ulang",
                        onPrimaryAction = onTriggerReload,
                        secondaryActionLabel = "Keluar (PIN Pengawas)",
                        onSecondaryAction = {
                            exitPinError = null
                            showExitPinDialog = true
                        },
                    )
                }
            }
        }

        // Priority Anti-Cheat Overlays (cover entire exam screen)
        when {
            session.isSessionLockedByViolation -> {
                SecurityBlockingOverlay(
                    icon = Icons.Filled.Lock,
                    accentColor = AlertCrimson,
                    title = "Ujian Dikunci (Pelanggaran Keamanan)",
                    message = "Sistem mendeteksi ${session.violationCount}x percobaan pelanggaran (keluar aplikasi / split screen / tautan terlarang). Panggil pengawas untuk membuka kunci ujian.",
                    primaryActionLabel = "Buka Kunci dengan PIN Pengawas",
                    onPrimaryAction = {
                        unlockPinError = null
                        showUnlockViolationDialog = true
                    },
                    secondaryActionLabel = "Keluar Ujian (PIN Pengawas)",
                    onSecondaryAction = {
                        exitPinError = null
                        showExitPinDialog = true
                    },
                )
            }

            uiState.isMultiWindowDetected -> {
                SecurityBlockingOverlay(
                    icon = Icons.Filled.Block,
                    accentColor = AlertCrimson,
                    title = "Mode Split-Screen Dilarang",
                    message = "Kembalikan aplikasi ke tampilan layar penuh tunggal untuk melanjutkan ujian.",
                    primaryActionLabel = "Periksa Kembali",
                    onPrimaryAction = onRefreshSnapshot,
                    secondaryActionLabel = "Keluar Ujian",
                    onSecondaryAction = {
                        exitPinError = null
                        showExitPinDialog = true
                    },
                )
            }

            uiState.isExternalDisplayDetected -> {
                SecurityBlockingOverlay(
                    icon = Icons.Filled.Block,
                    accentColor = AlertCrimson,
                    title = "Layar Eksternal / Mirroring Terdeteksi",
                    message = "Putuskan kabel HDMI, screen cast, atau layar eksternal untuk melanjutkan ujian.",
                    primaryActionLabel = "Periksa Kembali",
                    onPrimaryAction = onRefreshSnapshot,
                    secondaryActionLabel = "Keluar Ujian",
                    onSecondaryAction = {
                        exitPinError = null
                        showExitPinDialog = true
                    },
                )
            }

            requiresScreenPinOverlay -> {
                SecurityBlockingOverlay(
                    icon = Icons.Filled.PushPin,
                    accentColor = NavyDeep,
                    title = "Lock Screen Pin Wajib Aktif",
                    message = "Aktifkan penyematan layar (Screen Pinning) agar siswa tidak dapat membuka aplikasi lain atau mengakses notifikasi selama ujian.",
                    primaryActionLabel = "Aktifkan Lock Screen Pin",
                    onPrimaryAction = {
                        lastPinGraceStartMs = System.currentTimeMillis()
                        activity?.let { onReEngagePinning(it) }
                    },
                    secondaryActionLabel = "Keluar Ujian",
                    onSecondaryAction = {
                        exitPinError = null
                        showExitPinDialog = true
                    },
                )
            }

            uiState.preferences.geofenceEnabled &&
                uiState.geofenceCheckResult is GeofenceCheckResult.MockLocationDetected -> {
                SecurityBlockingOverlay(
                    icon = Icons.Filled.Block,
                    accentColor = AlertCrimson,
                    title = "Lokasi Palsu (Fake GPS) Terdeteksi",
                    message = "Nonaktifkan aplikasi Fake GPS / Mock Location agar Anda dapat melanjutkan ujian di area SMKN 6 Bandar Lampung.",
                    primaryActionLabel = "Periksa Lokasi Ulang",
                    onPrimaryAction = onRefreshGeofence,
                    secondaryActionLabel = "Keluar Ujian",
                    onSecondaryAction = {
                        exitPinError = null
                        showExitPinDialog = true
                    },
                )
            }

            uiState.preferences.geofenceEnabled &&
                uiState.geofenceCheckResult is GeofenceCheckResult.OutsideRadius -> {
                val outside = uiState.geofenceCheckResult
                SecurityBlockingOverlay(
                    icon = Icons.Filled.Block,
                    accentColor = AlertCrimson,
                    title = "Di Luar Radius Area Sekolah",
                    message = "Posisi Anda terdeteksi ${outside.distanceMeters.toInt()} meter dari SMKN 6 Bandar Lampung (batas maksimal ${outside.radiusMeters.toInt()} meter). Kembali ke area sekolah untuk melanjutkan ujian.",
                    primaryActionLabel = "Periksa Lokasi Ulang",
                    onPrimaryAction = onRefreshGeofence,
                    secondaryActionLabel = "Keluar Ujian",
                    onSecondaryAction = {
                        exitPinError = null
                        showExitPinDialog = true
                    },
                )
            }

            uiState.preferences.geofenceEnabled &&
                uiState.geofenceCheckResult is GeofenceCheckResult.GpsDisabled -> {
                SecurityBlockingOverlay(
                    icon = Icons.Filled.Warning,
                    accentColor = AlertCrimson,
                    title = "GPS Dinonaktifkan Saat Ujian",
                    message = "Aktifkan kembali GPS perangkat agar sistem dapat memverifikasi posisi Anda di area SMKN 6 Bandar Lampung.",
                    primaryActionLabel = "Buka Pengaturan GPS",
                    onPrimaryAction = { SchoolGeofenceManager.openLocationSettings(context) },
                    secondaryActionLabel = "Keluar Ujian",
                    onSecondaryAction = {
                        exitPinError = null
                        showExitPinDialog = true
                    },
                )
            }
        }
    }

    if (showExitPinDialog) {
        ProctorPinDialog(
            title = "Keluar dari Mode Ujian",
            subtitle = "Masukkan password keluar untuk melepas Lock Screen Pin dan kembali ke Dashboard.",
            confirmLabel = "Buka & Keluar",
            inputLabel = "Password Keluar Ujian",
            isError = exitPinError != null,
            errorMessage = exitPinError,
            onDismiss = { showExitPinDialog = false },
            onConfirm = { enteredPin ->
                val act = activity ?: return@ProctorPinDialog
                if (onExitExamWithPin(act, enteredPin)) {
                    showExitPinDialog = false
                } else {
                    exitPinError = "Password keluar salah."
                }
            },
        )
    }

    if (showUnlockViolationDialog) {
        ProctorPinDialog(
            title = "Buka Kunci Sesi Ujian",
            subtitle = "Khusus Pengawas: masukkan PIN untuk mereset peringatan pelanggaran dan melanjutkan ujian siswa.",
            confirmLabel = "Buka Kunci",
            isError = unlockPinError != null,
            errorMessage = unlockPinError,
            onDismiss = { showUnlockViolationDialog = false },
            onConfirm = { enteredPin ->
                if (onUnlockViolation(enteredPin)) {
                    showUnlockViolationDialog = false
                } else {
                    unlockPinError = "PIN Pengawas salah."
                }
            },
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun HardenedExamWebView(
    reloadTrigger: Int,
    clearCacheOnInit: Boolean,
    allowOfficialSchoolSslFallback: Boolean,
    onProgressChanged: (Int, Boolean) -> Unit,
    onTitleChanged: (String?) -> Unit,
    onSslError: (String?) -> Unit,
    onPageError: (String?) -> Unit,
    onBlockedNavigation: (String) -> Unit,
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pendingSchoolSslPrompt by remember { mutableStateOf<Pair<SslErrorHandler, String>?>(null) }
    val currentAllowSchoolSslFallback by rememberUpdatedState(allowOfficialSchoolSslFallback)

    LaunchedEffect(reloadTrigger) {
        if (reloadTrigger > 0) {
            val webView = webViewRef ?: return@LaunchedEffect
            val currentUrl = webView.url
            if (ExamSecurityManager.isUrlAllowedForExam(currentUrl)) {
                webView.reload()
            } else {
                webView.loadUrl(ExamSecurityPolicy.LOGIN_PORTAL_URL)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
        }
    }

    AndroidView(
        modifier = Modifier
            .fillMaxSize()
            .testTag("exam_webview"),
        factory = { context ->
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                if (clearCacheOnInit) {
                    removeSessionCookies(null)
                    flush()
                }
            }
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                // Disable long-press copy/share/search menu during exam
                isLongClickable = false
                isHapticFeedbackEnabled = false
                setOnLongClickListener { true }

                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    setSupportMultipleWindows(false)
                    javaScriptCanOpenWindowsAutomatically = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    setSupportZoom(true)
                    builtInZoomControls = true
                    displayZoomControls = false
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    if (clearCacheOnInit) {
                        cacheMode = WebSettings.LOAD_NO_CACHE
                    }
                }

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        onProgressChanged(newProgress, newProgress < 100)
                    }

                    override fun onReceivedTitle(view: WebView?, title: String?) {
                        onTitleChanged(title)
                    }

                    // Strictly block opening new tabs/windows (Anti Tab Baru)
                    override fun onCreateWindow(
                        view: WebView?,
                        isDialog: Boolean,
                        isUserGesture: Boolean,
                        resultMsg: Message?,
                    ): Boolean {
                        onBlockedNavigation("new_window")
                        return false
                    }
                }

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val url = request?.url?.toString()
                        return if (ExamSecurityManager.isUrlAllowedForExam(url)) {
                            false
                        } else {
                            onBlockedNavigation(url.orEmpty())
                            true
                        }
                    }

                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        onPageError(null)
                        onSslError(null)
                        onProgressChanged(10, true)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        onProgressChanged(100, false)
                    }

                    override fun onReceivedSslError(
                        view: WebView?,
                        handler: SslErrorHandler?,
                        error: SslError?,
                    ) {
                        val targetUrl = error?.url?.takeIf { it.isNotBlank() } ?: view?.url
                        val isOfficialSchoolUrl = ExamSecurityManager.isUrlAllowedForExam(targetUrl)
                        val isMainFrame = error?.url.isNullOrBlank() ||
                            view?.url.isNullOrBlank() ||
                            error?.url == view?.url
                        val primaryError = when (error?.primaryError) {
                            SslError.SSL_EXPIRED -> "Sertifikat SSL server sudah kedaluwarsa."
                            SslError.SSL_IDMISMATCH -> "Nama domain sertifikat SSL tidak cocok."
                            SslError.SSL_UNTRUSTED -> "Otoritas penerbit sertifikat SSL tidak dikenali sistem perangkat."
                            SslError.SSL_NOTYETVALID -> "Sertifikat SSL belum berlaku."
                            else -> "Sertifikat SSL portal sekolah memerlukan persetujuan kompatibilitas."
                        }

                        if (handler == null) {
                            if (isMainFrame) onSslError(primaryError)
                            return
                        }

                        if (!isOfficialSchoolUrl) {
                            handler.cancel()
                            if (isMainFrame) {
                                onSslError(primaryError)
                            }
                            return
                        }

                        if (currentAllowSchoolSslFallback) {
                            // Izinkan khusus portal resmi SMKN 6 agar halaman login tersembunyi dapat terbuka
                            onSslError(null)
                            handler.proceed()
                        } else if (isMainFrame && pendingSchoolSslPrompt == null) {
                            pendingSchoolSslPrompt = handler to primaryError
                        } else {
                            handler.proceed()
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?,
                    ) {
                        if (request?.isForMainFrame == true) {
                            onPageError(
                                error?.description?.toString()
                                    ?: "Gagal memuat halaman portal ujian.",
                            )
                        }
                    }
                }

                if (clearCacheOnInit) {
                    clearCache(true)
                }
                loadUrl(ExamSecurityPolicy.LOGIN_PORTAL_URL)
                webViewRef = this
            }
        },
    )

    val sslPrompt = pendingSchoolSslPrompt
    if (sslPrompt != null) {
        val (handler, reason) = sslPrompt
        SecurityBlockingOverlay(
            icon = Icons.Filled.Security,
            accentColor = NavyDeep,
            title = "Konfirmasi Sertifikat SSL Portal",
            message = "$reason\n\nLanjutkan membuka halaman login resmi SMKN 6 Bandar Lampung?",
            primaryActionLabel = "Lanjutkan ke Halaman Login",
            onPrimaryAction = {
                pendingSchoolSslPrompt = null
                onSslError(null)
                handler.proceed()
            },
            secondaryActionLabel = "Batalkan",
            onSecondaryAction = {
                pendingSchoolSslPrompt = null
                handler.cancel()
                onSslError(reason)
            },
        )
    }
}

@Composable
private fun SecurityBlockingOverlay(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accentColor: Color,
    title: String,
    message: String,
    primaryActionLabel: String,
    onPrimaryAction: () -> Unit,
    secondaryActionLabel: String,
    onSecondaryAction: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xF507111E))
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier.widthIn(max = 440.dp),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = accentColor.copy(alpha = 0.14f),
                    modifier = Modifier.size(64.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }

                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )

                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(6.dp))

                Button(
                    onClick = onPrimaryAction,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("security_overlay_primary_button"),
                ) {
                    Text(primaryActionLabel)
                }

                OutlinedButton(
                    onClick = onSecondaryAction,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("security_overlay_secondary_button"),
                ) {
                    Text(secondaryActionLabel)
                }
            }
        }
    }
}
