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
    val height: Int
)

data class StatusMediaItem(
    val uri: Uri,
    val name: String,
    val isVideo: Boolean,
    val lastModified: Long,
    val sizeBytes: Long
)

data class CompanionContact(
    val jid: String,
    val name: String,
    val phone: String
)

data class CompanionStatus(
    val reachable: Boolean = false,
    val connected: Boolean = false,
    val user: String? = null,
    val contactsCount: Int = 0,
    val pairingCode: String? = null
)

enum class CropShape(val label: String) {
    Original("Original"),
    Circle("Circle")
}

data class EnhanceConfig(
    val scale: Int = 2,
    val denoise: Float = 0f,
    val sharpness: Float = 0.65f,
    val contrast: Float = 1.06f,
    val cropShape: CropShape = CropShape.Original
)
