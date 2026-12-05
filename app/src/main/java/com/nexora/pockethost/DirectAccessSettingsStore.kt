package com.nexora.pockethost

import android.content.Context

object DirectAccessSettingsStore {
    private const val PREFS = "pockethost_direct_access"
    private const val HOST = "external_host"

    fun loadHost(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(HOST, "")
            .orEmpty()

    fun saveHost(context: Context, value: String) {
        val normalized = if (value.isBlank()) "" else normalizeHost(value)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(HOST, normalized).apply()
    }

    fun normalizeHost(value: String): String {
        val trimmed = value.trim()
        require(trimmed.isNotBlank()) { "Introduce una IP pública o deja el campo vacío." }
        require(!trimmed.contains("://") && !trimmed.contains("/") && !trimmed.contains("?")) {
            "Escribe solo la IP o el host, sin protocolo ni rutas."
        }
        val host = trimmed.removePrefix("[").removeSuffix("]").lowercase()
        if (host.contains(":")) {
            require(host.matches(Regex("^[0-9a-f:]+$")) && host.count { it == ':' } >= 2) {
                "IPv6 no válida."
            }
        } else {
            require(host.matches(Regex("^[a-z0-9.-]+$"))) { "Dirección no válida." }
            require(!host.startsWith(".") && !host.endsWith(".") && !host.contains("..")) {
                "Nombre de host no válido."
            }
            val octets = host.split(".")
            if (octets.size == 4 && octets.all { it.all { ch -> ch.isDigit() } }) {
                require(octets.all { (it.toIntOrNull() ?: -1) in 0..255 }) { "IPv4 no válida." }
            }
        }
        return host
    }

    fun directUrl(project: SiteProject, configuredHost: String): String? {
        val host = configuredHost.trim().ifBlank { return null }
        return if (host.contains(":")) "http://[$host]:${project.port}" else "http://$host:${project.port}"
    }
}