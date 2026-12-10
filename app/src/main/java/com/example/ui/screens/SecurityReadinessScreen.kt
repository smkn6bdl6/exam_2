package com.example.ui.screens

import android.Manifest
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.ExamSecurityPolicy
import com.example.security.ExamSecurityManager
import com.example.security.GeofenceCheckResult
import com.example.security.SchoolGeofenceManager
import com.example.security.SslCheckResult
import com.example.ui.components.GeofenceVerificationCard
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.AlertCrimsonContainer
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.GoldContainer
import com.example.ui.theme.OnAlertCrimsonContainer
import com.example.ui.theme.OnGoldContainer
import com.example.ui.theme.OnSafeEmeraldContainer
import com.example.ui.theme.SafeEmerald
import com.example.ui.theme.SafeEmeraldContainer
import com.example.viewmodel.ExamUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecurityReadinessScreen(
    uiState: ExamUiState,
    onRunPreflight: () -> Unit,
    onRefreshSnapshot: () -> Unit,
    onRefreshGeofence: () -> Unit,
    onBack: () -> Unit,
    onLaunchSafeExam: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        onRefreshGeofence()
    }

    LaunchedEffect(Unit) {
        onRunPreflight()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshSnapshot()
                onRefreshGeofence()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val sslBlocked = uiState.sslCheckResult is SslCheckResult.Untrusted &&
        !uiState.preferences.allowOfficialSchoolSslFallback
    val mockLocationBlocked = uiState.geofenceCheckResult is GeofenceCheckResult.MockLocationDetected
    val geofenceAllowed = !mockLocationBlocked &&
        (!uiState.preferences.geofenceEnabled || uiState.geofenceCheckResult is GeofenceCheckResult.WithinRadius)
    val canStartExam = !uiState.isMultiWindowDetected &&
        !uiState.isExternalDisplayDetected &&
        !sslBlocked &&
        geofenceAllowed &&
        uiState.sslCheckResult !is SslCheckResult.Checking

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Pemeriksaan Mode Aman") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("readiness_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Kembali ke Dashboard",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onRunPreflight,
                        modifier = Modifier.testTag("recheck_ssl_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Periksa Ulang Keamanan",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 1. SSL Verification Card
                SslVerificationCard(
                    sslResult = uiState.sslCheckResult,
                    allowSchoolSslFallback = uiState.preferences.allowOfficialSchoolSslFallback,
                    onRetry = onRunPreflight,
                )

                // 2. School Geofence Verification Card (500m radius)
                GeofenceVerificationCard(
                    geofenceResult = uiState.geofenceCheckResult,
                    radiusMeters = uiState.preferences.geofenceRadiusMeters,
                    onRequestLocationPermission = {
                        locationPermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                            ),
                        )
                    },
                    onOpenLocationSettings = {
                        SchoolGeofenceManager.openLocationSettings(context)
                    },
                    onRetryLocationCheck = onRefreshGeofence,
                )

                // 2. Notification Blocker / DND Access Card
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.NotificationsOff,
                                contentDescription = null,
                                tint = if (uiState.isDndAccessGranted) SafeEmerald else GoldAccent,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Pemblokir Notifikasi (Mode Jangan Ganggu)",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = if (uiState.isDndAccessGranted) {
                                        "Izin aktif — seluruh notifikasi masuk dibisukan otomatis selama ujian."
                                    } else {
                                        "Aktifkan izin Jangan Ganggu agar notifikasi chat/telepon tidak muncul saat ujian."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        if (!uiState.isDndAccessGranted) {
                            OutlinedButton(
                                onClick = { ExamSecurityManager.openNotificationPolicySettings(context) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("grant_dnd_permission_button"),
                            ) {
                                Text("Beri Izin Blokir Notifikasi")
                            }
                        }
                    }
                }

                // 3. Hardware & Anti-Cheat Pre-flight Checks
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Kesiapan Perangkat Anti-Cheat",
                            style = MaterialTheme.typography.titleSmall,
                        )

                        ReadinessCheckRow(
                            title = "Layar Penuh & Anti Split-Screen",
                            detail = if (uiState.isMultiWindowDetected) {
                                "Matikan mode layar belah (split screen) sebelum ujian dimulai."
                            } else {
                                "Perangkat berada dalam mode layar penuh tunggal."
                            },
                            isOk = !uiState.isMultiWindowDetected,
                        )

                        ReadinessCheckRow(
                            title = "Deteksi Layar Eksternal / Cast",
                            detail = if (uiState.isExternalDisplayDetected) {
                                "Putuskan koneksi screen mirroring / proyektor / kabel layar eksternal."
                            } else {
                                "Tidak ada proyeksi layar atau mirroring eksternal."
                            },
                            isOk = !uiState.isExternalDisplayDetected,
                        )

                        ReadinessCheckRow(
                            title = "Anti-Screenshot & Rekam Layar",
                            detail = "FLAG_SECURE akan diaktifkan otomatis begitu ujian dimulai.",
                            isOk = true,
                        )

                        ReadinessCheckRow(
                            title = "Lock Screen Pin & Kunci Navigasi",
                            detail = if (uiState.preferences.strictScreenPinning) {
                                "Saat diminta sistem, pilih 'Sematkan / Pin' agar aplikasi lain terkunci."
                            } else {
                                "Pengawas menonaktifkan wajib pin layar (kunci navigasi tetap aktif)."
                            },
                            isOk = true,
                        )
                    }
                }

                if (mockLocationBlocked) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = AlertCrimsonContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("fake_gps_rejected_banner"),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Error,
                                contentDescription = null,
                                tint = OnAlertCrimsonContainer,
                            )
                            Text(
                                text = "Akses ujian ditolak oleh sistem: Lokasi palsu (Fake GPS / Mock Location) terdeteksi. Nonaktifkan Fake GPS untuk melanjutkan.",
                                style = MaterialTheme.typography.bodySmall,
                                color = OnAlertCrimsonContainer,
                            )
                        }
                    }
                } else if (uiState.preferences.geofenceEnabled &&
                    uiState.geofenceCheckResult is GeofenceCheckResult.OutsideRadius
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = AlertCrimsonContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Error,
                                contentDescription = null,
                                tint = OnAlertCrimsonContainer,
                            )
                            Text(
                                text = "Akses ujian ditolak karena posisi berada di luar radius area SMKN 6 Bandar Lampung.",
                                style = MaterialTheme.typography.bodySmall,
                                color = OnAlertCrimsonContainer,
                            )
                        }
                    }
                }

                if (sslBlocked) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = AlertCrimsonContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Error,
                                contentDescription = null,
                                tint = OnAlertCrimsonContainer,
                            )
                            Text(
                                text = "Akses ujian diblokir karena sertifikat SSL portal tidak terpercaya.",
                                style = MaterialTheme.typography.bodySmall,
                                color = OnAlertCrimsonContainer,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = {
                        activity?.let { onLaunchSafeExam() }
                    },
                    enabled = canStartExam,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SafeEmerald,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("launch_safe_exam_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.PushPin,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Aktifkan Mode Aman & Buka Login LMS",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun SslVerificationCard(
    sslResult: SslCheckResult,
    allowSchoolSslFallback: Boolean,
    onRetry: () -> Unit,
) {
    val (containerColor, contentColor, titleText) = when (sslResult) {
        is SslCheckResult.Trusted -> Triple(
            SafeEmeraldContainer,
            OnSafeEmeraldContainer,
            "Sertifikat SSL Terpercaya",
        )
        is SslCheckResult.Untrusted -> if (allowSchoolSslFallback) {
            Triple(
                GoldContainer,
                OnGoldContainer,
                "Mode Kompatibilitas SSL Portal Resmi",
            )
        } else {
            Triple(
                AlertCrimsonContainer,
                OnAlertCrimsonContainer,
                "Sertifikat SSL Ditolak",
            )
        }
        is SslCheckResult.Offline -> Triple(
            GoldContainer,
            OnGoldContainer,
            "Server Belum Terjangkau",
        )
        else -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            "Memeriksa Sertifikat SSL…",
        )
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (sslResult) {
                    is SslCheckResult.Checking, is SslCheckResult.Idle -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = contentColor,
                        )
                    }
                    is SslCheckResult.Trusted -> {
                        Icon(
                            imageVector = Icons.Filled.VerifiedUser,
                            contentDescription = null,
                            tint = contentColor,
                        )
                    }
                    is SslCheckResult.Untrusted -> {
                        Icon(
                            imageVector = Icons.Filled.Error,
                            contentDescription = null,
                            tint = contentColor,
                        )
                    }
                    is SslCheckResult.Offline -> {
                        Icon(
                            imageVector = Icons.Filled.Warning,
                            contentDescription = null,
                            tint = contentColor,
                        )
                    }
                }
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleMedium,
                    color = contentColor,
                )
            }

            Text(
                text = "Portal Resmi LMS SMKN 6 (Koneksi Tersembunyi)",
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
            )

            when (sslResult) {
                is SslCheckResult.Trusted -> {
                    Text(
                        text = "Penerbit: ${sslResult.issuer}\nBerlaku hingga: ${sslResult.validUntil}\nSHA-256: ${sslResult.sha256Fingerprint}",
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                    )
                }
                is SslCheckResult.Untrusted -> {
                    val message = if (allowSchoolSslFallback) {
                        "${sslResult.reason}. Mode kompatibilitas SSL portal sekolah aktif agar halaman login tersembunyi tetap dapat dibuka."
                    } else {
                        sslResult.reason
                    }
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                    )
                }
                is SslCheckResult.Offline -> {
                    Text(
                        text = "${sslResult.reason}. Anda tetap dapat membuka halaman login untuk mencoba koneksi ulang di WebView aman.",
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                    )
                    OutlinedButton(
                        onClick = onRetry,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Coba Cek SSL Lagi", color = contentColor)
                    }
                }
                else -> {
                    Text(
                        text = "Memverifikasi rantai sertifikat TLS sistem untuk portal ujian resmi…",
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReadinessCheckRow(
    title: String,
    detail: String,
    isOk: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = if (isOk) Icons.Filled.CheckCircle else Icons.Filled.Error,
            contentDescription = null,
            tint = if (isOk) SafeEmerald else AlertCrimson,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
