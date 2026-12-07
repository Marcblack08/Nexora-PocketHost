package com.nexora.pockethost

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import java.io.File

class HostingService : Service() {
    private val monitorHandler = Handler(Looper.getMainLooper())
    private val monitor = object : Runnable {
        override fun run() {
            HostingRegistry.stopInvalidLan()
            if (!HostingRegistry.hasServers()) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
            updateNotification()
            monitorHandler.postDelayed(this, 1000L)
        }
    }

    private fun scheduleMonitor() {
        monitorHandler.removeCallbacks(monitor)
        monitorHandler.postDelayed(monitor, 1000L)
    }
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
                if (!ProjectDataPolicy.validProject(id)) return START_NOT_STICKY
                val name = intent.getStringExtra(EXTRA_NAME) ?: "Sitio web"
                val port = intent.getIntExtra(EXTRA_PORT, 8081)
                val lanIdentity = intent.getStringExtra(EXTRA_LAN_IDENTITY)
                val session = if (lanIdentity != null) {
                    val network = LanSession.current(applicationContext)
                    if (network == null || network.identity != lanIdentity) {
                        HostingRegistry.reportError(id, "La Wi-Fi cambió o no cumple la política LAN.")
                        if (!HostingRegistry.hasServers()) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
                        return START_NOT_STICKY
                    }
                    LanSession(applicationContext, network)
                } else null
                val ticket = intent.getStringExtra(EXTRA_TLS_TICKET)
                val tls = if (ticket != null) {
                    val identity = lanIdentity?.let { TlsLaunchTickets.consume(ticket, id, it) }
                    if (identity == null || session == null) {
                        HostingRegistry.reportError(id, "Autorización HTTPS vencida o inválida.")
                        if (!HostingRegistry.hasServers()) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
                        return START_NOT_STICKY
                    }
                    identity
                } else null
                val folder = File(filesDir, "sites/$id")
                if (folder.isDirectory) {
                    val profile = DeviceProfileProvider.read(applicationContext)
                    val maxWorkers = if (profile.lowRamDevice || profile.totalMemoryMb < 2048) 2 else 4
                    HostingRegistry.start(SiteProject(id, name, port, System.currentTimeMillis()), folder, maxWorkers, profile.recommendedSites, session,
                        publicData = { ProjectDatabase.publicJson(applicationContext, id) }, tls = tls)
                }
                updateNotification()
                scheduleMonitor()
            }
            STOP -> {
                intent.getStringExtra(EXTRA_ID)?.let(HostingRegistry::stop)
                updateNotification()
                if (!HostingRegistry.hasServers()) {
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
        monitorHandler.removeCallbacks(monitor)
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
        const val EXTRA_LAN_IDENTITY = "lan_identity"
        const val EXTRA_TLS_TICKET = "tls_ticket"
        private const val CHANNEL = "pockethost_server"
        private const val ID = 4101
    }
}