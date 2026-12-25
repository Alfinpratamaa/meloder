package com.meloder.app.worker

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo

class DownloadNotificationManager(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val systemManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    init {
        ensureChannel()
    }

    fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Downloads",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Shows progress and completion status for Meloder downloads"
            setShowBadge(false)
        }
        systemManager.createNotificationChannel(channel)
    }

    fun createForegroundInfo(
        notificationId: Int,
        title: String,
        progressPercent: Int,
    ): ForegroundInfo {
        val notification = buildProgressNotification(title, progressPercent)
        return ForegroundInfo(
            notificationId,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    }

    fun updateProgress(
        notificationId: Int,
        title: String,
        progressPercent: Int,
    ) {
        postSafely(notificationId, buildProgressNotification(title, progressPercent))
    }

    fun notifyCompleted(title: String, relativePath: String) {
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Saved: $title")
            .setContentText(relativePath)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        postSafely((title + relativePath).hashCode() and 0x7FFFFFFF, notification)
    }

    fun notifyFailed(title: String, reason: String) {
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Failed: $title")
            .setContentText(reason)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        postSafely((title + "fail").hashCode() and 0x7FFFFFFF, notification)
    }

    private fun buildProgressNotification(title: String, progressPercent: Int): Notification {
        val indeterminate = progressPercent !in 0..100
        return NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(if (indeterminate) "Downloading…" else "$progressPercent%")
            .setProgress(100, if (indeterminate) 0 else progressPercent, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun postSafely(id: Int, notification: Notification) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val compat = NotificationManagerCompat.from(appContext)
        if (!compat.areNotificationsEnabled()) return
        try {
            compat.notify(id, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS denied or revoked on API 33+
        }
    }

    companion object {
        const val CHANNEL_ID = "meloder_downloads"
    }
}
