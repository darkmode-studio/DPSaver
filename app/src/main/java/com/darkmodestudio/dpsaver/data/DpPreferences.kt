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

    var captureTelegram: Boolean
        get() = prefs.getBoolean(KEY_CAPTURE_TG, true)
        set(value) = prefs.edit().putBoolean(KEY_CAPTURE_TG, value).apply()

    var captureInstagram: Boolean
        get() = prefs.getBoolean(KEY_CAPTURE_IG, true)
        set(value) = prefs.edit().putBoolean(KEY_CAPTURE_IG, value).apply()

    var captureSignal: Boolean
        get() = prefs.getBoolean(KEY_CAPTURE_SG, true)
        set(value) = prefs.edit().putBoolean(KEY_CAPTURE_SG, value).apply()

    var autoUpgradeViaBridge: Boolean
        get() = prefs.getBoolean(KEY_AUTO_UPGRADE_BRIDGE, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_UPGRADE_BRIDGE, value).apply()

    var groupByContact: Boolean
        get() = prefs.getBoolean(KEY_GROUP_BY_CONTACT, true)
        set(value) = prefs.edit().putBoolean(KEY_GROUP_BY_CONTACT, value).apply()

    var statusTreeUri: String?
        get() = prefs.getString(KEY_STATUS_TREE_URI, null)
        set(value) = prefs.edit().putString(KEY_STATUS_TREE_URI, value).apply()

    var companionBridgeUrl: String
        get() = prefs.getString(KEY_COMPANION_URL, DEFAULT_COMPANION_URL) ?: DEFAULT_COMPANION_URL
        set(value) = prefs.edit().putString(KEY_COMPANION_URL, value.trim().trimEnd('/')).apply()

    var companionAuthToken: String
        get() = prefs.getString(KEY_COMPANION_TOKEN, "") ?: ""
        set(value) = prefs.edit().putString(KEY_COMPANION_TOKEN, value.trim()).apply()

    var lastChangesSyncMs: Long
        get() = prefs.getLong(KEY_LAST_CHANGES_SYNC_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_CHANGES_SYNC_MS, value).apply()

    @Synchronized
    fun getWatchlist(): Set<String> {
        return prefs.getStringSet(KEY_WATCHLIST, emptySet())?.toSet() ?: emptySet()
    }

    @Synchronized
    fun isWatchlisted(senderName: String): Boolean {
        val key = senderName.trim().lowercase()
        return key.isNotEmpty() && key in getWatchlist()
    }

    @Synchronized
    fun toggleWatchlist(senderName: String): Boolean {
        val key = senderName.trim().lowercase()
        if (key.isEmpty()) return false
        val current = getWatchlist().toMutableSet()
        val added = if (key in current) {
            current.remove(key)
            false
        } else {
            current.add(key)
            true
        }
        prefs.edit().putStringSet(KEY_WATCHLIST, current).apply()
        return added
    }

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
            val trimmed = if (current.size > 2500) current.takeLast(2500) else current
            prefs.edit().putStringSet(KEY_SEEN_HASHES, trimmed.toSet()).apply()
        }
    }

    @Synchronized
    fun hasSeenNearDHash(senderKey: String, dHash: Long, maxHamming: Int = 4): Boolean {
        val prefix = "${senderKey.lowercase()}:"
        val current = prefs.getStringSet(KEY_SEEN_DHASHES, emptySet()) ?: emptySet()
        for (entry in current) {
            if (!entry.startsWith(prefix)) continue
            val stored = entry.substringAfter(prefix).toULongOrNull(16)?.toLong() ?: continue
            if (java.lang.Long.bitCount(stored xor dHash) <= maxHamming) {
                return true
            }
        }
        return false
    }

    @Synchronized
    fun markDHashSeen(senderKey: String, dHash: Long) {
        val entry = "${senderKey.lowercase()}:${dHash.toULong().toString(16).padStart(16, '0')}"
        val current = prefs.getStringSet(KEY_SEEN_DHASHES, emptySet())?.toMutableList() ?: mutableListOf()
        if (entry !in current) {
            current.add(entry)
            val trimmed = if (current.size > 2500) current.takeLast(2500) else current
            prefs.edit().putStringSet(KEY_SEEN_DHASHES, trimmed.toSet()).apply()
        }
    }

    companion object {
        private const val KEY_CAPTURE_WA = "capture_whatsapp"
        private const val KEY_CAPTURE_W4B = "capture_whatsapp_business"
        private const val KEY_CAPTURE_TG = "capture_telegram"
        private const val KEY_CAPTURE_IG = "capture_instagram"
        private const val KEY_CAPTURE_SG = "capture_signal"
        private const val KEY_AUTO_UPGRADE_BRIDGE = "auto_upgrade_bridge"
        private const val KEY_GROUP_BY_CONTACT = "group_by_contact"
        private const val KEY_STATUS_TREE_URI = "status_tree_uri"
        private const val KEY_COMPANION_URL = "companion_bridge_url"
        private const val KEY_COMPANION_TOKEN = "companion_auth_token"
        private const val KEY_LAST_CHANGES_SYNC_MS = "last_changes_sync_ms"
        private const val KEY_WATCHLIST = "watchlist_contacts"
        private const val KEY_SEEN_HASHES = "seen_dp_hashes"
        private const val KEY_SEEN_DHASHES = "seen_dp_dhashes"
        const val DEFAULT_COMPANION_URL = "http://127.0.0.1:3847"
    }
}
