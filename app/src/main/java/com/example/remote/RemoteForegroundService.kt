package com.example.remote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.AAVisualizerApp
import com.example.MainActivity
import com.example.R

/**
 * Keeps the phone-to-TV remote connection alive when the phone screen turns off
 * (especially in Audio Mode A where the TV plays the audio).
 */
class RemoteForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                val app = applicationContext as? AAVisualizerApp
                app?.container?.remoteCoordinator?.disconnectFromTv()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val tvName = intent?.getStringExtra(EXTRA_TV_NAME) ?: "TV"
                startForegroundCompat(tvName)
                return START_STICKY
            }
        }
    }

    private fun startForegroundCompat(tvName: String) {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_REMOTE, true)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val disconnectIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, RemoteForegroundService::class.java).setAction(ACTION_DISCONNECT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.remote_controlling_title, tvName))
            .setContentText(getString(R.string.remote_controlling_subtitle))
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.remote_action_disconnect),
                disconnectIntent
            )
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.remote_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.remote_notification_channel_desc)
            }
            mgr.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "mxm_vis_tv_remote"
        const val NOTIFICATION_ID = 2088
        const val ACTION_START = "com.example.remote.ACTION_START_REMOTE"
        const val ACTION_STOP = "com.example.remote.ACTION_STOP_REMOTE"
        const val ACTION_DISCONNECT = "com.example.remote.ACTION_DISCONNECT_REMOTE"
        const val EXTRA_TV_NAME = "extra_tv_name"
        const val EXTRA_OPEN_REMOTE = "extra_open_remote"

        fun start(context: Context, tvName: String) {
            val intent = Intent(context, RemoteForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TV_NAME, tvName)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, RemoteForegroundService::class.java))
            }
        }
    }
}
