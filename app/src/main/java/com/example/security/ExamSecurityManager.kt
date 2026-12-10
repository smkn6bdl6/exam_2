package com.example.security

import android.app.Activity
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import android.view.Display
import android.view.View
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.data.ExamSecurityPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException

sealed interface SslCheckResult {
    data object Idle : SslCheckResult
    data object Checking : SslCheckResult
    data class Trusted(
        val host: String,
        val issuer: String,
        val subject: String,
        val validUntil: String,
        val sha256Fingerprint: String,
        val protocol: String,
    ) : SslCheckResult

    data class Untrusted(val reason: String) : SslCheckResult
    data class Offline(val reason: String) : SslCheckResult
}

object ExamSecurityManager {

    /**
     * Validates URL against strict exam policy:
     * - HTTPS only
     * - Explicitly blocks hidden dashboard host (lms.smkn6-bdl.sch.id)
     * - Allows only official portal host (lms.smkn6bdl.sch.id)
     */
    fun isUrlAllowedForExam(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false

        if (scheme != "https") return false
        if (host == ExamSecurityPolicy.HIDDEN_DASHBOARD_HOST ||
            host.endsWith(".${ExamSecurityPolicy.HIDDEN_DASHBOARD_HOST}")
        ) {
            return false
        }

        return host == ExamSecurityPolicy.ALLOWED_EXAM_HOST ||
            host.endsWith(".${ExamSecurityPolicy.ALLOWED_EXAM_HOST}")
    }

    /**
     * Enables or disables FLAG_SECURE to block screenshots, screen recording,
     * wireless casting capture, and Recent Apps preview thumbnails (Android 7+).
     */
    fun setScreenCaptureBlocked(activity: Activity, blocked: Boolean) {
        if (blocked) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    /**
     * Configures immersive fullscreen anti-cheat mode across Android 7 (API 24) to Android 16 (API 36).
     */
    @Suppress("DEPRECATION")
    fun setImmersiveExamMode(activity: Activity, enabled: Boolean) {
        val window = activity.window
        val controller = WindowCompat.getInsetsController(window, window.decorView)

        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                window.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_FULLSCREEN
                    )
            }
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller.show(WindowInsetsCompat.Type.systemBars())

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
            }
        }
    }

    /**
     * Engages Android Screen Pinning (Lock Task Mode) available since API 21 (Android 7+ compatible).
     */
    fun startScreenPinning(activity: Activity): Boolean {
        return runCatching {
            if (!isScreenPinned(activity)) {
                activity.startLockTask()
            }
            true
        }.getOrDefault(false)
    }

    fun stopScreenPinning(activity: Activity) {
        runCatching {
            if (isScreenPinned(activity)) {
                activity.stopLockTask()
            }
        }
    }

    fun isScreenPinned(context: Context): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        return am.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
    }

    fun isInSplitOrMultiWindow(activity: Activity): Boolean {
        return activity.isInMultiWindowMode || activity.isInPictureInPictureMode
    }

    fun hasExternalPresentationDisplay(context: Context): Boolean {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return false
        val presentationDisplays = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
        if (presentationDisplays.isNotEmpty()) return true
        return dm.displays.any { it.displayId != Display.DEFAULT_DISPLAY }
    }

    fun hasNotificationPolicyAccess(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return false
        return nm.isNotificationPolicyAccessGranted
    }

    fun openNotificationPolicySettings(context: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    /**
     * Silences notifications using Do Not Disturb during active exam if policy access is granted.
     * Returns the previous interruption filter so it can be restored when exam ends.
     */
    fun enableNotificationShield(context: Context): Int? {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return null
        if (!nm.isNotificationPolicyAccessGranted) return null
        return runCatching {
            val previous = nm.currentInterruptionFilter
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
            previous
        }.getOrNull()
    }

    fun restoreNotificationShield(context: Context, previousFilter: Int?) {
        if (previousFilter == null) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        if (!nm.isNotificationPolicyAccessGranted) return
        runCatching {
            nm.setInterruptionFilter(previousFilter)
        }
    }

    fun isNetworkConnected(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun getAndroidVersionLabel(): String {
        return "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
    }

    /**
     * Performs a real TLS handshake check against the official LMS portal URL
     * using Android's system CA trust anchors and NetworkSecurityConfig.
     */
    suspend fun verifyTrustedSslCertificate(targetUrl: String = ExamSecurityPolicy.LOGIN_PORTAL_URL): SslCheckResult =
        withContext(Dispatchers.IO) {
            var connection: HttpsURLConnection? = null
            try {
                val url = URL(targetUrl)
                connection = (url.openConnection() as HttpsURLConnection).apply {
                    requestMethod = "HEAD"
                    connectTimeout = 7000
                    readTimeout = 7000
                    instanceFollowRedirects = false
                }
                connection.connect()

                val certs = connection.serverCertificates
                val x509 = certs.firstOrNull() as? X509Certificate
                    ?: return@withContext SslCheckResult.Untrusted("Server tidak menyertakan sertifikat X.509 yang valid.")

                x509.checkValidity()

                val sha256 = MessageDigest.getInstance("SHA-256")
                    .digest(x509.encoded)
                    .joinToString(":") { byte -> "%02X".format(byte) }

                val dateFormat = SimpleDateFormat("dd MMM yyyy", Locale("id", "ID"))
                val validUntil = dateFormat.format(x509.notAfter)
                val issuer = extractCnOrOrg(x509.issuerX500Principal.name)
                val subject = extractCnOrOrg(x509.subjectX500Principal.name)
                val protocol = connection.cipherSuite ?: "TLS"

                SslCheckResult.Trusted(
                    host = url.host,
                    issuer = issuer,
                    subject = subject,
                    validUntil = validUntil,
                    sha256Fingerprint = sha256.take(35) + "…",
                    protocol = protocol,
                )
            } catch (e: CertificateException) {
                SslCheckResult.Untrusted("Sertifikat SSL ditolak: ${e.localizedMessage ?: "Tidak valid"}")
            } catch (e: SSLException) {
                SslCheckResult.Untrusted("Handshake TLS/SSL gagal: ${e.localizedMessage ?: "Koneksi tidak terpercaya"}")
            } catch (e: IOException) {
                SslCheckResult.Offline("Tidak dapat menjangkau server (${e.localizedMessage ?: "Periksa koneksi internet"})")
            } catch (e: Exception) {
                SslCheckResult.Offline("Pemeriksaan koneksi gagal: ${e.localizedMessage ?: "Error"}")
            } finally {
                connection?.disconnect()
            }
        }

    private fun extractCnOrOrg(dn: String): String {
        val parts = dn.split(",").map { it.trim() }
        val cn = parts.firstOrNull { it.startsWith("CN=", ignoreCase = true) }?.substringAfter("=")
        val org = parts.firstOrNull { it.startsWith("O=", ignoreCase = true) }?.substringAfter("=")
        return cn ?: org ?: dn.take(48)
    }
}
