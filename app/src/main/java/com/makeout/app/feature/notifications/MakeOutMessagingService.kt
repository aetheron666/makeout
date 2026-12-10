package com.makeout.app.feature.notifications

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.makeout.app.MainActivity
import com.makeout.app.R

/**
 * Push handling. FCM is a delivery channel only — the message itself is already
 * persisted in Postgres by the time a push is sent, and the client refetches on
 * open. Previews are opt-in and off by default.
 */
class MakeOutMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        // Token registration is retried by the app when it next comes online.
        PushTokenRegistrar.cachePendingToken(this, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val payload = message.data
        val type = payload["type"] ?: "generic"
        val conversationId = payload["conversation_id"]
        val previewEnabled = payload["preview_enabled"] == "true"

        val title = when (type) {
            "message" -> payload["sender_name"] ?: "New message"
            "match" -> "It's a match!"
            "like" -> "Someone liked you"
            "view" -> "Someone viewed your profile"
            "security" -> "Account security"
            else -> payload["title"] ?: "MakeOut"
        }

        val body = when {
            type == "message" && previewEnabled -> payload["body"] ?: "You have a new message"
            type == "message" -> "You have a new message"
            else -> payload["body"] ?: ""
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val deepLink = if (conversationId != null) "makeout://app/chat/$conversationId" else "makeout://app"
        val intent = Intent(this, MainActivity::class.java).apply {
            data = Uri.parse(deepLink)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtras(bundleOf("conversation_id" to conversationId))
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            deepLink.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val channel = when (type) {
            "message" -> NotificationChannels.MESSAGES
            "match" -> NotificationChannels.MATCHES
            "security" -> NotificationChannels.SECURITY
            else -> NotificationChannels.ACTIVITY
        }

        val notification = NotificationCompat.Builder(this, channel)
            // Monochrome status-bar icon: the full-colour launcher icon is never
            // used here, and the system tints this silhouette on both surfaces.
            .setSmallIcon(R.drawable.ic_stat_makeout)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .setGroup(type)
            .build()

        NotificationManagerCompat.from(this).notify(
            payload["notification_id"]?.hashCode() ?: System.currentTimeMillis().toInt(),
            notification,
        )
    }
}

/** Persists a rotated token until the next authenticated sync can register it. */
object PushTokenRegistrar {
    private const val PREFS = "makeout_push"
    private const val KEY = "pending_token"

    fun cachePendingToken(context: android.content.Context, token: String) {
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            .edit().putString(KEY, token).apply()
    }

    fun pendingToken(context: android.content.Context): String? =
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            .getString(KEY, null)

    fun clear(context: android.content.Context) {
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            .edit().remove(KEY).apply()
    }
}
