package com.darkmodestudio.dpsaver.service

import android.app.Notification
import android.app.Person
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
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
}

class DpNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        ListenerStatusTracker.setConnected(true)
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
        val pkg = statusBar.packageName ?: return
        if (pkg != PKG_WHATSAPP && pkg != PKG_WHATSAPP_BUSINESS) return

        val prefs = DpPreferences(applicationContext)
        if (pkg == PKG_WHATSAPP && !prefs.captureWhatsApp) return
        if (pkg == PKG_WHATSAPP_BUSINESS && !prefs.captureWhatsAppBusiness) return

        val notification = statusBar.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: Bundle.EMPTY
        val extracted = extractSenderAndBitmap(notification, extras) ?: return

        serviceScope.launch {
            val outcome = DpMediaRepository.saveDpIfNew(
                context = applicationContext,
                senderName = extracted.first,
                bitmap = extracted.second
            )
            if (outcome == DpMediaRepository.SaveOutcome.SAVED) {
                ListenerStatusTracker.notifyCaptured()
            }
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
        val finalName = senderName.ifBlank { "WhatsApp Contact" }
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
    }
}
