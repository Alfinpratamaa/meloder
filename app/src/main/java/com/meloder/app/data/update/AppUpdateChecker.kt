package com.meloder.app.data.update

import com.meloder.app.domain.model.AppUpdateInfo

interface AppUpdateChecker {
    suspend fun checkForUpdate(): Result<AppUpdateInfo>

    companion object {
        const val DEFAULT_REPO_SLUG: String = "Alfinpratamaa/meloder"
    }
}
