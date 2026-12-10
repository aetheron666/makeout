package com.makeout.app.feature.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.content.ContextCompat

/** Notification channels. Message previews stay off the lock screen by default. */
object NotificationChannels {
    const val MESSAGES = "messages"
    const val MATCHES = "matches"
    const val ACTIVITY = "activity"
    const val SECURITY = "security"

    fun createAll(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = ContextCompat.getSystemService(context, NotificationManager::class.java) ?: return

        manager.createNotificationChannel(
            NotificationChannel(MESSAGES, "Messages", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "New messages from your matches"
                enableVibration(true)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(MATCHES, "Matches", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "New mutual matches"
                enableVibration(true)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(ACTIVITY, "Likes and views", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "New likes and profile visitors"
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(SECURITY, "Account", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Sign-in, security and account changes"
            },
        )
    }
}
