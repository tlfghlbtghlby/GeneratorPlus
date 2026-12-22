package com.mawlida.plus

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Restoring a backup runs here, not inside a screen: leaving the page, switching tabs or leaving the app does not stop it,
 * and opening the page again shows the same running job with its real percentage.
 */
object RestoreJob {
    var running by mutableStateOf(false); private set
    var percent by mutableIntStateOf(0); private set
    var stage by mutableStateOf(""); private set
    var result by mutableStateOf<ImportResult?>(null)
    var error by mutableStateOf("")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var total = 1; private var done = 0; private var base = 0
    private var lastNotified = -1

    fun stage(text: String, pct: Int) { stage = text; percent = pct.coerceIn(0, 99) }
    /** [n] rows will be written; they fill the bar from [from] up to 99. */
    fun begin(n: Int, from: Int) { total = maxOf(n, 1); done = 0; base = from; percent = from; stage = "إضافة البيانات" }
    fun tick() {
        done++
        val p = (base + (99 - base) * done.toDouble() / total).toInt().coerceIn(0, 99)
        if (p != percent) { percent = p; appCtx?.let { notify(it) } }
    }

    private var appCtx: Context? = null

    fun dismiss() { result = null; error = "" }

    fun start(ctx: Context, uri: Uri, dao: AppDao) {
        if (running) return
        val app = ctx.applicationContext; appCtx = app
        running = true; result = null; error = ""; percent = 0; stage = "قراءة الملف"; lastNotified = -1
        try { androidx.core.content.ContextCompat.startForegroundService(app, Intent(app, RestoreService::class.java)) } catch (e: Exception) { }
        scope.launch {
            try {
                val head = withContext(Dispatchers.IO) { app.contentResolver.openInputStream(uri)?.use { it.readNBytes(4) } ?: ByteArray(0) }
                if (String(head, Charsets.ISO_8859_1) == "MOLI") result = MoliImport.import(app, uri, dao)
                else {
                    stage("قراءة الملف", 3)
                    val text = withContext(Dispatchers.IO) { app.contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) } ?: "" }
                    val j = try { JSONObject(text.trim()) } catch (e: Exception) { throw Exception("هذا الملف ليس نسخة احتياطية صالحة") }
                    if (!j.has("subs") && !j.has("types")) throw Exception("هذا الملف ليس نسخة احتياطية صالحة")
                    val c = restoreOwn(dao, j)
                    ActLog.add(app, "استعادة نسخة احتياطية")
                    result = ImportResult("", c.filter { it.second > 0 }, if (c.all { it.second == 0 }) listOf("لا يوجد جديد للاستعادة، كل ما في الملف موجود عندك") else emptyList())
                }
                percent = 100; stage = "اكتملت الاستعادة"
            } catch (e: Exception) { error = e.message ?: "تعذّرت الاستعادة" }
            running = false
            try { app.stopService(Intent(app, RestoreService::class.java)) } catch (e: Exception) { }
            finishNotice(app)
        }
    }

    const val CHANNEL = "restore"
    const val NOTIF_ID = 7101
    fun ensureChannel(c: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = c.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, "استعادة النسخة", NotificationManager.IMPORTANCE_LOW))
        }
    }
    fun notification(c: Context): Notification {
        ensureChannel(c)
        return NotificationCompat.Builder(c, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("جارٍ استعادة النسخة الاحتياطية").setContentText("$stage  $percent%")
            .setProgress(100, percent, false).setOngoing(true).setOnlyAlertOnce(true).build()
    }
    private fun notify(c: Context) {
        if (percent == lastNotified) return; lastNotified = percent
        try { c.getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification(c)) } catch (e: Exception) { }
    }
    private fun finishNotice(c: Context) {
        try {
            ensureChannel(c)
            val n = NotificationCompat.Builder(c, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(if (error.isEmpty()) "اكتملت استعادة النسخة الاحتياطية" else "تعذّرت الاستعادة").setContentText(error).setAutoCancel(true).build()
            c.getSystemService(NotificationManager::class.java).notify(NOTIF_ID + 1, n)
        } catch (e: Exception) { }
    }
}

/** Only keeps the process alive (with a visible progress notification) while a backup is being restored. */
class RestoreService : Service() {
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val n = RestoreJob.notification(this)
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(RestoreJob.NOTIF_ID, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(RestoreJob.NOTIF_ID, n)
        } catch (e: Exception) { }
        return START_NOT_STICKY
    }
}
