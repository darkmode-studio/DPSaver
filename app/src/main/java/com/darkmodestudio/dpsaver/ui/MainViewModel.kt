package com.darkmodestudio.dpsaver.ui

import android.app.Application
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.darkmodestudio.dpsaver.data.CompanionClient
import com.darkmodestudio.dpsaver.data.DpMediaRepository
import com.darkmodestudio.dpsaver.data.DpPreferences
import com.darkmodestudio.dpsaver.model.BridgeStatusItem
import com.darkmodestudio.dpsaver.model.CompanionContact
import com.darkmodestudio.dpsaver.model.CompanionStatus
import com.darkmodestudio.dpsaver.model.ContactDpGroup
import com.darkmodestudio.dpsaver.model.SavedDpItem
import com.darkmodestudio.dpsaver.model.StatusMediaItem
import com.darkmodestudio.dpsaver.service.ListenerStatusTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

enum class MainTab(val title: String) {
    DPs("Saved DPs"),
    FullRes("Full-Res"),
    Statuses("Statuses")
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext
    private val prefs = DpPreferences(context)

    private val _selectedTab = MutableStateFlow(MainTab.DPs)
    val selectedTab: StateFlow<MainTab> = _selectedTab.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _allDps = MutableStateFlow<List<SavedDpItem>>(emptyList())

    private val _watchlist = MutableStateFlow(prefs.getWatchlist())
    val watchlist: StateFlow<Set<String>> = _watchlist.asStateFlow()

    val filteredDps: StateFlow<List<SavedDpItem>> = combine(_allDps, _searchQuery) { list, q ->
        val query = q.trim()
        if (query.isEmpty()) list
        else list.filter { it.senderName.contains(query, ignoreCase = true) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val contactGroups: StateFlow<List<ContactDpGroup>> = combine(filteredDps, _watchlist) { list, watched ->
        list.groupBy { it.senderName.trim().lowercase() }
            .values
            .mapNotNull { items ->
                val sorted = items.sortedByDescending { it.dateAddedSec }
                val latest = sorted.firstOrNull() ?: return@mapNotNull null
                val isWatched = latest.senderName.trim().lowercase() in watched
                ContactDpGroup(
                    senderName = latest.senderName,
                    latest = latest,
                    history = sorted,
                    isWatchlisted = isWatched
                )
            }
            .sortedWith(
                compareByDescending<ContactDpGroup> { it.isWatchlisted }
                    .thenByDescending { it.latest.dateAddedSec }
            )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _groupByContact = MutableStateFlow(prefs.groupByContact)
    val groupByContact: StateFlow<Boolean> = _groupByContact.asStateFlow()

    private val _isListenerEnabled = MutableStateFlow(ListenerStatusTracker.isNotificationAccessEnabled(context))
    val isListenerEnabled: StateFlow<Boolean> = _isListenerEnabled.asStateFlow()

    val isListenerConnected: StateFlow<Boolean> = ListenerStatusTracker.isConnected

    private val _captureWhatsApp = MutableStateFlow(prefs.captureWhatsApp)
    val captureWhatsApp: StateFlow<Boolean> = _captureWhatsApp.asStateFlow()

    private val _captureWhatsAppBusiness = MutableStateFlow(prefs.captureWhatsAppBusiness)
    val captureWhatsAppBusiness: StateFlow<Boolean> = _captureWhatsAppBusiness.asStateFlow()

    private val _captureTelegram = MutableStateFlow(prefs.captureTelegram)
    val captureTelegram: StateFlow<Boolean> = _captureTelegram.asStateFlow()

    private val _captureInstagram = MutableStateFlow(prefs.captureInstagram)
    val captureInstagram: StateFlow<Boolean> = _captureInstagram.asStateFlow()

    private val _captureSignal = MutableStateFlow(prefs.captureSignal)
    val captureSignal: StateFlow<Boolean> = _captureSignal.asStateFlow()

    private val _autoUpgradeViaBridge = MutableStateFlow(prefs.autoUpgradeViaBridge)
    val autoUpgradeViaBridge: StateFlow<Boolean> = _autoUpgradeViaBridge.asStateFlow()

    private val _statusTreeUri = MutableStateFlow(prefs.statusTreeUri?.let { Uri.parse(it) })
    val statusTreeUri: StateFlow<Uri?> = _statusTreeUri.asStateFlow()

    private val _statusItems = MutableStateFlow<List<StatusMediaItem>>(emptyList())
    val statusItems: StateFlow<List<StatusMediaItem>> = _statusItems.asStateFlow()

    private val _bridgeStatuses = MutableStateFlow<List<BridgeStatusItem>>(emptyList())
    val bridgeStatuses: StateFlow<List<BridgeStatusItem>> = _bridgeStatuses.asStateFlow()

    private val _companionUrl = MutableStateFlow(prefs.companionBridgeUrl)
    val companionUrl: StateFlow<String> = _companionUrl.asStateFlow()

    private val _companionToken = MutableStateFlow(prefs.companionAuthToken)
    val companionToken: StateFlow<String> = _companionToken.asStateFlow()

    private val _companionStatus = MutableStateFlow(CompanionStatus())
    val companionStatus: StateFlow<CompanionStatus> = _companionStatus.asStateFlow()

    private val _companionContacts = MutableStateFlow<List<CompanionContact>>(emptyList())
    val companionContacts: StateFlow<List<CompanionContact>> = _companionContacts.asStateFlow()

    private val _pairingCode = MutableStateFlow<String?>(null)
    val pairingCode: StateFlow<String?> = _pairingCode.asStateFlow()

    private val _isFetchingFullRes = MutableStateFlow(false)
    val isFetchingFullRes: StateFlow<Boolean> = _isFetchingFullRes.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val mediaObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            refreshDps()
        }
    }

    init {
        context.contentResolver.registerContentObserver(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            true,
            mediaObserver
        )
        refreshAll()
    }

    override fun onCleared() {
        super.onCleared()
        context.contentResolver.unregisterContentObserver(mediaObserver)
    }

    fun refreshAll() {
        _isListenerEnabled.value = ListenerStatusTracker.isNotificationAccessEnabled(context)
        refreshDps()
        refreshStatuses()
        refreshCompanion()
        refreshBridgeStatuses()
    }

    fun refreshDps() {
        viewModelScope.launch {
            _allDps.value = DpMediaRepository.loadSavedDps(context)
        }
    }

    fun refreshBridgeStatuses() {
        viewModelScope.launch {
            val savedNames = withContext(Dispatchers.IO) {
                DpMediaRepository.loadSavedStatusNames(context)
            }
            val list = CompanionClient.fetchStatuses(_companionUrl.value, _companionToken.value)
            _bridgeStatuses.value = list.map { it.copy(isSaved = it.fileName in savedNames) }
        }
    }

    fun saveBridgeStatus(item: BridgeStatusItem) {
        viewModelScope.launch {
            val res = CompanionClient.downloadStatusMedia(_companionUrl.value, item.id, _companionToken.value)
            res.onSuccess { bytes ->
                val uri = DpMediaRepository.saveBridgeStatusBytes(context, item, bytes)
                _message.value = if (uri != null) {
                    "Saved ${item.senderName}'s ${item.type} status"
                } else {
                    "Failed to save status"
                }
                refreshBridgeStatuses()
            }.onFailure { err ->
                _message.value = err.message ?: "Failed to download status"
            }
        }
    }

    fun saveAllBridgeStatuses() {
        viewModelScope.launch {
            val unsaved = _bridgeStatuses.value.filter { !it.isSaved }
            if (unsaved.isEmpty()) {
                _message.value = "All bridge statuses are already saved"
                return@launch
            }
            var count = 0
            for (item in unsaved) {
                val res = CompanionClient.downloadStatusMedia(_companionUrl.value, item.id, _companionToken.value)
                val bytes = res.getOrNull() ?: continue
                if (DpMediaRepository.saveBridgeStatusBytes(context, item, bytes) != null) count++
            }
            refreshBridgeStatuses()
            _message.value = "Saved $count new bridge status(es) to gallery"
        }
    }

    fun refreshStatuses() {
        val uri = _statusTreeUri.value ?: return
        viewModelScope.launch {
            _statusItems.value = DpMediaRepository.loadStatusesFromSaf(context, uri)
        }
    }

    fun refreshCompanion() {
        viewModelScope.launch {
            val url = _companionUrl.value
            val token = _companionToken.value
            val status = CompanionClient.getStatus(url, token)
            _companionStatus.value = status
            if (status.connected) {
                _companionContacts.value = CompanionClient.fetchContacts(url, authToken = token)
            }
        }
    }

    fun setCompanionUrl(url: String) {
        prefs.companionBridgeUrl = url
        _companionUrl.value = prefs.companionBridgeUrl
        refreshCompanion()
    }

    fun setCompanionToken(token: String) {
        prefs.companionAuthToken = token
        _companionToken.value = prefs.companionAuthToken
        refreshCompanion()
    }

    fun requestPairingCode(phone: String) {
        viewModelScope.launch {
            val res = CompanionClient.requestPairingCode(_companionUrl.value, phone, _companionToken.value)
            res.onSuccess { code ->
                _pairingCode.value = code
                _message.value = "Pairing code: $code"
            }.onFailure { err ->
                _message.value = err.message ?: "Pairing failed"
            }
        }
    }

    fun fetchFullResDp(queryOrPhone: String, jid: String? = null) {
        if (queryOrPhone.isBlank() && jid.isNullOrBlank()) return
        viewModelScope.launch {
            _isFetchingFullRes.value = true
            val res = CompanionClient.fetchFullResDp(
                baseUrl = _companionUrl.value,
                queryOrPhone = queryOrPhone,
                jid = jid,
                authToken = _companionToken.value
            )
            res.onSuccess { (name, bitmap) ->
                val outcome = withContext(Dispatchers.IO) {
                    DpMediaRepository.saveDpIfNew(context, name, bitmap, isFullRes = true)
                }
                _message.value = when (outcome) {
                    DpMediaRepository.SaveOutcome.SAVED ->
                        "Saved full-res ${bitmap.width}×${bitmap.height} DP for $name"
                    DpMediaRepository.SaveOutcome.DUPLICATE_SKIPPED ->
                        "Already have this exact full-res DP for $name"
                    else -> "Failed to save DP"
                }
                refreshDps()
            }.onFailure { err ->
                _message.value = err.message ?: "Could not fetch full-res DP"
            }
            _isFetchingFullRes.value = false
        }
    }

    fun syncRecentBridgeChanges() {
        viewModelScope.launch {
            _isFetchingFullRes.value = true
            val url = _companionUrl.value
            val token = _companionToken.value
            val since = prefs.lastChangesSyncMs
            val changes = CompanionClient.fetchRecentChanges(url, since, token)
            if (changes.isEmpty()) {
                _message.value = "No new DP changes detected by bridge yet"
                _isFetchingFullRes.value = false
                return@launch
            }
            var savedCount = 0
            var latestTs = since
            for (evt in changes.distinctBy { it.jid }) {
                if (evt.timestampMs > latestTs) latestTs = evt.timestampMs
                val res = CompanionClient.fetchFullResDp(url, evt.name, evt.jid, token)
                res.onSuccess { (name, bmp) ->
                    val outcome = withContext(Dispatchers.IO) {
                        DpMediaRepository.saveDpIfNew(context, name, bmp, isFullRes = true)
                    }
                    if (outcome == DpMediaRepository.SaveOutcome.SAVED) savedCount++
                }
            }
            prefs.lastChangesSyncMs = latestTs
            refreshDps()
            refreshCompanion()
            _message.value = if (savedCount > 0) {
                "Synced $savedCount updated full-res DP(s)"
            } else {
                "Checked ${changes.size} change(s) — all already saved"
            }
            _isFetchingFullRes.value = false
        }
    }

    fun setTab(tab: MainTab) {
        _selectedTab.value = tab
        if (tab == MainTab.FullRes) refreshCompanion()
        if (tab == MainTab.Statuses) refreshBridgeStatuses()
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setGroupByContact(enabled: Boolean) {
        prefs.groupByContact = enabled
        _groupByContact.value = enabled
    }

    fun toggleWatchlist(senderName: String) {
        val added = prefs.toggleWatchlist(senderName)
        _watchlist.value = prefs.getWatchlist()
        _message.value = if (added) "Added $senderName to VIP Watchlist" else "Removed $senderName from Watchlist"
    }

    fun setCaptureWhatsApp(enabled: Boolean) {
        prefs.captureWhatsApp = enabled
        _captureWhatsApp.value = enabled
    }

    fun setCaptureWhatsAppBusiness(enabled: Boolean) {
        prefs.captureWhatsAppBusiness = enabled
        _captureWhatsAppBusiness.value = enabled
    }

    fun setCaptureTelegram(enabled: Boolean) {
        prefs.captureTelegram = enabled
        _captureTelegram.value = enabled
    }

    fun setCaptureInstagram(enabled: Boolean) {
        prefs.captureInstagram = enabled
        _captureInstagram.value = enabled
    }

    fun setCaptureSignal(enabled: Boolean) {
        prefs.captureSignal = enabled
        _captureSignal.value = enabled
    }

    fun setAutoUpgradeViaBridge(enabled: Boolean) {
        prefs.autoUpgradeViaBridge = enabled
        _autoUpgradeViaBridge.value = enabled
    }

    fun rebindListener() {
        ListenerStatusTracker.requestRebind(context)
        _message.value = "Requested listener rebind"
    }

    fun setStatusTreeUri(uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {
        }
        prefs.statusTreeUri = uri.toString()
        _statusTreeUri.value = uri
        refreshStatuses()
    }

    fun deleteDp(item: SavedDpItem) {
        viewModelScope.launch {
            if (DpMediaRepository.deleteDp(context, item)) {
                _message.value = "Deleted ${item.senderName}"
                refreshDps()
            } else {
                _message.value = "Could not delete file"
            }
        }
    }

    fun saveStatusItem(item: StatusMediaItem) {
        viewModelScope.launch {
            val saved = DpMediaRepository.saveStatusToGallery(context, item)
            _message.value = if (saved != null) "Saved ${item.name} to gallery" else "Failed to save status"
            refreshStatuses()
        }
    }

    fun saveAllUnsavedStatuses() {
        viewModelScope.launch {
            val unsaved = _statusItems.value.filter { !it.isSaved }
            if (unsaved.isEmpty()) {
                _message.value = "All visible statuses are already saved"
                return@launch
            }
            val count = DpMediaRepository.saveStatusesBatch(context, unsaved)
            refreshStatuses()
            _message.value = "Saved $count new status(es) to gallery"
        }
    }

    fun saveEnhancedBitmap(senderName: String, bitmap: Bitmap) {
        viewModelScope.launch {
            val uri = DpMediaRepository.saveEnhancedDp(context, senderName, bitmap)
            _message.value = if (uri != null) "Saved HD copy for $senderName" else "Failed to save HD copy"
            refreshDps()
        }
    }

    suspend fun loadBitmapForUri(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun createShareUri(bitmap: Bitmap, name: String): Uri? = withContext(Dispatchers.IO) {
        try {
            val safe = DpMediaRepository.sanitizeSenderName(name)
            val file = File(context.cacheDir, "share_${safe}.png")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (_: Exception) {
            null
        }
    }

    fun clearMessage() {
        _message.value = null
    }
}
