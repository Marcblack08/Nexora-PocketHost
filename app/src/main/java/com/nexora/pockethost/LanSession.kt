package com.nexora.pockethost

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import java.net.Inet4Address
import java.net.InetAddress

internal data class LanNetwork(
    val identity: String,
    val local: Inet4Address,
    val prefix: Int,
    val gateway: Inet4Address
)

/** A session authorizes only the currently selected Wi-Fi network, never future networks. */
internal class LanSession(context: Context, val network: LanNetwork) {
    private val app = context.applicationContext
    private val expiry = SystemClock.elapsedRealtime() + 30 * 60 * 1000L

    fun isValid(): Boolean =
        SystemClock.elapsedRealtime() < expiry && current(app)?.identity == network.identity

    fun permits(peer: InetAddress): Boolean =
        isValid() && LanPolicy.permits(network.local, network.prefix, network.gateway, peer)

    companion object {
        fun current(context: Context): LanNetwork? = try {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val active = cm.activeNetwork
            val caps = active?.let { cm.getNetworkCapabilities(it) }
            val lp = active?.let { cm.getLinkProperties(it) }
            if (active == null || caps == null || lp == null ||
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
                null
            } else {
                val candidates = lp.linkAddresses.filter {
                    it.address is Inet4Address && LanPolicy.isPrivate(it.address) && it.prefixLength in 16..30
                }
                val link = candidates.singleOrNull()
                val gateways = lp.routes.filter { it.isDefaultRoute }
                    .mapNotNull { it.gateway as? Inet4Address }.distinct()
                val router = gateways.singleOrNull()
                val local = link?.address as? Inet4Address
                val iface = lp.interfaceName
                if (link == null || router == null || local == null || iface.isNullOrBlank() ||
                    !LanPolicy.permits(local, link.prefixLength, router, local)) {
                    null
                } else {
                    LanNetwork(
                        "${active.networkHandle}|${iface}|${local.hostAddress}/${link.prefixLength}|${router.hostAddress}",
                        local, link.prefixLength, router
                    )
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}
