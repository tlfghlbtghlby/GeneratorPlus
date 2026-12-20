package com.mawlida.plus

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

const val CHANNEL_ID = "general"

fun ensureChannel(ctx: Context) {
    if (Build.VERSION.SDK_INT >= 26) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "الإشعارات", NotificationManager.IMPORTANCE_HIGH)
        )
    }
}

/** This phone's push address, or null when push is not set up in this build or unavailable. */
suspend fun pushTokenOrNull(): String? = suspendCoroutine { c ->
    try {
        FirebaseMessaging.getInstance().token.addOnCompleteListener { t ->
            c.resume(if (t.isSuccessful) t.result else null)
        }
    } catch (e: Exception) { c.resume(null) }
}

class PushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        // Saved locally; sent to the server the next time the app opens signed in.
        getSharedPreferences("push", MODE_PRIVATE).edit().putString("pending", token).apply()
    }
}
