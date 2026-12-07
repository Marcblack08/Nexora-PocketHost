package com.nexora.pockethost

import java.io.File
import java.util.concurrent.ConcurrentHashMap

object HostingRegistry {
    private val servers = ConcurrentHashMap<String, LocalWebServer>()
    private val sessions = ConcurrentHashMap<String, LanSession>()
    private val errors = ConcurrentHashMap<String, String>()
    @Volatile private var listener: (() -> Unit)? = null

    fun setListener(value: (() -> Unit)?) { listener = value }
    fun isRunning(id: String) = servers[id]?.isRunning() == true
    fun hasServer(id: String) = servers.containsKey(id)
    fun hasServers() = servers.isNotEmpty()
    fun runningCount() = servers.values.count { it.isRunning() }
    fun isLan(id: String) = sessions.containsKey(id)
    fun error(id: String): String? = errors[id]
    fun stats(id: String): StatsSnapshot = HostingStats.snapshot(id)

    fun endpoint(id: String): String? {
        if (!isRunning(id)) return null
        if (sessions[id]?.isValid() == false) return null
        val address = servers[id]?.boundAddress() ?: return null
        return "http://${address.address.hostAddress}:${address.port}"
    }

    @Synchronized
    internal fun start(project: SiteProject, folder: File, maxWorkers: Int = 2,
                       maxRunningSites: Int = 1, session: LanSession? = null, publicData: (() -> String)? = null) {
        if (servers.containsKey(project.id)) return
        if (servers.size >= maxRunningSites.coerceAtLeast(1)) {
            reportError(project.id, "Este teléfono admite hasta $maxRunningSites sitio(s) simultáneo(s).")
            return
        }
        if (session != null && !session.isValid()) {
            reportError(project.id, "La red Wi-Fi cambió. Autoriza una nueva sesión LAN.")
            return
        }
        errors.remove(project.id)
        HostingStats.reset(project.id)
        val server = if (session == null) {
            LocalWebServer(project.id, folder, project.port, maxWorkers, publicData = publicData)
        } else {
            // An ephemeral port avoids deliberately reusing a project's old forwarded port.
            LocalWebServer(project.id, folder, 0, maxWorkers,
                requireNotNull(session.network.local.hostAddress) { "IP local no disponible" }, session::permits, publicData)
        }
        if (session != null) sessions[project.id] = session
        servers[project.id] = server
        server.start(
            onStarted = { listener?.invoke() },
            onError = { message ->
                synchronized(this) {
                    if (servers.remove(project.id, server)) {
                        sessions.remove(project.id)
                        errors[project.id] = message
                        listener?.invoke()
                    }
                }
            }
        )
        listener?.invoke()
    }

    @Synchronized
    fun reportError(id: String, message: String) {
        errors[id] = message
        listener?.invoke()
    }

    @Synchronized
    fun stop(id: String) {
        sessions.remove(id)
        servers.remove(id)?.stop()
        listener?.invoke()
    }

    @Synchronized
    fun stopAll() { servers.keys.toList().forEach(::stop) }

    @Synchronized
    fun stopInvalidLan() {
        sessions.entries.toList().forEach { (id, session) ->
            if (!session.isValid()) {
                stop(id)
                reportError(id, "Sesión LAN cerrada: venció o cambió la red autorizada.")
            }
        }
    }

    @Synchronized
    fun onServerStopped(id: String, server: LocalWebServer) {
        if (servers.remove(id, server)) {
            sessions.remove(id)
            listener?.invoke()
        }
    }
}
