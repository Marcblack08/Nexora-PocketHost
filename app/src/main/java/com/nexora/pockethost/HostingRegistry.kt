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

    @Synchronized
    fun start(project: SiteProject, folder: File) {
        if (servers[project.id]?.isRunning() == true) return
        errors.remove(project.id)
        val server = LocalWebServer(project.id, folder, project.port)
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
        errors.remove(id)
        listener?.invoke()
    }

    fun stopAll() { servers.keys.toList().forEach(::stop) }

    fun onServerStopped(id: String) {
        servers.remove(id)
        listener?.invoke()
    }
}