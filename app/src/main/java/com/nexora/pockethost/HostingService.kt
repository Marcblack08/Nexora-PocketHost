package com.nexora.pockethost

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import java.io.File

class HostingService : Service() {
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "Alojamiento web", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        startForeground(ID, notification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> {
                val id = intent.getStringExtra(EXTRA_ID) ?: return START_NOT_STICKY
                val name = intent.getStringExtra(EXTRA_NAME) ?: "Sitio web"
                val port = intent.getIntExtra(EXTRA_PORT, 8081)
                val folder = File(filesDir, "sites/$id")
                if (folder.isDirectory) {
                    val profile = DeviceProfileProvider.read(applicationContext)
                    val maxWorkers = if (profile.lowRamDevice || profile.totalMemoryMb < 2048) 2 else 4
                    HostingRegistry.start(SiteProject(id, name, port, System.currentTimeMillis()), folder, maxWorkers, profile.recommendedSites)
                }
                updateNotification()
            }
            STOP -> {
                intent.getStringExtra(EXTRA_ID)?.let(HostingRegistry::stop)
                updateNotification()
                if (HostingRegistry.runningCount() == 0) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
            STOP_ALL -> {
                HostingRegistry.stopAll()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return builder.setContentTitle("Nexora PocketHost")
            .setContentText("${HostingRegistry.runningCount()} sitio(s) alojado(s)")
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java).notify(ID, notification())
    }

    override fun onDestroy() {
        HostingRegistry.stopAll()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val START = "com.nexora.pockethost.START"
        const val STOP = "com.nexora.pockethost.STOP"
        const val STOP_ALL = "com.nexora.pockethost.STOP_ALL"
        const val EXTRA_ID = "project_id"
        const val EXTRA_NAME = "project_name"
        const val EXTRA_PORT = "project_port"
        private const val CHANNEL = "pockethost_server"
        private const val ID = 4101
    }
}