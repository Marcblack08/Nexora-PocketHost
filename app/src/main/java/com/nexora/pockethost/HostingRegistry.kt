package com.nexora.pockethost

import java.io.File
import java.util.concurrent.ConcurrentHashMap

object HostingRegistry {
    private val servers = ConcurrentHashMap<String, LocalWebServer>()
    @Volatile private var listener: (() -> Unit)? = null
    fun setListener(value: (() -> Unit)?) { listener = value }
    fun isRunning(id: String) = servers.containsKey(id)
    fun runningCount() = servers.size
    fun start(project: SiteProject, folder: File) {
        if (servers.containsKey(project.id)) return
        val server = LocalWebServer(project.id, folder, project.port)
        servers[project.id] = server
        server.start()
        listener?.invoke()
    }
    fun stop(id: String) { servers.remove(id)?.stop(); listener?.invoke() }
    fun stopAll() { servers.keys.toList().forEach(::stop) }
    fun onServerStopped(id: String) { servers.remove(id); listener?.invoke() }
}
