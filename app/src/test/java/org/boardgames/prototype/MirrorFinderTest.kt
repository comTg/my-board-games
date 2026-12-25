package org.boardgames.prototype

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MirrorFinderTest {
    private val here = InetAddress.getByName("127.0.0.1")

    /** Answers every question with these texts in turn, and counts the questions. */
    private fun <T> withServer(vararg replies: String, ask: (Int) -> T): Pair<T, List<String>> = DatagramSocket(0, here).use { server ->
        val heard = mutableListOf<String>()
        val worker = thread {
            try {
                while (true) {
                    val packet = DatagramPacket(ByteArray(64), 64)
                    server.receive(packet)
                    heard += String(packet.data, 0, packet.length)
                    for (reply in replies) server.send(DatagramPacket(reply.toByteArray(), reply.length, packet.socketAddress))
                }
            } catch (_: java.io.IOException) {
                // Closed at the end of the test.
            }
        }
        val result = ask(server.localPort)
        server.close()
        worker.join()
        result to heard
    }

    @Test fun takesTheAddressFromTheSenderAndThePortFromTheAnswer() {
        val (found, heard) = withServer("qijian-mirror 8840") { MirrorFinder.ask(listOf(here), it) }
        assertEquals("127.0.0.1:8840", found)
        assertEquals(listOf("qijian-mirror?"), heard)
    }

    @Test fun ignoresEverythingThatIsNotAnAnswer() {
        val (found, _) = withServer("hello", "qijian-mirror 10.0.0.1:80", "qijian-mirror 0", "qijian-mirror 8841") {
            MirrorFinder.ask(listOf(here), it)
        }
        assertEquals("127.0.0.1:8841", found)
    }

    @Test fun asksAFewTimesAndThenGivesUp() {
        val (found, heard) = withServer { MirrorFinder.ask(listOf(here), it) }
        assertNull(found)
        assertEquals(3, heard.size)
    }

    @Test fun asksEveryoneInTheSameNetwork() {
        fun of(address: String, prefix: Int) =
            MirrorFinder.broadcast(InetAddress.getByName(address) as Inet4Address, prefix)?.hostAddress
        assertEquals("192.168.1.255", of("192.168.1.10", 24))
        assertEquals("10.0.15.255", of("10.0.3.7", 20))
        assertEquals("172.31.255.255", of("172.16.5.4", 12))
        assertEquals("192.168.1.11", of("192.168.1.9", 30))
        assertNull(of("100.64.0.1", 32))
    }
}
