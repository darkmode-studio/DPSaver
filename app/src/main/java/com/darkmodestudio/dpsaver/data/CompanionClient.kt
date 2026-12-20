package com.darkmodestudio.dpsaver.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.darkmodestudio.dpsaver.model.BridgeStatusItem
import com.darkmodestudio.dpsaver.model.CompanionContact
import com.darkmodestudio.dpsaver.model.CompanionStatus
import com.darkmodestudio.dpsaver.model.DpChangeEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

object CompanionClient {

    private fun HttpURLConnection.applyAuth(authToken: String) {
        if (authToken.isNotBlank()) {
            setRequestProperty("Authorization", "Bearer ${authToken.trim()}")
        }
    }

    suspend fun getStatus(baseUrl: String, authToken: String = ""): CompanionStatus = withContext(Dispatchers.IO) {
        try {
            val conn = (URL("${baseUrl.trimEnd('/')}/status").openConnection() as HttpURLConnection).apply {
                connectTimeout = 2500
                readTimeout = 3000
                applyAuth(authToken)
            }
            if (conn.responseCode != 200) return@withContext CompanionStatus(reachable = false)
            val json = JSONObject(conn.inputStream.bufferedReader().use(BufferedReader::readText))
            CompanionStatus(
                reachable = true,
                connected = json.optBoolean("connected", false),
                user = json.optString("user").takeIf { it.isNotBlank() && it != "null" },
                contactsCount = json.optInt("contactsCount", 0),
                pairingCode = json.optString("pairingCode").takeIf { it.isNotBlank() && it != "null" },
                recentChangesCount = json.optInt("recentChangesCount", 0),
                statusesCount = json.optInt("statusesCount", 0),
                authProtected = json.optBoolean("authProtected", false)
            )
        } catch (_: Exception) {
            CompanionStatus(reachable = false)
        }
    }

    suspend fun requestPairingCode(
        baseUrl: String,
        phone: String,
        authToken: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val conn = (URL("${baseUrl.trimEnd('/')}/pair").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 15000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                applyAuth(authToken)
            }
            OutputStreamWriter(conn.outputStream).use {
                it.write(JSONObject().put("phone", phone).toString())
            }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use(BufferedReader::readText) ?: "{}"
            val json = JSONObject(body)
            if (conn.responseCode in 200..299) {
                val code = json.optString("code")
                if (code.isNotBlank()) Result.success(code)
                else Result.failure(IllegalStateException(json.optString("message", "Already connected")))
            } else {
                Result.failure(IllegalStateException(json.optString("error", "Pairing failed")))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchContacts(
        baseUrl: String,
        query: String = "",
        authToken: String = ""
    ): List<CompanionContact> = withContext(Dispatchers.IO) {
        try {
            val q = URLEncoder.encode(query, "UTF-8")
            val conn = (URL("${baseUrl.trimEnd('/')}/contacts?q=$q").openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = 5000
                applyAuth(authToken)
            }
            if (conn.responseCode != 200) return@withContext emptyList()
            val json = JSONObject(conn.inputStream.bufferedReader().use(BufferedReader::readText))
            val arr = json.optJSONArray("contacts") ?: return@withContext emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.getJSONObject(i)
                    add(
                        CompanionContact(
                            jid = item.optString("jid"),
                            name = item.optString("name"),
                            phone = item.optString("phone")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchRecentChanges(
        baseUrl: String,
        sinceMs: Long = 0L,
        authToken: String = ""
    ): List<DpChangeEvent> = withContext(Dispatchers.IO) {
        try {
            val conn = (URL("${baseUrl.trimEnd('/')}/changes?since=$sinceMs").openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = 5000
                applyAuth(authToken)
            }
            if (conn.responseCode != 200) return@withContext emptyList()
            val json = JSONObject(conn.inputStream.bufferedReader().use(BufferedReader::readText))
            val arr = json.optJSONArray("changes") ?: return@withContext emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.getJSONObject(i)
                    add(
                        DpChangeEvent(
                            jid = item.optString("jid"),
                            name = item.optString("name"),
                            timestampMs = item.optLong("timestampMs", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchStatuses(
        baseUrl: String,
        authToken: String = ""
    ): List<BridgeStatusItem> = withContext(Dispatchers.IO) {
        try {
            val conn = (URL("${baseUrl.trimEnd('/')}/statuses").openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = 5000
                applyAuth(authToken)
            }
            if (conn.responseCode != 200) return@withContext emptyList()
            val json = JSONObject(conn.inputStream.bufferedReader().use(BufferedReader::readText))
            val arr = json.optJSONArray("statuses") ?: return@withContext emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        BridgeStatusItem(
                            id = obj.optString("id"),
                            senderJid = obj.optString("senderJid"),
                            senderName = obj.optString("senderName", "WhatsApp"),
                            type = obj.optString("type", "image"),
                            caption = obj.optString("caption", ""),
                            mimeType = obj.optString("mimeType", "image/jpeg"),
                            fileName = obj.optString("fileName", ""),
                            timestampMs = obj.optLong("timestampMs", 0L),
                            sizeBytes = obj.optLong("sizeBytes", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun downloadStatusMedia(
        baseUrl: String,
        id: String,
        authToken: String = ""
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        try {
            val encodedId = URLEncoder.encode(id, "UTF-8")
            val conn = (URL("${baseUrl.trimEnd('/')}/status-media?id=$encodedId").openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 20000
                applyAuth(authToken)
            }
            if (conn.responseCode !in 200..299) {
                return@withContext Result.failure(IllegalStateException("Status expired or unavailable"))
            }
            val bytes = conn.inputStream.use { it.readBytes() }
            Result.success(bytes)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchFullResDp(
        baseUrl: String,
        queryOrPhone: String,
        jid: String? = null,
        authToken: String = ""
    ): Result<Pair<String, Bitmap>> = withContext(Dispatchers.IO) {
        try {
            val param = if (!jid.isNullOrBlank()) {
                "jid=${URLEncoder.encode(jid, "UTF-8")}"
            } else {
                "query=${URLEncoder.encode(queryOrPhone, "UTF-8")}"
            }
            val conn = (URL("${baseUrl.trimEnd('/')}/dp?$param&download=1").openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 15000
                applyAuth(authToken)
            }
            if (conn.responseCode !in 200..299) {
                val errBody = conn.errorStream?.bufferedReader()?.use(BufferedReader::readText) ?: "{}"
                val msg = runCatching { JSONObject(errBody).optString("error") }.getOrNull()
                    ?.takeIf { it.isNotBlank() } ?: "Could not fetch full-res DP"
                return@withContext Result.failure(IllegalStateException(msg))
            }
            val rawName = conn.getHeaderField("X-Contact-Name")
            val contactName = if (!rawName.isNullOrBlank()) {
                URLDecoder.decode(rawName, "UTF-8")
            } else {
                queryOrPhone
            }
            val bitmap = conn.inputStream.use { BitmapFactory.decodeStream(it) }
                ?: return@withContext Result.failure(IllegalStateException("Invalid image response"))
            Result.success(contactName to bitmap)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
