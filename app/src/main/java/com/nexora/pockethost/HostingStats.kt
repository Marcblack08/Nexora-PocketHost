package com.nexora.pockethost

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class StatsSnapshot(
    val totalRequests: Long,
    val activeConnections: Int,
    val uniqueClients: Int,
    val bytesServed: Long,
    val notFoundResponses: Long,
    val forbiddenResponses: Long,
    val overloadResponses: Long,
    val startedAt: Long,
    val lastRequestAt: Long,
    val topPaths: List<Pair<String, Long>>
) {
    val uptimeSeconds: Long
        get() = if (startedAt == 0L) 0 else ((System.currentTimeMillis() - startedAt) / 1000).coerceAtLeast(0)
    val requestsPerSecond: Double
        get() = if (uptimeSeconds == 0L) 0.0 else totalRequests.toDouble() / uptimeSeconds
}

object HostingStats {
    private class MutableStats {
        val requests = AtomicLong()
        val active = AtomicInteger()
        val bytes = AtomicLong()
        val notFound = AtomicLong()
        val forbidden = AtomicLong()
        val overload = AtomicLong()
        val startedAt = AtomicLong()
        val lastRequestAt = AtomicLong()
        val clients = ConcurrentHashMap.newKeySet<String>()
        val paths = ConcurrentHashMap<String, AtomicLong>()
    }

    private val all = ConcurrentHashMap<String, MutableStats>()
    private fun bucket(id: String) = all.computeIfAbsent(id) { MutableStats() }

    fun serverStarted(id: String) {
        val s = bucket(id)
        s.startedAt.set(System.currentTimeMillis())
    }

    fun connectionOpened(id: String) { bucket(id).active.incrementAndGet() }
    fun connectionClosed(id: String) { bucket(id).active.updateAndGet { (it - 1).coerceAtLeast(0) } }

    fun response(id: String, clientAddress: String?, path: String, status: Int, bytes: Long) {
        val s = bucket(id)
        s.requests.incrementAndGet()
        s.lastRequestAt.set(System.currentTimeMillis())
        clientAddress?.takeIf { it.isNotBlank() }?.let { s.clients.add(it) }
        s.paths.computeIfAbsent(path.take(160)) { AtomicLong() }.incrementAndGet()
        s.bytes.addAndGet(bytes.coerceAtLeast(0))
        if (status == 404) s.notFound.incrementAndGet()
        if (status == 403) s.forbidden.incrementAndGet()
    }

    fun overloaded(id: String) { bucket(id).overload.incrementAndGet() }

    fun snapshot(id: String): StatsSnapshot {
        val s = bucket(id)
        return StatsSnapshot(
            totalRequests = s.requests.get(),
            activeConnections = s.active.get(),
            uniqueClients = s.clients.size,
            bytesServed = s.bytes.get(),
            notFoundResponses = s.notFound.get(),
            forbiddenResponses = s.forbidden.get(),
            overloadResponses = s.overload.get(),
            startedAt = s.startedAt.get(),
            lastRequestAt = s.lastRequestAt.get(),
            topPaths = s.paths.entries
                .map { it.key to it.value.get() }
                .sortedByDescending { it.second }
                .take(5)
        )
    }

    fun remove(id: String) { all.remove(id) }
    fun reset(id: String) { all.remove(id) }
}

fun formatBytes(value: Long): String {
    if (value < 1024) return "$value B"
    val units = listOf("KB", "MB", "GB", "TB")
    var size = value.toDouble()
    var index = -1
    do { size /= 1024.0; index++ } while (size >= 1024 && index < units.lastIndex)
    return String.format(java.util.Locale.US, "%.1f %s", size, units[index])
}
