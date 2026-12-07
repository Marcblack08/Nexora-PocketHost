package com.nexora.pockethost

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.wifi.WifiManager
import android.os.SystemClock
import java.io.FilterInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.Socket
import java.net.URI

/** Explicit read-only discovery. No mapping, renewal, deletion, or external connection. */
internal object RouterDiagnostics {
    data class Result(val upnp: String, val natPmp: String, val gateway: String, val local: String, val wan: String?, val diagnosis: String)

    private class Scope(val app: Context, val selected: LanNetwork, val network: Network) {
        fun checkNetwork() {
            val cm = app.getSystemService(ConnectivityManager::class.java)
            check(cm.activeNetwork == network && LanSession.current(app)?.identity == selected.identity) {
                "La red autorizada cambió."
            }
        }
        fun timeout(deadline: Long): Int {
            checkNetwork()
            val remaining = deadline - SystemClock.elapsedRealtime()
            check(remaining > 0) { "Tiempo de diagnóstico agotado." }
            return remaining.coerceAtMost(1500).toInt()
        }
    }

    fun inspect(context: Context, expectedIdentity: String): Result {
        val app = context.applicationContext
        val selected = requireNotNull(LanSession.current(app)) { "Wi-Fi no disponible." }
        require(selected.identity == expectedIdentity) { "La Wi-Fi cambió antes del diagnóstico." }
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val network = requireNotNull(cm.activeNetwork)
        val scope = Scope(app, selected, network)
        scope.checkNetwork()
        val nat = try { natAddress(scope) } catch (_: Exception) { null }
        scope.checkNetwork()
        val igd = try { discover(scope) } catch (_: Exception) { null }
        scope.checkNetwork()
        val upnpWan = try { igd?.let { externalAddress(scope, it) } } catch (_: Exception) { null }
        scope.checkNetwork()
        val mismatch = upnpWan != null && nat != null && upnpWan != nat.address
        val wan = if (mismatch) null else upnpWan ?: nat?.address
        return Result(
            if (igd != null) "IGD detectado: ${igd.type.substringAfterLast(":service:")} · WAN: ${upnpWan ?: "no confirmada"}" else "No confirmado (sin respuesta compatible)",
            if (nat != null) "Respuesta válida; dirección WAN informada: ${nat.address}" else "No confirmado (sin respuesta compatible)",
            requireNotNull(selected.gateway.hostAddress), requireNotNull(selected.local.hostAddress), wan,
            if (mismatch) "UPnP y NAT-PMP informan WAN distintas; revisa el router manualmente." else WanAddressPolicy.advice(wan)
        )
    }

    private fun natAddress(scope: Scope): NatPmpCodec.External? {
        val deadline = SystemClock.elapsedRealtime() + 2000
        DatagramSocket(null).use { socket ->
            scope.network.bindSocket(socket)
            socket.bind(InetSocketAddress(scope.selected.local, 0))
            socket.connect(scope.selected.gateway, 5351)
            scope.checkNetwork()
            val query = byteArrayOf(0, 0) // public address query only
            socket.send(DatagramPacket(query, query.size, scope.selected.gateway, 5351))
            repeat(8) {
                socket.soTimeout = scope.timeout(deadline)
                val packet = DatagramPacket(ByteArray(64), 64)
                socket.receive(packet)
                if (packet.address == scope.selected.gateway && packet.port == 5351) {
                    NatPmpCodec.external(packet.data.copyOfRange(0, packet.length))?.let { return it }
                }
            }
        }
        return null
    }

    private fun discover(scope: Scope): IgdCodec.Service? {
        val wifi = scope.app.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wifi.createMulticastLock("PocketHost-readonly")
        lock.setReferenceCounted(false)
        val deadline = SystemClock.elapsedRealtime() + 2500
        var description: URI? = null
        try {
            lock.acquire()
            MulticastSocket(null).use { socket ->
                scope.network.bindSocket(socket)
                socket.bind(InetSocketAddress(scope.selected.local, 0))
                socket.networkInterface = requireNotNull(NetworkInterface.getByInetAddress(scope.selected.local))
                socket.timeToLive = 1
                scope.checkNetwork()
                val group = InetAddress.getByAddress(byteArrayOf(239.toByte(), 255.toByte(), 255.toByte(), 250.toByte()))
                val request = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n" +
                    "MAN: \"ssdp:discover\"\r\nMX: 1\r\n" +
                    "ST: urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\n\r\n").toByteArray(Charsets.US_ASCII)
                socket.send(DatagramPacket(request, request.size, group, 1900))
                repeat(16) {
                    if (description == null) {
                        socket.soTimeout = scope.timeout(deadline)
                        val packet = DatagramPacket(ByteArray(IgdCodec.MAX_SSDP + 1), IgdCodec.MAX_SSDP + 1)
                        socket.receive(packet)
                        description = IgdCodec.ssdp(packet.data.copyOfRange(0, packet.length),
                            packet.address, scope.selected.gateway)
                    }
                }
            }
        } finally { if (lock.isHeld) lock.release() }
        val uri = description ?: return null
        scope.checkNetwork()
        return IgdCodec.service(readDescription(scope, uri), uri, scope.selected.gateway)
    }

    private fun externalAddress(scope: Scope, service: IgdCodec.Service): String? {
        val body = """<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:GetExternalIPAddress xmlns:u="${service.type}"/></s:Body></s:Envelope>"""
        return IgdCodec.externalAddress(readDescription(scope, service.control, service.type, body), service.type)
    }

    // This deliberately scoped raw local HTTP GET / read-only SOAP is needed for legacy routers.
    // The app-wide cleartext policy remains disabled; no proxy, DNS, redirect, cookies or credentials.
    private fun readDescription(scope: Scope, uri: URI, serviceType: String? = null, body: String? = null): ByteArray {
        require(IgdCodec.gatewayUri(uri.toString(), scope.selected.gateway) == uri)
        val port = if (uri.port == -1) 80 else uri.port
        val target = uri.rawPath.ifEmpty { "/" } + (uri.rawQuery?.let { "?$it" } ?: "")
        require(target.startsWith("/") && target.length <= 2048 && target.all { it.code in 33..126 })
        val deadline = SystemClock.elapsedRealtime() + 3000
        Socket().use { socket ->
            scope.network.bindSocket(socket)
            socket.bind(InetSocketAddress(scope.selected.local, 0))
            socket.connect(InetSocketAddress(scope.selected.gateway, port), scope.timeout(deadline))
            scope.checkNetwork()
            val request = if (body == null) {
                "GET $target HTTP/1.1\r\nHost: ${scope.selected.gateway.hostAddress}:$port\r\n" +
                    "Connection: close\r\nAccept-Encoding: identity\r\n\r\n"
            } else {
                require(serviceType != null && serviceType.matches(Regex("urn:schemas-upnp-org:service:WAN(IP|PPP)Connection:[12]")))
                val length = body.toByteArray(Charsets.US_ASCII).size
                "POST $target HTTP/1.1\r\nHost: ${scope.selected.gateway.hostAddress}:$port\r\n" +
                    "Connection: close\r\nAccept-Encoding: identity\r\nContent-Type: text/xml; charset=utf-8\r\n" +
                    "SOAPAction: \"${serviceType}#GetExternalIPAddress\"\r\nContent-Length: $length\r\n\r\n$body"
            }
            socket.getOutputStream().write(request.toByteArray(Charsets.US_ASCII))
            val input = object : FilterInputStream(socket.getInputStream()) {
                override fun read(): Int {
                    socket.soTimeout = scope.timeout(deadline)
                    return super.read()
                }
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    socket.soTimeout = scope.timeout(deadline)
                    return super.read(b, off, len)
                }
            }
            return RouterHttpCodec.readDescription(input.buffered())
        }
    }
}
