package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.security.GeofenceCheckResult
import com.example.ui.theme.AlertCrimsonContainer
import com.example.ui.theme.GoldContainer
import com.example.ui.theme.OnAlertCrimsonContainer
import com.example.ui.theme.OnGoldContainer
import com.example.ui.theme.OnSafeEmeraldContainer
import com.example.ui.theme.SafeEmeraldContainer
import kotlin.math.roundToInt

@Composable
fun GeofenceVerificationCard(
    geofenceResult: GeofenceCheckResult,
    radiusMeters: Double,
    onRequestLocationPermission: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onRetryLocationCheck: () -> Unit,
) {
    val (containerColor, contentColor, titleText) = when (geofenceResult) {
        is GeofenceCheckResult.WithinRadius -> Triple(
            SafeEmeraldContainer,
            OnSafeEmeraldContainer,
            "Lokasi Dalam Area Sekolah",
        )
        is GeofenceCheckResult.DisabledByProctor -> Triple(
            GoldContainer,
            OnGoldContainer,
            "Pembatasan Lokasi Dinonaktifkan",
        )
        is GeofenceCheckResult.OutsideRadius,
        is GeofenceCheckResult.MockLocationDetected,
        -> Triple(
            AlertCrimsonContainer,
            OnAlertCrimsonContainer,
            if (geofenceResult is GeofenceCheckResult.MockLocationDetected) {
                "Akses Ditolak: Fake GPS Terdeteksi"
            } else {
                "Di Luar Area Sekolah (Radius ${radiusMeters.roundToInt()} m)"
            },
        )
        is GeofenceCheckResult.PermissionRequired,
        is GeofenceCheckResult.GpsDisabled,
        is GeofenceCheckResult.SignalUnavailable,
        -> Triple(
            GoldContainer,
            OnGoldContainer,
            "Verifikasi Lokasi SMKN 6 Diperlukan",
        )
        is GeofenceCheckResult.Checking, is GeofenceCheckResult.Idle -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            "Memeriksa Posisi GPS Sekolah…",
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
                when (geofenceResult) {
                    is GeofenceCheckResult.Checking, is GeofenceCheckResult.Idle -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = contentColor,
                        )
                    }
                    is GeofenceCheckResult.WithinRadius -> {
                        Icon(
                            imageVector = Icons.Filled.LocationOn,
                            contentDescription = null,
                            tint = contentColor,
                        )
                    }
                    is GeofenceCheckResult.OutsideRadius,
                    is GeofenceCheckResult.MockLocationDetected,
                    -> {
                        Icon(
                            imageVector = Icons.Filled.Error,
                            contentDescription = null,
                            tint = contentColor,
                        )
                    }
                    is GeofenceCheckResult.GpsDisabled,
                    is GeofenceCheckResult.PermissionRequired,
                    -> {
                        Icon(
                            imageVector = Icons.Filled.LocationOff,
                            contentDescription = null,
                            tint = contentColor,
                        )
                    }
                    else -> {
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
                text = "Zona Ujian: SMKN 6 Bandar Lampung • Radius ${radiusMeters.roundToInt()} Meter",
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
            )

            when (geofenceResult) {
                is GeofenceCheckResult.WithinRadius -> {
                    Text(
                        text = "Jarak Anda sekitar ${geofenceResult.distanceMeters.roundToInt()} m dari titik sekolah (akurasi ±${geofenceResult.accuracyMeters.roundToInt()} m). Anda diizinkan mengikuti ujian.",
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                    )
                }
                is GeofenceCheckResult.OutsideRadius -> {
                    Text(
                        text = "Jarak terukur ${geofenceResult.distanceMeters.roundToInt()} m dari sekolah (batas maksimal ${geofenceResult.radiusMeters.roundToInt()} m). Pindah ke dalam area SMKN 6 Bandar Lampung lalu periksa ulang.",
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                    )
                    OutlinedButton(
                        onClick = onRetryLocationCheck,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("retry_location_button"),
                    ) {
                        Text("Periksa Lokasi Ulang", color = contentColor)
                    }
                }
                is GeofenceCheckResult.MockLocationDetected -> {
                    Text(
                        text = "Sistem aplikasi menolak akses ujian karena terdeteksi Lokasi Palsu (Fake GPS / Mock Location). Matikan aplikasi Fake GPS lalu periksa ulang.",
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                    )
                    OutlinedButton(
                        onClick = onRetryLocationCheck,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("retry_location_button"),
                    ) {
                        Text("Periksa Lokasi Ulang", color = contentColor)
                    }
                }
                is GeofenceCheckResult.PermissionRequired -> {
                    Text(
                        text = "Berikan izin lokasi akurat agar aplikasi dapat memastikan Anda berada di area SMKN 6 Bandar Lampung.",
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                    )
                    Button(
                        onClick = onRequestLocationPermission,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = contentColor),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("grant_location_permission_button"),
                    ) {
                        Text("Izinkan Akses Lokasi")
                    }
                }
                is GeofenceCheckResult.GpsDisabled -> {
                    Text(
                        text = "GPS / Layanan Lokasi perangkat belum aktif. Aktifkan lokasi terlebih dahulu untuk memulai ujian.",
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                    )
                    Button(
                        onClick = onOpenLocationSettings,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = contentColor),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_location_settings_button"),
                    ) {
                        Text("Aktifkan GPS Perangkat")
                    }
                }
                is GeofenceCheckResult.SignalUnavailable -> {
                    Text(
                        text = geofenceResult.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                    )
                    OutlinedButton(
                        onClick = onRetryLocationCheck,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("retry_location_button"),
                    ) {
                        Text("Deteksi Lokasi Ulang", color = contentColor)
                    }
                }
                is GeofenceCheckResult.DisabledByProctor -> {
                    Text(
                        text = "Pengawas menonaktifkan pembatasan radius lokasi untuk sesi ini.",
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                    )
                }
                else -> {
                    Text(
                        text = "Mengambil koordinat GPS untuk memverifikasi jarak ke kampus SMKN 6 Bandar Lampung…",
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                    )
                }
            }
        }
    }
}
