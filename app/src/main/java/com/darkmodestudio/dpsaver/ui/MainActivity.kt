package com.darkmodestudio.dpsaver.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.darkmodestudio.dpsaver.model.CompanionContact
import com.darkmodestudio.dpsaver.model.CompanionStatus
import com.darkmodestudio.dpsaver.model.SavedDpItem
import com.darkmodestudio.dpsaver.model.StatusMediaItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DpSaverTheme {
                DpSaverRootScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DpSaverRootScreen(viewModel: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val selectedTab by viewModel.selectedTab.collectAsState()
    val dps by viewModel.filteredDps.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val isListenerEnabled by viewModel.isListenerEnabled.collectAsState()
    val isListenerConnected by viewModel.isListenerConnected.collectAsState()
    val captureWa by viewModel.captureWhatsApp.collectAsState()
    val captureW4b by viewModel.captureWhatsAppBusiness.collectAsState()
    val statusTreeUri by viewModel.statusTreeUri.collectAsState()
    val statusItems by viewModel.statusItems.collectAsState()
    val companionUrl by viewModel.companionUrl.collectAsState()
    val companionStatus by viewModel.companionStatus.collectAsState()
    val companionContacts by viewModel.companionContacts.collectAsState()
    val pairingCode by viewModel.pairingCode.collectAsState()
    val isFetchingFullRes by viewModel.isFetchingFullRes.collectAsState()
    val message by viewModel.message.collectAsState()

    var selectedDpForEnhance by remember { mutableStateOf<SavedDpItem?>(null) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshAll()
    }

    val safLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.setStatusTreeUri(uri)
        }
    }

    LaunchedEffect(Unit) {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        } else if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        permissionLauncher.launch(perms)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshAll()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(message) {
        val msg = message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    Scaffold(
        containerColor = DpColors.ObsidianBg,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "DP Saver",
                        color = DpColors.TextPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${dps.size} saved • Pictures/DP Saver",
                        color = DpColors.TextMuted,
                        fontSize = 12.sp
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    ListenerBadge(
                        enabled = isListenerEnabled,
                        connected = isListenerConnected,
                        onClick = {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    IconButton(onClick = { showSettingsSheet = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Settings",
                            tint = DpColors.TextPrimary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (!isListenerEnabled && selectedTab == MainTab.DPs) {
                OnboardingBanner(
                    onEnableClick = {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            TabSwitcher(
                selected = selectedTab,
                onSelect = viewModel::setTab
            )

            Spacer(modifier = Modifier.height(12.dp))

            when (selectedTab) {
                MainTab.DPs -> {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = viewModel::setSearchQuery,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Search contact name...", color = DpColors.TextMuted) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Search, contentDescription = null, tint = DpColors.TextMuted)
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DpColors.WhatsAppGreen,
                            unfocusedBorderColor = DpColors.BorderSubtle,
                            focusedTextColor = DpColors.TextPrimary,
                            unfocusedTextColor = DpColors.TextPrimary,
                            focusedContainerColor = DpColors.SurfaceCard,
                            unfocusedContainerColor = DpColors.SurfaceCard
                        )
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    if (dps.isEmpty()) {
                        EmptyDpState(isListenerEnabled = isListenerEnabled)
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(dps, key = { it.id }) { item ->
                                DpGridCard(
                                    item = item,
                                    onClick = { selectedDpForEnhance = item }
                                )
                            }
                        }
                    }
                }

                MainTab.FullRes -> {
                    FullResCompanionTab(
                        bridgeUrl = companionUrl,
                        status = companionStatus,
                        contacts = companionContacts,
                        pairingCode = pairingCode,
                        isFetching = isFetchingFullRes,
                        onRefresh = viewModel::refreshCompanion,
                        onUpdateUrl = viewModel::setCompanionUrl,
                        onRequestPair = viewModel::requestPairingCode,
                        onFetchDp = { query, jid -> viewModel.fetchFullResDp(query, jid) }
                    )
                }

                MainTab.Statuses -> {
                    StatusSaverTab(
                        treeUri = statusTreeUri,
                        items = statusItems,
                        onPickFolder = {
                            val initial = Uri.parse(
                                "content://com.android.externalstorage.documents/document/primary%3AAndroid%2Fmedia%2Fcom.whatsapp%2FWhatsApp%2FMedia%2F.Statuses"
                            )
                            safLauncher.launch(initial)
                        },
                        onRefresh = viewModel::refreshStatuses,
                        onSave = viewModel::saveStatusItem
                    )
                }
            }
        }
    }

    selectedDpForEnhance?.let { item ->
        EnhanceDpDialog(
            item = item,
            viewModel = viewModel,
            onDismiss = { selectedDpForEnhance = null }
        )
    }

    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            containerColor = DpColors.SurfaceCard
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "Capture Sources",
                    color = DpColors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "NotificationListener runs locally. Full-Res tab connects to your Baileys Companion Bridge.",
                    color = DpColors.TextMuted,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(16.dp))
                SourceToggleRow(
                    title = "WhatsApp (com.whatsapp)",
                    checked = captureWa,
                    onCheckedChange = viewModel::setCaptureWhatsApp
                )
                Spacer(modifier = Modifier.height(8.dp))
                SourceToggleRow(
                    title = "WhatsApp Business (com.whatsapp.w4b)",
                    checked = captureW4b,
                    onCheckedChange = viewModel::setCaptureWhatsAppBusiness
                )
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun FullResCompanionTab(
    bridgeUrl: String,
    status: CompanionStatus,
    contacts: List<CompanionContact>,
    pairingCode: String?,
    isFetching: Boolean,
    onRefresh: () -> Unit,
    onUpdateUrl: (String) -> Unit,
    onRequestPair: (String) -> Unit,
    onFetchDp: (String, String?) -> Unit
) {
    var urlInput by remember(bridgeUrl) { mutableStateOf(bridgeUrl) }
    var phoneInput by remember { mutableStateOf("") }
    var lookupInput by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(DpColors.SurfaceCard)
                .border(1.dp, DpColors.BorderSubtle, RoundedCornerShape(16.dp))
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = when {
                            status.connected -> "Baileys Linked"
                            status.reachable -> "Bridge Online (Not Linked)"
                            else -> "Bridge Offline"
                        },
                        color = when {
                            status.connected -> DpColors.WhatsAppGreen
                            status.reachable -> DpColors.AccentCyan
                            else -> DpColors.DangerRed
                        },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (status.connected) "${status.contactsCount} contacts synced" else "Run companion-bridge in Termux",
                        color = DpColors.TextMuted,
                        fontSize = 11.sp
                    )
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = DpColors.TextPrimary)
                }
            }

            if (!status.reachable) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("Bridge URL", fontSize = 11.sp) },
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DpColors.WhatsAppGreen,
                            unfocusedBorderColor = DpColors.BorderSubtle,
                            focusedTextColor = DpColors.TextPrimary,
                            unfocusedTextColor = DpColors.TextPrimary
                        )
                    )
                    Button(
                        onClick = { onUpdateUrl(urlInput) },
                        colors = ButtonDefaults.buttonColors(containerColor = DpColors.SurfaceElevated),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Connect", color = DpColors.TextPrimary, fontSize = 12.sp)
                    }
                }
            } else if (!status.connected) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = phoneInput,
                        onValueChange = { phoneInput = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("9198XXXXXXXX", color = DpColors.TextMuted) },
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DpColors.WhatsAppGreen,
                            unfocusedBorderColor = DpColors.BorderSubtle,
                            focusedTextColor = DpColors.TextPrimary,
                            unfocusedTextColor = DpColors.TextPrimary
                        )
                    )
                    Button(
                        onClick = { onRequestPair(phoneInput) },
                        colors = ButtonDefaults.buttonColors(containerColor = DpColors.WhatsAppGreen),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Get Code", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
                if (!pairingCode.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Enter in WhatsApp → Linked Devices → Link with phone number: $pairingCode",
                        color = DpColors.AccentCyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = lookupInput,
                onValueChange = { lookupInput = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("Name or 9198XXXXXXXX...", color = DpColors.TextMuted) },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = DpColors.WhatsAppGreen,
                    unfocusedBorderColor = DpColors.BorderSubtle,
                    focusedTextColor = DpColors.TextPrimary,
                    unfocusedTextColor = DpColors.TextPrimary,
                    focusedContainerColor = DpColors.SurfaceCard,
                    unfocusedContainerColor = DpColors.SurfaceCard
                )
            )
            Button(
                onClick = { onFetchDp(lookupInput, null) },
                enabled = status.connected && !isFetching && lookupInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = DpColors.WhatsAppGreen),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.height(52.dp)
            ) {
                if (isFetching) {
                    CircularProgressIndicator(color = Color(0xFF071A0E), modifier = Modifier.size(18.dp))
                } else {
                    Icon(Icons.Rounded.CloudDownload, contentDescription = "Fetch", modifier = Modifier.size(20.dp))
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            val filtered = contacts.filter {
                lookupInput.isBlank() ||
                    it.name.contains(lookupInput, ignoreCase = true) ||
                    it.phone.contains(lookupInput)
            }
            items(filtered, key = { it.jid }) { contact ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(DpColors.SurfaceCard)
                        .border(1.dp, DpColors.BorderSubtle, RoundedCornerShape(14.dp))
                        .clickable { onFetchDp(contact.name, contact.jid) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = contact.name,
                            color = DpColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (contact.phone.isNotBlank()) {
                            Text(text = "+${contact.phone}", color = DpColors.TextMuted, fontSize = 11.sp)
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = "Download Full-Res",
                        tint = DpColors.WhatsAppGreen
                    )
                }
            }
        }
    }
}

@Composable
private fun ListenerBadge(
    enabled: Boolean,
    connected: Boolean,
    onClick: () -> Unit
) {
    val bg = when {
        enabled && connected -> DpColors.WhatsAppGreen.copy(alpha = 0.16f)
        enabled -> DpColors.AccentCyan.copy(alpha = 0.16f)
        else -> DpColors.DangerRed.copy(alpha = 0.16f)
    }
    val fg = when {
        enabled && connected -> DpColors.WhatsAppGreen
        enabled -> DpColors.AccentCyan
        else -> DpColors.DangerRed
    }
    val label = when {
        enabled && connected -> "Listening"
        enabled -> "Standby"
        else -> "Grant Access"
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .border(1.dp, fg.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(fg)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun OnboardingBanner(onEnableClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(DpColors.SurfaceCard)
            .border(1.dp, DpColors.WhatsAppGreen.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.NotificationsActive,
                contentDescription = null,
                tint = DpColors.WhatsAppGreen
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Enable Notification Access",
                color = DpColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "DP Saver reads incoming WhatsApp & WA Business notification icons locally on your phone to save sender DPs to Pictures/DP Saver.",
            color = DpColors.TextMuted,
            fontSize = 12.sp
        )
        Spacer(modifier = Modifier.height(10.dp))
        Button(
            onClick = onEnableClick,
            colors = ButtonDefaults.buttonColors(containerColor = DpColors.WhatsAppGreen),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Open Notification Settings", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun TabSwitcher(selected: MainTab, onSelect: (MainTab) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(DpColors.SurfaceCard)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        MainTab.entries.forEach { tab ->
            val isSelected = tab == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isSelected) DpColors.SurfaceElevated else Color.Transparent)
                    .clickable { onSelect(tab) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = tab.title,
                    color = if (isSelected) DpColors.TextPrimary else DpColors.TextMuted,
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun DpGridCard(
    item: SavedDpItem,
    onClick: () -> Unit
) {
    val dateLabel = remember(item.dateAddedSec) {
        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(item.dateAddedSec * 1000L))
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.88f)
            .clip(RoundedCornerShape(16.dp))
            .background(DpColors.SurfaceCard)
            .border(1.dp, DpColors.BorderSubtle, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = item.contentUri,
            contentDescription = item.senderName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color(0xCC0D0F12))
                    )
                )
                .padding(10.dp)
        ) {
            Column {
                Text(
                    text = item.senderName,
                    color = DpColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.width}×${item.height} • $dateLabel",
                    color = DpColors.TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .clip(CircleShape)
                .background(Color(0x990D0F12))
                .padding(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = "Enhance",
                tint = DpColors.AccentCyan,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
private fun EmptyDpState(isListenerEnabled: Boolean) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = if (isListenerEnabled) DpColors.WhatsAppGreen else DpColors.TextMuted,
                modifier = Modifier.size(44.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = if (isListenerEnabled) "Waiting for incoming WhatsApp messages" else "No DPs saved yet",
                color = DpColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Incoming message avatars save automatically, or use the Full-Res tab with Baileys for original 640×640+ DPs.",
                color = DpColors.TextMuted,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun StatusSaverTab(
    treeUri: Uri?,
    items: List<StatusMediaItem>,
    onPickFolder: () -> Unit,
    onRefresh: () -> Unit,
    onSave: (StatusMediaItem) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onPickFolder,
                colors = ButtonDefaults.buttonColors(containerColor = DpColors.SurfaceElevated),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = DpColors.WhatsAppGreen, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (treeUri == null) "Select .Statuses Folder" else "Change Folder",
                    color = DpColors.TextPrimary,
                    fontSize = 13.sp
                )
            }
            if (treeUri != null) {
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = DpColors.TextPrimary)
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (treeUri == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Grant one-time SAF access to\nAndroid/media/com.whatsapp/WhatsApp/Media/.Statuses",
                    color = DpColors.TextMuted,
                    fontSize = 13.sp
                )
            }
        } else if (items.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "No viewed statuses found in that folder yet.",
                    color = DpColors.TextMuted,
                    fontSize = 13.sp
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(items, key = { it.uri.toString() }) { status ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.85f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(DpColors.SurfaceCard)
                            .border(1.dp, DpColors.BorderSubtle, RoundedCornerShape(16.dp))
                    ) {
                        AsyncImage(
                            model = status.uri,
                            contentDescription = status.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (status.isVideo) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(8.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x990D0F12))
                                    .padding(4.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Video", tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(DpColors.WhatsAppGreen)
                                .clickable { onSave(status) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Download, contentDescription = "Save", tint = Color(0xFF071A0E), modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Save", color = Color(0xFF071A0E), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(DpColors.SurfaceElevated)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = title, color = DpColors.TextPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF071A0E),
                checkedTrackColor = DpColors.WhatsAppGreen
            )
        )
    }
}
