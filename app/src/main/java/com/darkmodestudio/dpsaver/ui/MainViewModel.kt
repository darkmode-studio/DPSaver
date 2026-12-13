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
import com.darkmodestudio.dpsaver.model.CompanionContact
import com.darkmodestudio.dpsaver.model.CompanionStatus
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
    val filteredDps: StateFlow<List<SavedDpItem>> = combine(_allDps, _searchQuery) { list, q ->
        val query = q.trim()
        if (query.isEmpty()) list
        else list.filter { it.senderName.contains(query, ignoreCase = true) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isListenerEnabled = MutableStateFlow(ListenerStatusTracker.isNotificationAccessEnabled(context))
    val isListenerEnabled: StateFlow<Boolean> = _isListenerEnabled.asStateFlow()

    val isListenerConnected: StateFlow<Boolean> = ListenerStatusTracker.isConnected

    private val _captureWhatsApp = MutableStateFlow(prefs.captureWhatsApp)
    val captureWhatsApp: StateFlow<Boolean> = _captureWhatsApp.asStateFlow()

    private val _captureWhatsAppBusiness = MutableStateFlow(prefs.captureWhatsAppBusiness)
    val captureWhatsAppBusiness: StateFlow<Boolean> = _captureWhatsAppBusiness.asStateFlow()

    private val _statusTreeUri = MutableStateFlow(prefs.statusTreeUri?.let { Uri.parse(it) })
    val statusTreeUri: StateFlow<Uri?> = _statusTreeUri.asStateFlow()

    private val _statusItems = MutableStateFlow<List<StatusMediaItem>>(emptyList())
    val statusItems: StateFlow<List<StatusMediaItem>> = _statusItems.asStateFlow()

    private val _companionUrl = MutableStateFlow(prefs.companionBridgeUrl)
    val companionUrl: StateFlow<String> = _companionUrl.asStateFlow()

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
    }

    fun refreshDps() {
        viewModelScope.launch {
            _allDps.value = DpMediaRepository.loadSavedDps(context)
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
            val status = CompanionClient.getStatus(url)
            _companionStatus.value = status
            if (status.connected) {
                _companionContacts.value = CompanionClient.fetchContacts(url)
            }
        }
    }

    fun setCompanionUrl(url: String) {
        prefs.companionBridgeUrl = url
        _companionUrl.value = prefs.companionBridgeUrl
        refreshCompanion()
    }

    fun requestPairingCode(phone: String) {
        viewModelScope.launch {
            val res = CompanionClient.requestPairingCode(_companionUrl.value, phone)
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
            val res = CompanionClient.fetchFullResDp(_companionUrl.value, queryOrPhone, jid)
            res.onSuccess { (name, bitmap) ->
                val uri = DpMediaRepository.saveEnhancedDp(context, name, bitmap)
                _message.value = if (uri != null) {
                    "Saved full-res ${bitmap.width}×${bitmap.height} DP for $name"
                } else {
                    "Failed to save DP"
                }
                refreshDps()
            }.onFailure { err ->
                _message.value = err.message ?: "Could not fetch full-res DP"
            }
            _isFetchingFullRes.value = false
        }
    }

    fun setTab(tab: MainTab) {
        _selectedTab.value = tab
        if (tab == MainTab.FullRes) refreshCompanion()
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setCaptureWhatsApp(enabled: Boolean) {
        prefs.captureWhatsApp = enabled
        _captureWhatsApp.value = enabled
    }

    fun setCaptureWhatsAppBusiness(enabled: Boolean) {
        prefs.captureWhatsAppBusiness = enabled
        _captureWhatsAppBusiness.value = enabled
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
