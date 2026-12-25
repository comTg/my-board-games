package org.boardgames.prototype

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException

/**
 * Finds the update server by asking everyone on the local network. Whoever answers first is only an address to look at:
 * what it serves still has to carry the signature of the release key.
 */
internal object MirrorFinder {
    private const val PORT = 8840
    private val question = "qijian-mirror?".toByteArray()
    private val answer = Regex("qijian-mirror ([1-9][0-9]{0,4})")

    /** Blocking, for about a second if nobody answers. */
    @Suppress("DEPRECATION") // The replacement for allNetworks is a callback, which suits a one-off question badly.
    fun find(context: Context, checkCancelled: () -> Unit): CoreMirror? {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        for (network in manager.allNetworks) {
            val abilities = manager.getNetworkCapabilities(network) ?: continue
            // Ask on the real Wi-Fi: a VPN would swallow the broadcast, and mobile data has nobody to ask.
            if (!abilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) ||
                !(abilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    abilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) continue
            val everyone = manager.getLinkProperties(network)?.linkAddresses.orEmpty()
                .mapNotNull { link -> (link.address as? Inet4Address)?.let { broadcast(it, link.prefixLength) } }
            if (everyone.isEmpty()) continue
            // Some VPNs forbid going around them. The question may still get through on the usual way.
            var direct = false
            val address = ask(everyone, checkCancelled = checkCancelled) { socket ->
                direct = try {
                    network.bindSocket(socket)
                    true
                } catch (_: IOException) {
                    false
                }
            }?.let(CoreMirror::parse) ?: continue
            return if (direct) CoreMirror(address, network::openConnection) else CoreMirror(address)
        }
        return null
    }

    /** Null for networks too small to have anyone else in them. */
    fun broadcast(address: Inet4Address, prefixLength: Int): InetAddress? {
        if (prefixLength !in 1..30) return null
        val bytes = address.address
        for (bit in prefixLength until 32) bytes[bit / 8] = (bytes[bit / 8].toInt() or (0x80 shr bit % 8)).toByte()
        return InetAddress.getByAddress(bytes)
    }

    /** Returns host:port of the first valid answer. The host is where it came from, never what it says. */
    fun ask(targets: List<InetAddress>, port: Int = PORT, checkCancelled: () -> Unit = {}, prepare: (DatagramSocket) -> Unit = {}): String? =
        DatagramSocket().use { socket ->
            prepare(socket)
            socket.broadcast = true
            val packet = DatagramPacket(ByteArray(64), 64)
            // Wi-Fi does not repeat lost broadcasts, so ask a few times.
            repeat(3) {
                for (target in targets) {
                    try {
                        socket.send(DatagramPacket(question, question.size, target, port))
                    } catch (_: IOException) {
                        // This network cannot be asked right now; another one may.
                    }
                }
                val deadline = System.nanoTime() + 400_000_000
                while (true) {
                    checkCancelled()
                    val left = ((deadline - System.nanoTime()) / 1_000_000).toInt()
                    if (left <= 0) break
                    socket.soTimeout = left
                    packet.length = 64
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        break
                    }
                    val reply = answer.matchEntire(String(packet.data, 0, packet.length, Charsets.US_ASCII)) ?: continue
                    return "${packet.address.hostAddress}:${reply.groupValues[1]}"
                }
            }
            null
        }
}
