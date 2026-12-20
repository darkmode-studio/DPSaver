package com.darkmodestudio.dpsaver.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.darkmodestudio.dpsaver.model.BridgeStatusItem
import com.darkmodestudio.dpsaver.model.SavedDpItem
import com.darkmodestudio.dpsaver.model.StatusMediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

object DpMediaRepository {

    private const val DP_FOLDER_NAME = "DP Saver"
    private const val STATUS_FOLDER_NAME = "DP Saver/Statuses"

    enum class SaveOutcome {
        SAVED,
        DUPLICATE_SKIPPED,
        PLACEHOLDER_SKIPPED,
        FAILED
    }

    fun sanitizeSenderName(raw: String?): String {
        val cleaned = (raw ?: "")
            .replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(40)
        return if (cleaned.isBlank()) "WhatsApp_Contact" else cleaned.replace(' ', '_')
    }

    fun computeBitmapHash12(bitmap: Bitmap): String {
        val normalized = if (bitmap.config == Bitmap.Config.ARGB_8888) {
            bitmap
        } else {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }
        val buffer = ByteBuffer.allocate(normalized.byteCount)
        normalized.copyPixelsToBuffer(buffer)
        val digest = MessageDigest.getInstance("SHA-256").digest(buffer.array())
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }

    /**
     * 64-bit difference hash (dHash) on a 9x8 grayscale downsample.
     * Catches near-identical re-compressed or slightly re-scaled avatars.
     */
    fun computeDHash64(bitmap: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                val left = luminance(scaled.getPixel(x, y))
                val right = luminance(scaled.getPixel(x + 1, y))
                if (left > right) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        if (scaled !== bitmap) scaled.recycle()
        return hash
    }

    private fun luminance(pixel: Int): Int {
        val r = (pixel ushr 16) and 0xFF
        val g = (pixel ushr 8) and 0xFF
        val b = pixel and 0xFF
        return (r * 77 + g * 150 + b * 29) ushr 8
    }

    /**
     * Filters out flat 2-tone default silhouette placeholders (like WhatsApp's grey person icon)
     * while preserving genuine photography including B&W portraits.
     */
    fun isLikelyPlaceholderAvatar(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 16 || h < 16) return true
        val sample = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
        val bins = IntArray(32)
        var opaqueCount = 0
        for (y in 0 until 24) {
            for (x in 0 until 24) {
                val p = sample.getPixel(x, y)
                val a = (p ushr 24) and 0xFF
                if (a < 200) continue
                opaqueCount++
                val lum = luminance(p)
                bins[(lum / 8).coerceIn(0, 31)]++
            }
        }
        if (sample !== bitmap) sample.recycle()
        if (opaqueCount < 32) return true
        val top3 = bins.sortedDescending().take(3).sum()
        return (top3.toFloat() / opaqueCount.toFloat()) > 0.94f
    }

    fun saveDpIfNew(
        context: Context,
        senderName: String,
        bitmap: Bitmap,
        isFullRes: Boolean = false
    ): SaveOutcome {
        if (bitmap.width < 16 || bitmap.height < 16) return SaveOutcome.FAILED
        if (!isFullRes && isLikelyPlaceholderAvatar(bitmap)) {
            return SaveOutcome.PLACEHOLDER_SKIPPED
        }

        val prefs = DpPreferences(context)
        val safeSender = sanitizeSenderName(senderName)
        val hash12 = computeBitmapHash12(bitmap)
        val tierPrefix = if (isFullRes) "hd_" else ""
        val dedupeKey = "${tierPrefix}${safeSender.lowercase()}_$hash12"

        if (prefs.hasSeenHash(dedupeKey) || existsInMediaStoreByHash(context, safeSender, hash12)) {
            prefs.markHashSeen(dedupeKey)
            return SaveOutcome.DUPLICATE_SKIPPED
        }

        val dHash = computeDHash64(bitmap)
        val dHashScope = "${tierPrefix}${safeSender.lowercase()}"
        if (prefs.hasSeenNearDHash(dHashScope, dHash, maxHamming = 4)) {
            prefs.markHashSeen(dedupeKey)
            return SaveOutcome.DUPLICATE_SKIPPED
        }

        val fileName = if (isFullRes) {
            "DP_${safeSender}_HD_${System.currentTimeMillis()}_$hash12.png"
        } else {
            "DP_${safeSender}_${System.currentTimeMillis()}_$hash12.png"
        }

        val savedUri = writePngToMediaStore(context, fileName, bitmap)
        return if (savedUri != null) {
            prefs.markHashSeen(dedupeKey)
            prefs.markDHashSeen(dHashScope, dHash)
            SaveOutcome.SAVED
        } else {
            SaveOutcome.FAILED
        }
    }

    suspend fun saveEnhancedDp(
        context: Context,
        senderName: String,
        bitmap: Bitmap
    ): Uri? = withContext(Dispatchers.IO) {
        val safeSender = sanitizeSenderName(senderName)
        val hash12 = computeBitmapHash12(bitmap)
        val fileName = "DP_${safeSender}_HD_${System.currentTimeMillis()}_$hash12.png"
        writePngToMediaStore(context, fileName, bitmap)
    }

    private fun existsInMediaStoreByHash(
        context: Context,
        safeSender: String,
        hash12: String
    ): Boolean {
        val projection = arrayOf(MediaStore.Images.Media._ID)
        val selection = "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?"
        val args = arrayOf("DP_${safeSender}_%_$hash12.png")
        return try {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                null
            )?.use { cursor -> cursor.count > 0 } ?: false
        } catch (_: Exception) {
            false
        }
    }

    private fun writePngToMediaStore(
        context: Context,
        fileName: String,
        bitmap: Bitmap
    ): Uri? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_PICTURES}/$DP_FOLDER_NAME"
                    )
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        resolver.delete(uri, null, null)
                        return null
                    }
                } ?: run {
                    resolver.delete(uri, null, null)
                    return null
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    DP_FOLDER_NAME
                )
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, fileName)
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/png"), null)
                Uri.fromFile(file)
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun loadSavedDps(context: Context): List<SavedDpItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<SavedDpItem>()
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT
        )
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?"
        } else {
            @Suppress("DEPRECATION")
            "${MediaStore.Images.Media.DATA} LIKE ? AND ${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?"
        }
        val selectionArgs = arrayOf("%$DP_FOLDER_NAME%", "DP_%")
        val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"

        try {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val widthCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val heightCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val displayName = cursor.getString(nameCol) ?: continue
                    val w = cursor.getInt(widthCol)
                    val h = cursor.getInt(heightCol)
                    val uri = ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        id
                    )
                    items.add(
                        SavedDpItem(
                            id = id,
                            contentUri = uri,
                            displayName = displayName,
                            senderName = parseSenderFromFilename(displayName),
                            dateAddedSec = cursor.getLong(dateCol),
                            sizeBytes = cursor.getLong(sizeCol),
                            width = w,
                            height = h,
                            isFullRes = displayName.contains("_HD_") || (w >= 480 && h >= 480)
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
        items
    }

    fun parseSenderFromFilename(displayName: String): String {
        val base = displayName.substringBeforeLast('.')
        val stripped = base.removePrefix("DP_")
        val parts = stripped.split("_")
        return when {
            parts.size >= 4 && parts[parts.size - 3] == "HD" ->
                parts.dropLast(3).joinToString(" ")
            parts.size >= 3 && parts[parts.size - 2] == "HD" ->
                parts.dropLast(2).joinToString(" ")
            parts.size >= 3 ->
                parts.dropLast(2).joinToString(" ")
            else -> stripped.replace('_', ' ')
        }.ifBlank { "WhatsApp Contact" }
    }

    suspend fun deleteDp(context: Context, item: SavedDpItem): Boolean = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.delete(item.contentUri, null, null) > 0
        } catch (_: Exception) {
            false
        }
    }

    fun loadSavedStatusNames(context: Context): Set<String> {
        val names = mutableSetOf<String>()
        val collections = listOf(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        )
        val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME)
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
        val args = arrayOf("Status_%")
        for (col in collections) {
            try {
                context.contentResolver.query(col, projection, selection, args, null)?.use { c ->
                    val nameIdx = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    while (c.moveToNext()) {
                        val n = c.getString(nameIdx) ?: continue
                        names.add(n.removePrefix("Status_"))
                    }
                }
            } catch (_: Exception) {
            }
        }
        return names
    }

    /**
     * Fast SAF query via DocumentsContract (5-10x faster than DocumentFile.listFiles()).
     */
    suspend fun loadStatusesFromSaf(
        context: Context,
        treeUri: Uri
    ): List<StatusMediaItem> = withContext(Dispatchers.IO) {
        val savedNames = loadSavedStatusNames(context)
        val results = mutableListOf<StatusMediaItem>()

        try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_SIZE
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val modIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val sizeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)

                while (cursor.moveToNext()) {
                    val childId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    if (name.startsWith(".")) continue
                    val lower = name.lowercase()
                    val isVideo = lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".3gp")
                    val isImage = lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp")
                    if (!isVideo && !isImage) continue

                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                    results.add(
                        StatusMediaItem(
                            uri = docUri,
                            name = name,
                            isVideo = isVideo,
                            lastModified = cursor.getLong(modIdx),
                            sizeBytes = cursor.getLong(sizeIdx),
                            isSaved = name in savedNames
                        )
                    )
                }
            }
        } catch (_: Exception) {
            // Fallback to DocumentFile if DocumentsContract query fails on specific OEMs
            val docTree = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext emptyList()
            docTree.listFiles().forEach { file ->
                if (!file.isFile) return@forEach
                val name = file.name ?: return@forEach
                if (name.startsWith(".")) return@forEach
                val lower = name.lowercase()
                val isVideo = lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".3gp")
                val isImage = lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp")
                if (!isVideo && !isImage) return@forEach
                results.add(
                    StatusMediaItem(
                        uri = file.uri,
                        name = name,
                        isVideo = isVideo,
                        lastModified = file.lastModified(),
                        sizeBytes = file.length(),
                        isSaved = name in savedNames
                    )
                )
            }
        }

        results.sortedByDescending { it.lastModified }
    }

    suspend fun saveStatusToGallery(
        context: Context,
        item: StatusMediaItem
    ): Uri? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mime = if (item.isVideo) "video/mp4" else "image/jpeg"
        val collection = if (item.isVideo) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val relBase = if (item.isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        val fileName = "Status_${item.name}"

        return@withContext try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "$relBase/$STATUS_FOLDER_NAME")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val destUri = resolver.insert(collection, values) ?: return@withContext null
                resolver.openInputStream(item.uri)?.use { input ->
                    resolver.openOutputStream(destUri)?.use { output ->
                        input.copyTo(output)
                    }
                }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(destUri, values, null, null)
                destUri
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(relBase), STATUS_FOLDER_NAME)
                if (!dir.exists()) dir.mkdirs()
                val outFile = File(dir, fileName)
                resolver.openInputStream(item.uri)?.use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                }
                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf(mime), null)
                Uri.fromFile(outFile)
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveBridgeStatusBytes(
        context: Context,
        item: BridgeStatusItem,
        bytes: ByteArray
    ): Uri? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val isVideo = item.isVideo
        val mime = item.mimeType.ifBlank { if (isVideo) "video/mp4" else "image/jpeg" }
        val collection = if (isVideo) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val relBase = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        val fileName = "Status_${item.fileName.ifBlank { "${sanitizeSenderName(item.senderName)}_${item.id}.${if (isVideo) "mp4" else "jpg"}" }}"

        return@withContext try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "$relBase/$STATUS_FOLDER_NAME")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val destUri = resolver.insert(collection, values) ?: return@withContext null
                resolver.openOutputStream(destUri)?.use { output ->
                    output.write(bytes)
                }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(destUri, values, null, null)
                destUri
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(relBase), STATUS_FOLDER_NAME)
                if (!dir.exists()) dir.mkdirs()
                val outFile = File(dir, fileName)
                FileOutputStream(outFile).use { output ->
                    output.write(bytes)
                }
                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf(mime), null)
                Uri.fromFile(outFile)
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveStatusesBatch(
        context: Context,
        items: List<StatusMediaItem>
    ): Int = withContext(Dispatchers.IO) {
        var saved = 0
        for (item in items) {
            if (item.isSaved) continue
            if (saveStatusToGallery(context, item) != null) {
                saved++
            }
        }
        saved
    }
}
