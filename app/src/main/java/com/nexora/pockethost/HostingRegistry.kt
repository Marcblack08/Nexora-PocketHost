package com.nexora.pockethost

import java.io.File
import java.util.concurrent.ConcurrentHashMap

object HostingRegistry {
    private val servers = ConcurrentHashMap<String, LocalWebServer>()
    private val errors = ConcurrentHashMap<String, String>()
    @Volatile private var listener: (() -> Unit)? = null

    fun setListener(value: (() -> Unit)?) { listener = value }
    fun isRunning(id: String) = servers[id]?.isRunning() == true
    fun runningCount() = servers.values.count { it.isRunning() }
    fun error(id: String): String? = errors[id]
    fun stats(id: String): StatsSnapshot = HostingStats.snapshot(id)

    @Synchronized
    fun start(project: SiteProject, folder: File, maxWorkers: Int = 2, maxRunningSites: Int = 1) {
        if (servers.containsKey(project.id)) return
        if (!servers.containsKey(project.id) && servers.size >= maxRunningSites.coerceAtLeast(1)) {
            errors[project.id] = "Este teléfono admite hasta $maxRunningSites sitio(s) simultáneo(s) en el perfil actual. Detén otro sitio para liberar memoria."
            listener?.invoke()
            return
        }
        errors.remove(project.id)
        HostingStats.reset(project.id)
        val server = LocalWebServer(project.id, folder, project.port, maxWorkers)
        servers[project.id] = server
        server.start(
            onStarted = { listener?.invoke() },
            onError = { message ->
                errors[project.id] = message
                servers.remove(project.id, server)
                listener?.invoke()
            }
        )
        listener?.invoke()
    }

    fun stop(id: String) {
        servers.remove(id)?.stop()
        listener?.invoke()
    }

    fun stopAll() { servers.keys.toList().forEach(::stop) }

    fun onServerStopped(id: String, server: LocalWebServer) {
        servers.remove(id, server)
        listener?.invoke()
    }
}