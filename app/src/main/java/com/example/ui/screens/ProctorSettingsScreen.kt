package com.example.ui.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.ExamSecurityPolicy
import com.example.security.ExamSecurityManager
import com.example.ui.theme.SafeEmerald
import com.example.viewmodel.ExamUiState
import com.example.viewmodel.PinUpdateResult

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProctorSettingsScreen(
    uiState: ExamUiState,
    onBack: () -> Unit,
    onToggleStrictPinning: (Boolean) -> Unit,
    onToggleDndBlocking: (Boolean) -> Unit,
    onToggleClearCache: (Boolean) -> Unit,
    onToggleAllowSchoolSslFallback: (Boolean) -> Unit,
    onToggleGeofenceEnabled: (Boolean) -> Unit,
    onSetGeofenceRadiusMeters: (Int) -> Unit,
    onSetMaxViolations: (Int) -> Unit,
    onUpdateProctorPin: (String, String, (PinUpdateResult) -> Unit) -> Unit,
    onUpdateExitPassword: (String, String, (PinUpdateResult) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val prefs = uiState.preferences

    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var pinFeedback by remember { mutableStateOf<String?>(null) }
    var pinFeedbackIsError by remember { mutableStateOf(false) }

    var proctorPinForExit by remember { mutableStateOf("") }
    var newExitPassword by remember { mutableStateOf("") }
    var exitPassFeedback by remember { mutableStateOf<String?>(null) }
    var exitPassFeedbackIsError by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Pengaturan Pengawas") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Kembali",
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
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Policy Switches
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = "Kebijakan Mode Aman Ujian",
                            style = MaterialTheme.typography.titleMedium,
                        )

                        SettingToggleRow(
                            icon = Icons.Filled.PushPin,
                            title = "Wajib Lock Screen Pin",
                            subtitle = "Kunci layar aplikasi saat ujian agar siswa tidak membuka aplikasi lain.",
                            checked = prefs.strictScreenPinning,
                            onCheckedChange = onToggleStrictPinning,
                            tag = "toggle_strict_pinning",
                        )

                        SettingToggleRow(
                            icon = Icons.Filled.NotificationsOff,
                            title = "Blokir Notifikasi (Mode DND)",
                            subtitle = "Aktifkan Jangan Ganggu otomatis selama sesi ujian berlangsung.",
                            checked = prefs.blockNotificationsDnd,
                            onCheckedChange = onToggleDndBlocking,
                            tag = "toggle_dnd_blocking",
                        )

                        if (!uiState.isDndAccessGranted) {
                            OutlinedButton(
                                onClick = { ExamSecurityManager.openNotificationPolicySettings(context) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Buka Izin Jangan Ganggu Android")
                            }
                        }

                        SettingToggleRow(
                            icon = Icons.Filled.Security,
                            title = "Bersihkan Cache Saat Mulai Ujian",
                            subtitle = "Menghapus sesi dan cache browser sebelum login LMS dimulai.",
                            checked = prefs.clearSessionCacheOnStart,
                            onCheckedChange = onToggleClearCache,
                            tag = "toggle_clear_cache",
                        )

                        SettingToggleRow(
                            icon = Icons.Filled.Security,
                            title = "Kompatibilitas SSL Portal Sekolah",
                            subtitle = "Izinkan membuka halaman login resmi sekolah jika sertifikat server belum dikenali CA bawaan perangkat.",
                            checked = prefs.allowOfficialSchoolSslFallback,
                            onCheckedChange = onToggleAllowSchoolSslFallback,
                            tag = "toggle_school_ssl_fallback",
                        )

                        SettingToggleRow(
                            icon = Icons.Filled.LocationOn,
                            title = "Batasi Lokasi Area SMKN 6",
                            subtitle = "Siswa wajib berada dalam radius area sekolah (${ExamSecurityPolicy.SCHOOL_LATITUDE}, ${ExamSecurityPolicy.SCHOOL_LONGITUDE}).",
                            checked = prefs.geofenceEnabled,
                            onCheckedChange = onToggleGeofenceEnabled,
                            tag = "toggle_geofence_enabled",
                        )

                        if (prefs.geofenceEnabled) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Radius Area Sekolah",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    listOf(250, 500, 1000).forEach { meters ->
                                        FilterChip(
                                            selected = prefs.geofenceRadiusMeters.toInt() == meters,
                                            onClick = { onSetGeofenceRadiusMeters(meters) },
                                            label = { Text("${meters} m") },
                                        )
                                    }
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Batas Pelanggaran Sebelum Kunci Sesi",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                listOf(1, 2, 3, 5).forEach { count ->
                                    FilterChip(
                                        selected = prefs.maxAllowedViolations == count,
                                        onClick = { onSetMaxViolations(count) },
                                        label = { Text("${count}x") },
                                    )
                                }
                            }
                        }
                    }
                }

                // Change Proctor PIN Card
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Key,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Ubah PIN Pengawas",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }

                        OutlinedTextField(
                            value = currentPin,
                            onValueChange = { if (it.length <= 24 && it.none(Char::isWhitespace)) currentPin = it },
                            label = { Text("PIN Saat Ini") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("current_pin_input"),
                        )

                        OutlinedTextField(
                            value = newPin,
                            onValueChange = { if (it.length <= 24 && it.none(Char::isWhitespace)) newPin = it },
                            label = { Text("PIN Baru (4–24 karakter tanpa spasi)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("new_pin_input"),
                        )

                        if (pinFeedback != null) {
                            Text(
                                text = pinFeedback.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (pinFeedbackIsError) MaterialTheme.colorScheme.error else SafeEmerald,
                            )
                        }

                        Button(
                            onClick = {
                                onUpdateProctorPin(currentPin, newPin) { result ->
                                    when (result) {
                                        is PinUpdateResult.Success -> {
                                            pinFeedbackIsError = false
                                            pinFeedback = "PIN Pengawas berhasil diperbarui."
                                            currentPin = ""
                                            newPin = ""
                                        }
                                        is PinUpdateResult.Error -> {
                                            pinFeedbackIsError = true
                                            pinFeedback = result.message
                                        }
                                    }
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("save_pin_button"),
                        ) {
                            Text("Simpan PIN Baru")
                        }
                    }
                }

                // Change Exit Password Card
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Key,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Ubah Password Tombol Exit",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }

                        OutlinedTextField(
                            value = proctorPinForExit,
                            onValueChange = { if (it.length <= 24 && it.none(Char::isWhitespace)) proctorPinForExit = it },
                            label = { Text("PIN Pengawas Saat Ini") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("exit_pass_proctor_pin_input"),
                        )

                        OutlinedTextField(
                            value = newExitPassword,
                            onValueChange = { if (it.length <= 24 && it.none(Char::isWhitespace)) newExitPassword = it },
                            label = { Text("Password Exit Baru (4–24 karakter tanpa spasi)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("new_exit_password_input"),
                        )

                        if (exitPassFeedback != null) {
                            Text(
                                text = exitPassFeedback.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (exitPassFeedbackIsError) MaterialTheme.colorScheme.error else SafeEmerald,
                            )
                        }

                        Button(
                            onClick = {
                                onUpdateExitPassword(proctorPinForExit, newExitPassword) { result ->
                                    when (result) {
                                        is PinUpdateResult.Success -> {
                                            exitPassFeedbackIsError = false
                                            exitPassFeedback = "Password tombol exit berhasil diperbarui."
                                            proctorPinForExit = ""
                                            newExitPassword = ""
                                        }
                                        is PinUpdateResult.Error -> {
                                            exitPassFeedbackIsError = true
                                            exitPassFeedback = result.message
                                        }
                                    }
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("save_exit_password_button"),
                        ) {
                            Text("Simpan Password Exit")
                        }
                    }
                }

                // Audit Info Card
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Informasi Keamanan Sistem",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "• Portal Login: Koneksi SSL tersembunyi ke Portal Resmi LMS SMKN 6\n" +
                                "• Perlindungan Dashboard: Alamat portal disembunyikan & difilter dari UI siswa\n" +
                                "• Lokasi Ujian: ${ExamSecurityPolicy.SCHOOL_LATITUDE}, ${ExamSecurityPolicy.SCHOOL_LONGITUDE} (Radius ${prefs.geofenceRadiusMeters.toInt()} m)\n" +
                                "• Perlindungan Layar: FLAG_SECURE aktif saat ujian\n" +
                                "• Sertifikat SSL: Hanya CA terpercaya sistem (HTTP diblokir)\n" +
                                "• Dukungan OS: Android 7.0 (API 24) – ${uiState.androidVersionLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag),
        )
    }
}
