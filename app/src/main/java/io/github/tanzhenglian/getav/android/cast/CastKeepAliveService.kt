package io.github.tanzhenglian.getav.android.cast

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.tanzhenglian.getav.android.MainActivity
import io.github.tanzhenglian.getav.android.R

/**
 * 投屏保活前台服务：锁屏或切到后台时维持本地局域网 HTTP 媒体中继存活，
 * 避免系统回收进程导致电视端播放中断；通知栏提供一键“停止投屏”按钮。
 */
class CastKeepAliveService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_CAST) {
            TvCastManager.getInstance(applicationContext).stopCasting()
            stopSelf()
            return START_NOT_STICKY
        }

        val deviceName = intent?.getStringExtra(EXTRA_DEVICE_NAME).orEmpty().ifBlank { "智能电视" }
        val filmTitle = intent?.getStringExtra(EXTRA_FILM_TITLE).orEmpty().ifBlank { "正在投屏播放" }
        ensureChannel()
        val notification = buildNotification(deviceName, filmTitle)
        runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        }.onFailure { err ->
            Log.w("GetAV", "CastKeepAliveService startForeground failed: ${err.message}")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }

    private fun ensureChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "电视投屏服务",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "投屏播放期间保持局域网媒体转发连接"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(deviceName: String, filmTitle: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, CastKeepAliveService::class.java).apply {
            action = ACTION_STOP_CAST
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("正在投屏到 $deviceName")
            .setContentText(filmTitle)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openPending)
            .addAction(0, "停止投屏", stopPending)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "getav_tv_cast"
        private const val NOTIFICATION_ID = 4201
        private const val ACTION_STOP_CAST = "io.github.tanzhenglian.getav.android.cast.ACTION_STOP_CAST"
        private const val EXTRA_DEVICE_NAME = "device_name"
        private const val EXTRA_FILM_TITLE = "film_title"

        fun start(context: Context, deviceName: String, filmTitle: String) {
            val intent = Intent(context, CastKeepAliveService::class.java).apply {
                putExtra(EXTRA_DEVICE_NAME, deviceName)
                putExtra(EXTRA_FILM_TITLE, filmTitle)
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.onFailure { err ->
                Log.w("GetAV", "Unable to start CastKeepAliveService: ${err.message}")
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, CastKeepAliveService::class.java))
            }
        }
    }
}
