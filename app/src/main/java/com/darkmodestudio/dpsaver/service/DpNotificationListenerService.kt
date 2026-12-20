package com.darkmodestudio.dpsaver.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Person
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
import com.darkmodestudio.dpsaver.R
import com.darkmodestudio.dpsaver.data.CompanionClient
import com.darkmodestudio.dpsaver.data.DpMediaRepository
import com.darkmodestudio.dpsaver.data.DpPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

object ListenerStatusTracker {
    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _lastCaptureEpochMs = MutableStateFlow(0L)
    val lastCaptureEpochMs: StateFlow<Long> = _lastCaptureEpochMs.asStateFlow()

    fun setConnected(connected: Boolean) {
        _isConnected.value = connected
    }

    fun notifyCaptured() {
        _lastCaptureEpochMs.value = System.currentTimeMillis()
    }

    fun isNotificationAccessEnabled(context: Context): Boolean {
        val flat = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        val component = ComponentName(context, DpNotificationListenerService::class.java)
        return flat.split(":").any {
            ComponentName.unflattenFromString(it) == component
        }
    }

    fun requestRebind(context: Context) {
        try {
            NotificationListenerService.requestRebind(
                ComponentName(context, DpNotificationListenerService::class.java)
            )
        } catch (_: Exception) {
        }
    }
}

class DpNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        ListenerStatusTracker.setConnected(true)
        // Sweep any notifications already sitting in the shade when binding
        serviceScope.launch {
            try {
                activeNotifications?.forEach { processStatusBarNotification(it) }
            } catch (_: Exception) {
            }
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        ListenerStatusTracker.setConnected(false)
    }

    override fun onDestroy() {
        super.onDestroy()
        ListenerStatusTracker.setConnected(false)
        serviceScope.cancel()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val statusBar = sbn ?: return
        processStatusBarNotification(statusBar)
    }

    private fun isPackageEnabled(pkg: String, prefs: DpPreferences): Boolean {
        return when (pkg) {
            PKG_WHATSAPP -> prefs.captureWhatsApp
            PKG_WHATSAPP_BUSINESS -> prefs.captureWhatsAppBusiness
            PKG_TELEGRAM, PKG_TELEGRAM_WEB, PKG_NEKOGRAM -> prefs.captureTelegram
            PKG_INSTAGRAM -> prefs.captureInstagram
            PKG_SIGNAL -> prefs.captureSignal
            else -> false
        }
    }

    private fun processStatusBarNotification(statusBar: StatusBarNotification) {
        val pkg = statusBar.packageName ?: return
        val prefs = DpPreferences(applicationContext)
        if (!isPackageEnabled(pkg, prefs)) return

        val notification = statusBar.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: Bundle.EMPTY
        val extracted = extractSenderAndBitmap(notification, extras) ?: return
        val isWhatsApp = pkg == PKG_WHATSAPP || pkg == PKG_WHATSAPP_BUSINESS

        serviceScope.launch {
            val outcome = DpMediaRepository.saveDpIfNew(
                context = applicationContext,
                senderName = extracted.first,
                bitmap = extracted.second,
                isFullRes = false
            )
            if (outcome == DpMediaRepository.SaveOutcome.SAVED) {
                ListenerStatusTracker.notifyCaptured()

                if (prefs.isWatchlisted(extracted.first)) {
                    postWatchlistAlert(extracted.first, isFullRes = false)
                }

                // Auto-upgrade WhatsApp captures to full-res if Companion Bridge is running
                if (isWhatsApp && prefs.autoUpgradeViaBridge) {
                    val bridgeRes = CompanionClient.fetchFullResDp(
                        baseUrl = prefs.companionBridgeUrl,
                        queryOrPhone = extracted.first,
                        authToken = prefs.companionAuthToken
                    )
                    bridgeRes.onSuccess { (fullName, fullBitmap) ->
                        val hdOutcome = DpMediaRepository.saveDpIfNew(
                            context = applicationContext,
                            senderName = fullName,
                            bitmap = fullBitmap,
                            isFullRes = true
                        )
                        if (hdOutcome == DpMediaRepository.SaveOutcome.SAVED) {
                            ListenerStatusTracker.notifyCaptured()
                        }
                    }
                }
            }
        }
    }

    private fun postWatchlistAlert(senderName: String, isFullRes: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                WATCHLIST_CHANNEL_ID,
                "Watchlist DP Alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            nm.createNotificationChannel(channel)

            val note = Notification.Builder(applicationContext, WATCHLIST_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("DP Updated: $senderName")
                .setContentText(
                    if (isFullRes) "Saved new full-resolution DP" else "Saved new DP to Pictures/DP Saver"
                )
                .setAutoCancel(true)
                .build()
            nm.notify(senderName.hashCode(), note)
        } catch (_: Exception) {
        }
    }

    private fun extractSenderAndBitmap(
        notification: Notification,
        extras: Bundle
    ): Pair<String, Bitmap>? {
        var senderName = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
            ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim()
            ?: ""

        var avatarBitmap: Bitmap? = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val messages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelableArray(Notification.EXTRA_MESSAGES, Bundle::class.java)
            } else {
                @Suppress("DEPRECATION")
                extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            }
            val latestBundle = messages?.lastOrNull() as? Bundle
            if (latestBundle != null) {
                val person = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    latestBundle.getParcelable("sender_person", Person::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    latestBundle.getParcelable("sender_person") as? Person
                }
                if (person != null) {
                    val personName = person.name?.toString()?.trim()
                    if (!personName.isNullOrBlank()) {
                        senderName = personName
                    }
                    avatarBitmap = iconToBitmap(person.icon)
                }
            }
        }

        if (avatarBitmap == null) {
            avatarBitmap = iconToBitmap(notification.getLargeIcon())
        }

        if (avatarBitmap == null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                avatarBitmap = extras.getParcelable(Notification.EXTRA_LARGE_ICON, Bitmap::class.java)
                    ?: iconToBitmap(extras.getParcelable(Notification.EXTRA_LARGE_ICON, Icon::class.java))
            } else {
                @Suppress("DEPRECATION")
                val raw = extras.getParcelable<android.os.Parcelable>(Notification.EXTRA_LARGE_ICON)
                avatarBitmap = when (raw) {
                    is Bitmap -> raw
                    is Icon -> iconToBitmap(raw)
                    else -> null
                }
            }
        }

        val finalBitmap = avatarBitmap ?: return null
        val finalName = senderName.ifBlank { "Contact" }
        return finalName to finalBitmap
    }

    private fun iconToBitmap(icon: Icon?): Bitmap? {
        if (icon == null) return null
        return try {
            val drawable = icon.loadDrawable(this) ?: return null
            if (drawable is BitmapDrawable && drawable.bitmap != null) {
                return drawable.bitmap
            }
            val width = drawable.intrinsicWidth.coerceIn(64, 1024)
            val height = drawable.intrinsicHeight.coerceIn(64, 1024)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bitmap
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val PKG_WHATSAPP = "com.whatsapp"
        private const val PKG_WHATSAPP_BUSINESS = "com.whatsapp.w4b"
        private const val PKG_TELEGRAM = "org.telegram.messenger"
        private const val PKG_TELEGRAM_WEB = "org.telegram.messenger.web"
        private const val PKG_NEKOGRAM = "tw.nekomimi.nekogram"
        private const val PKG_INSTAGRAM = "com.instagram.android"
        private const val PKG_SIGNAL = "org.thoughtcrime.securesms"
        private const val WATCHLIST_CHANNEL_ID = "dp_watchlist_alerts"
    }
}
