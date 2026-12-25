package com.meloder.app.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.DownloadStatus
import com.meloder.app.domain.model.DownloadTask
import com.meloder.app.domain.model.ExtractionEngine
import com.meloder.app.domain.model.ExtractionErrorCode
import com.meloder.app.domain.model.MediaType
import com.meloder.app.domain.model.Platform
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

@Entity(
    tableName = "downloads",
    indices = [
        Index(value = ["batchId"]),
        Index(value = ["status"]),
        Index(value = ["createdAtMillis"]),
    ],
)
data class DownloadEntity(
    @PrimaryKey
    val id: String,
    val batchId: String?,
    val itemIndex: Int,
    val platform: String,
    val sourceUrl: String,
    val directMediaUrl: String?,
    val requestHeadersJson: String,
    val extractionEngine: String,
    val ytDlpPlaylistIndex: Int?,
    val title: String,
    val author: String?,
    val thumbnailUrl: String?,
    val mediaType: String,
    val preset: String,
    val status: String,
    val progressPercent: Int,
    val downloadedBytes: Long,
    val totalBytes: Long?,
    val speedBytesPerSec: Long?,
    val etaSeconds: Long?,
    val mediaStoreUri: String?,
    val relativePath: String?,
    val fileName: String?,
    val mimeType: String?,
    val errorCode: String?,
    val errorMessage: String?,
    val createdAtMillis: Long,
    val completedAtMillis: Long?,
)

private val headersJson = Json { ignoreUnknownKeys = true }

fun Map<String, String>.encodeHeadersToJson(): String {
    if (isEmpty()) return "{}"
    return JsonObject(mapValues { (_, v) -> JsonPrimitive(v) }).toString()
}

fun String.decodeHeadersFromJson(): Map<String, String> {
    if (isBlank() || this == "{}") return emptyMap()
    return runCatching {
        headersJson.parseToJsonElement(this).jsonObject.entries.mapNotNull { (k, v) ->
            val str = (v as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            k to str
        }.toMap()
    }.getOrDefault(emptyMap())
}

fun DownloadEntity.toDomain(): DownloadTask = DownloadTask(
    id = id,
    batchId = batchId,
    itemIndex = itemIndex,
    platform = enumValueOrDefault(platform, Platform.YOUTUBE),
    sourceUrl = sourceUrl,
    directMediaUrl = directMediaUrl,
    requestHeaders = requestHeadersJson.decodeHeadersFromJson(),
    extractionEngine = enumValueOrDefault(extractionEngine, ExtractionEngine.YTDLP),
    ytDlpPlaylistIndex = ytDlpPlaylistIndex,
    title = title,
    author = author,
    thumbnailUrl = thumbnailUrl,
    mediaType = enumValueOrDefault(mediaType, MediaType.VIDEO),
    preset = enumValueOrDefault(preset, DownloadPreset.VIDEO_BEST),
    status = enumValueOrDefault(status, DownloadStatus.FAILED),
    progressPercent = progressPercent,
    downloadedBytes = downloadedBytes,
    totalBytes = totalBytes,
    speedBytesPerSec = speedBytesPerSec,
    etaSeconds = etaSeconds,
    mediaStoreUri = mediaStoreUri,
    relativePath = relativePath,
    fileName = fileName,
    mimeType = mimeType,
    errorCode = errorCode?.let { code ->
        ExtractionErrorCode.entries.firstOrNull { it.name == code }
    },
    errorMessage = errorMessage,
    createdAtMillis = createdAtMillis,
    completedAtMillis = completedAtMillis,
)

private inline fun <reified T : Enum<T>> enumValueOrDefault(name: String, default: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: default
