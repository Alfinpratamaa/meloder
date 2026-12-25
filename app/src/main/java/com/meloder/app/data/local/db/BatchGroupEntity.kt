package com.meloder.app.data.local.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.meloder.app.domain.model.DownloadBatch
import com.meloder.app.domain.model.Platform

@Entity(tableName = "batch_groups")
data class BatchGroupEntity(
    @PrimaryKey
    val batchId: String,
    val sourceUrl: String,
    val platform: String,
    val title: String,
    val author: String?,
    val thumbnailUrl: String?,
    val totalItems: Int,
    val createdAtMillis: Long,
)

fun BatchGroupEntity.toDomain(): DownloadBatch = DownloadBatch(
    batchId = batchId,
    sourceUrl = sourceUrl,
    platform = Platform.entries.firstOrNull { it.name == platform } ?: Platform.YOUTUBE,
    title = title,
    author = author,
    thumbnailUrl = thumbnailUrl,
    totalItems = totalItems,
    createdAtMillis = createdAtMillis,
)
