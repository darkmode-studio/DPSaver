package com.darkmodestudio.dpsaver.data

import android.content.Context
import android.content.SharedPreferences

class DpPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("dp_saver_prefs", Context.MODE_PRIVATE)

    var captureWhatsApp: Boolean
        get() = prefs.getBoolean(KEY_CAPTURE_WA, true)
        set(value) = prefs.edit().putBoolean(KEY_CAPTURE_WA, value).apply()

    var captureWhatsAppBusiness: Boolean
        get() = prefs.getBoolean(KEY_CAPTURE_W4B, true)
        set(value) = prefs.edit().putBoolean(KEY_CAPTURE_W4B, value).apply()

    var statusTreeUri: String?
        get() = prefs.getString(KEY_STATUS_TREE_URI, null)
        set(value) = prefs.edit().putString(KEY_STATUS_TREE_URI, value).apply()

    var companionBridgeUrl: String
        get() = prefs.getString(KEY_COMPANION_URL, DEFAULT_COMPANION_URL) ?: DEFAULT_COMPANION_URL
        set(value) = prefs.edit().putString(KEY_COMPANION_URL, value.trim().trimEnd('/')).apply()

    @Synchronized
    fun hasSeenHash(dedupeKey: String): Boolean {
        val current = prefs.getStringSet(KEY_SEEN_HASHES, emptySet()) ?: emptySet()
        return dedupeKey in current
    }

    @Synchronized
    fun markHashSeen(dedupeKey: String) {
        val current = prefs.getStringSet(KEY_SEEN_HASHES, emptySet())?.toMutableList() ?: mutableListOf()
        if (dedupeKey !in current) {
            current.add(dedupeKey)
            val trimmed = if (current.size > 2000) current.takeLast(2000) else current
            prefs.edit().putStringSet(KEY_SEEN_HASHES, trimmed.toSet()).apply()
        }
    }

    companion object {
        private const val KEY_CAPTURE_WA = "capture_whatsapp"
        private const val KEY_CAPTURE_W4B = "capture_whatsapp_business"
        private const val KEY_STATUS_TREE_URI = "status_tree_uri"
        private const val KEY_COMPANION_URL = "companion_bridge_url"
        private const val KEY_SEEN_HASHES = "seen_dp_hashes"
        const val DEFAULT_COMPANION_URL = "http://127.0.0.1:3847"
    }
}
