package com.darkmodestudio.dpsaver.model

import android.net.Uri

data class SavedDpItem(
    val id: Long,
    val contentUri: Uri,
    val displayName: String,
    val senderName: String,
    val dateAddedSec: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val isFullRes: Boolean = false
)

data class ContactDpGroup(
    val senderName: String,
    val latest: SavedDpItem,
    val history: List<SavedDpItem>,
    val isWatchlisted: Boolean = false
)

data class StatusMediaItem(
    val uri: Uri,
    val name: String,
    val isVideo: Boolean,
    val lastModified: Long,
    val sizeBytes: Long,
    val isSaved: Boolean = false
)

data class CompanionContact(
    val jid: String,
    val name: String,
    val phone: String
)

data class DpChangeEvent(
    val jid: String,
    val name: String,
    val timestampMs: Long
)

data class CompanionStatus(
    val reachable: Boolean = false,
    val connected: Boolean = false,
    val user: String? = null,
    val contactsCount: Int = 0,
    val pairingCode: String? = null,
    val recentChangesCount: Int = 0,
    val statusesCount: Int = 0,
    val authProtected: Boolean = false
)

enum class CropShape(val label: String) {
    Original("Original"),
    Circle("Circle"),
    SquarePad("Pad")
}

data class EnhanceConfig(
    val scale: Int = 2,
    val denoise: Float = 0f,
    val sharpness: Float = 0.65f,
    val contrast: Float = 1.06f,
    val cropShape: CropShape = CropShape.Original
)

data class BridgeStatusItem(
    val id: String,
    val senderJid: String,
    val senderName: String,
    val type: String,
    val caption: String,
    val mimeType: String,
    val fileName: String,
    val timestampMs: Long,
    val sizeBytes: Long,
    val isSaved: Boolean = false
) {
    val isVideo: Boolean get() = type == "video"
}
