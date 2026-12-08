package com.teslakey.companion.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.teslakey.companion.MainActivity
import com.teslakey.companion.R

/**
 * Firebase Cloud Messaging receiver for TeslaMedia push notifications.
 *
 * NOTE: Does NOT connect directly to Firebase Realtime Database.
 * Only registers an FCM push token (when google-services.json is configured) and shows notifications.
 */
class TeslaMediaMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        // TODO: Send FCM token to POST https://teslamedia.onrender.com/api/me/push-token
        // with Authorization: Bearer <Google access token> once the server endpoint is implemented.
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val title = message.notification?.title ?: message.data["title"] ?: getString(R.string.app_name)
        val body = message.notification?.body ?: message.data["body"] ?: return
        val deepLinkUrl = message.data["url"]
        showNotification(this, title, body, deepLinkUrl)
    }

    companion object {
        private const val CHANNEL_ID = "teslamedia_push"

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(NotificationManager::class.java) ?: return
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.push_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT
                )
                manager.createNotificationChannel(channel)
            }
        }

        fun registerTokenSafely(context: Context) {
            ensureChannel(context)
            runCatching {
                if (FirebaseApp.getApps(context).isNotEmpty()) {
                    FirebaseMessaging.getInstance().token.addOnSuccessListener { _ ->
                        // TODO: Send token to POST https://teslamedia.onrender.com/api/me/push-token once implemented.
                    }
                }
            }
        }

        fun showNotification(
            context: Context,
            title: String,
            body: String,
            deepLinkUrl: String? = null
        ) {
            ensureChannel(context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }

            val tapIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (!deepLinkUrl.isNullOrBlank()) {
                    action = Intent.ACTION_VIEW
                    data = android.net.Uri.parse(deepLinkUrl)
                }
            }

            val pendingIntent = PendingIntent.getActivity(
                context,
                title.hashCode(),
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            runCatching {
                NotificationManagerCompat.from(context)
                    .notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
            }
        }
    }
}
