package com.meloder.app.data.storage

import com.meloder.app.domain.model.DownloadPreset
import com.meloder.app.domain.model.MediaType
import com.meloder.app.domain.model.Platform
import java.io.File

data class SavedMediaResult(
    val mediaStoreUri: String,
    val relativePath: String,
    val fileName: String,
    val mimeType: String,
)

interface MediaStoreWriter {
    suspend fun saveToMediaStore(
        stagedFile: File,
        platform: Platform,
        mediaType: MediaType,
        preset: DownloadPreset,
        suggestedTitle: String,
        mimeTypeHint: String? = null,
    ): Result<SavedMediaResult>

    suspend fun deleteMediaUri(mediaStoreUri: String): Boolean
}
