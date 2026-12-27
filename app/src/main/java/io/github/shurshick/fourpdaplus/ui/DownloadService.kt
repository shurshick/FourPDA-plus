package io.github.shurshick.fourpdaplus.ui

import android.Manifest
import android.content.pm.PackageManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import io.github.shurshick.fourpdaplus.FourPdaApp
import io.github.shurshick.fourpdaplus.R
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

// Only an explicit user action hands an in-flight download to this service.
// Credentials, file links and SAF grants never leave the process.
class DownloadService : Service() {
    private val scope = MainScope()
    private val app get() = application as FourPdaApp
    private var active: AttachmentSession? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "cancel") {
            if (active == null) stopSelf() else active?.cancel()
            return START_NOT_STICKY
        }
        val session = app.backgroundDownload
        if (session == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        active = session
        val manager = getSystemService(NotificationManager::class.java)
        val channel = "attachment-transfer"
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(channel, "Скачивание", NotificationManager.IMPORTANCE_LOW))
        }
        val cancel = PendingIntent.getService(this, startId, Intent(this, DownloadService::class.java).setAction("cancel"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
        val notice = NotificationCompat.Builder(this, channel).setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Скачивание вложения").setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
        val ongoing = NotificationCompat.Builder(this, channel).setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Скачивание вложения").setOnlyAlertOnce(true).setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .addAction(0, "Отменить", cancel).setProgress(100, 0, true)
        startForeground(6201, ongoing.build())
        fun canNotify() = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        scope.launch {
            val end = session.state.map { it.transfer }.distinctUntilChanged().first { transfer ->
                if (transfer is Transfer.Running && canNotify()) {
                    val p = transfer.progress
                    val percent = p?.total?.takeIf { it > 0 }?.let { (p.bytes * 100.0 / it).toInt().coerceIn(0, 100) }
                    manager.notify(6201, ongoing.setProgress(100, percent ?: 0, percent == null)
                        .setContentText(percent?.let { "$it%" } ?: "Загрузка…").build())
                }
                transfer !is Transfer.Running && transfer !is Transfer.Cancelling && transfer !is Transfer.Saving
            }
            cancel.cancel()
            stopForeground(STOP_FOREGROUND_REMOVE)
            if ((end is Transfer.Done || end is Transfer.Failed) && canNotify()) {
                val text = if (end is Transfer.Done) "Файл сохранён" else "Ошибка скачивания"
                manager.notify(6202, notice.setContentTitle(text).setAutoCancel(true).build())
            }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        active?.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        val session = active
        if (session != null) {
            if (app.backgroundDownload === session) app.backgroundDownload = null
            session.closeIfUnused()
        }
        super.onDestroy()
    }
}
