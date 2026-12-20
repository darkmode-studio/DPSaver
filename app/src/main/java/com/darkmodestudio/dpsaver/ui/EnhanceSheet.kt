package com.darkmodestudio.dpsaver.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.darkmodestudio.dpsaver.enhance.DpEnhancer
import com.darkmodestudio.dpsaver.model.CropShape
import com.darkmodestudio.dpsaver.model.EnhanceConfig
import com.darkmodestudio.dpsaver.model.SavedDpItem
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun EnhanceDpDialog(
    item: SavedDpItem,
    viewModel: MainViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val companionStatus by viewModel.companionStatus.collectAsState()
    val isFetchingFullRes by viewModel.isFetchingFullRes.collectAsState()
    val watchlist by viewModel.watchlist.collectAsState()
    val isWatchlisted = item.senderName.trim().lowercase() in watchlist

    var sourceBitmap by remember(item.id) { mutableStateOf<Bitmap?>(null) }
    var enhancedBitmap by remember(item.id) { mutableStateOf<Bitmap?>(null) }
    var isProcessing by remember { mutableStateOf(true) }
    var config by remember { mutableStateOf(EnhanceConfig()) }

    LaunchedEffect(item.id) {
        sourceBitmap = viewModel.loadBitmapForUri(item.contentUri)
    }

    LaunchedEffect(sourceBitmap, config) {
        val src = sourceBitmap ?: return@LaunchedEffect
        isProcessing = true
        enhancedBitmap = DpEnhancer.enhance(src, config)
        isProcessing = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .background(DpColors.ObsidianBg),
            color = DpColors.ObsidianBg
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.senderName,
                            color = DpColors.TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        val dims = enhancedBitmap?.let { "${it.width}×${it.height}px" }
                            ?: "${item.width}×${item.height}px"
                        Text(
                            text = "DP Enhancer • $dims",
                            color = DpColors.AccentCyan,
                            fontSize = 12.sp
                        )
                    }
                    IconButton(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.toggleWatchlist(item.senderName)
                    }) {
                        Icon(
                            imageVector = if (isWatchlisted) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = "VIP Watchlist",
                            tint = if (isWatchlisted) DpColors.WhatsAppGreen else DpColors.TextMuted
                        )
                    }
                    IconButton(onClick = {
                        viewModel.deleteDp(item)
                        onDismiss()
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete",
                            tint = DpColors.DangerRed
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close",
                            tint = DpColors.TextPrimary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (companionStatus.connected) {
                                viewModel.fetchFullResDp(item.senderName)
                                onDismiss()
                            } else {
                                viewModel.setTab(MainTab.FullRes)
                                onDismiss()
                            }
                        },
                        enabled = !isFetchingFullRes,
                        modifier = Modifier.weight(1f).height(42.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = DpColors.SurfaceElevated),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, tint = DpColors.WhatsAppGreen, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (companionStatus.connected) "Fetch Original DP" else "Link Full-Res",
                            color = DpColors.WhatsAppGreen,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    val hasSharpStudio = remember {
                        context.packageManager.getLaunchIntentForPackage("com.sandeep.upscalestudio") != null
                    }
                    if (hasSharpStudio) {
                        Button(
                            onClick = {
                                val bmp = enhancedBitmap ?: sourceBitmap ?: return@Button
                                scope.launch {
                                    val shareUri: Uri = viewModel.createShareUri(bmp, item.senderName) ?: item.contentUri
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "image/png"
                                        setPackage("com.sandeep.upscalestudio")
                                        putExtra(Intent.EXTRA_STREAM, shareUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(intent)
                                }
                            },
                            modifier = Modifier.weight(1f).height(42.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = DpColors.SurfaceElevated),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = DpColors.AccentCyan, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Sharp Studio", color = DpColors.AccentCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(DpColors.SurfaceCard)
                        .border(1.dp, DpColors.BorderSubtle, RoundedCornerShape(20.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    val displayBmp = enhancedBitmap ?: sourceBitmap
                    if (displayBmp != null) {
                        Image(
                            bitmap = displayBmp.asImageBitmap(),
                            contentDescription = item.senderName,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit
                        )
                    }
                    if (isProcessing) {
                        CircularProgressIndicator(
                            color = DpColors.WhatsAppGreen,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text("Upscale", color = DpColors.TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 3, 4).forEach { scale ->
                        TactilePill(
                            label = "${scale}x",
                            selected = config.scale == scale,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                config = config.copy(scale = scale)
                            }
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    CropShape.entries.forEach { shape ->
                        TactilePill(
                            label = shape.label,
                            selected = config.cropShape == shape,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                config = config.copy(cropShape = shape)
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                EnhanceSlider(
                    label = "Denoise",
                    valueText = "${(config.denoise * 100).roundToInt()}%",
                    value = config.denoise,
                    range = 0f..1f,
                    onValueChange = { config = config.copy(denoise = it) }
                )

                EnhanceSlider(
                    label = "Crispness",
                    valueText = "${(config.sharpness * 100).roundToInt()}%",
                    value = config.sharpness,
                    range = 0f..1f,
                    onValueChange = { config = config.copy(sharpness = it) }
                )

                EnhanceSlider(
                    label = "Contrast",
                    valueText = "${((config.contrast - 1f) * 100).roundToInt()}%",
                    value = config.contrast,
                    range = 0.85f..1.35f,
                    onValueChange = { config = config.copy(contrast = it) }
                )

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            val bmp = enhancedBitmap ?: return@Button
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            viewModel.saveEnhancedBitmap(item.senderName, bmp)
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f).height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = DpColors.WhatsAppGreen),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save HD", fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = {
                            val bmp = enhancedBitmap ?: return@OutlinedButton
                            scope.launch {
                                val shareUri = viewModel.createShareUri(bmp, item.senderName) ?: item.contentUri
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "image/png"
                                    putExtra(Intent.EXTRA_STREAM, shareUri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "Share DP"))
                            }
                        },
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, tint = DpColors.TextPrimary, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Share", color = DpColors.TextPrimary)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                    onClick = {
                        val bmp = enhancedBitmap ?: return@OutlinedButton
                        scope.launch {
                            val attachUri = viewModel.createShareUri(bmp, item.senderName) ?: item.contentUri
                            val attachIntent = Intent(Intent.ACTION_ATTACH_DATA).apply {
                                addCategory(Intent.CATEGORY_DEFAULT)
                                setDataAndType(attachUri, "image/png")
                                putExtra("mimeType", "image/png")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            try {
                                context.startActivity(Intent.createChooser(attachIntent, "Set as Contact Photo"))
                            } catch (_: Exception) {
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Person, contentDescription = null, tint = DpColors.AccentCyan, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Set as Contact Photo / Wallpaper", color = DpColors.TextPrimary, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun TactilePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bg = if (selected) DpColors.WhatsAppGreen.copy(alpha = 0.2f) else DpColors.SurfaceElevated
    val border = if (selected) DpColors.WhatsAppGreen else DpColors.BorderSubtle
    val textColor = if (selected) DpColors.WhatsAppGreen else DpColors.TextPrimary

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(text = label, color = textColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun EnhanceSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, color = DpColors.TextMuted, fontSize = 12.sp)
            Text(valueText, color = DpColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = DpColors.WhatsAppGreen,
                activeTrackColor = DpColors.WhatsAppGreen,
                inactiveTrackColor = DpColors.SurfaceElevated
            )
        )
    }
}
