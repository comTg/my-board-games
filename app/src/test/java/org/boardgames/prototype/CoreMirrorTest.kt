package org.boardgames.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoreMirrorTest {
    @Test fun completesAndNormalizesPrivateAddresses() {
        assertEquals("http://192.168.1.10:8840", CoreMirror.parse(" 192.168.1.10:8840 "))
        assertEquals("http://10.0.0.2", CoreMirror.parse("http://10.0.0.2/"))
        assertEquals("http://172.16.0.1:80", CoreMirror.parse("HTTP://172.16.0.1:80"))
        assertEquals("http://100.64.0.1:8840", CoreMirror.parse("100.64.0.1:8840"))
        assertEquals("https://updates.example.org", CoreMirror.parse("https://Updates.example.org/"))
    }

    @Test fun keepsPlainHttpInsidePrivateNetworks() {
        for (address in listOf("http://8.8.8.8", "http://172.32.0.1", "http://100.128.0.1", "http://192.168.1",
            "http://192.168.1.256", "http://192.168.01.1", "http://updates.example.org", "updates.example.org")) {
            assertNull(address, CoreMirror.parse(address))
        }
    }

    @Test fun rejectsAnythingButAnOrigin() {
        for (address in listOf("", "ftp://192.168.1.10", "http://user@192.168.1.10", "http://192.168.1.10/path",
            "http://192.168.1.10?x=1", "http://192.168.1.10#x", "http://192.168.1.10:0", "http://192.168.1.10:70000", "http://")) {
            assertNull(address, CoreMirror.parse(address))
        }
    }
}
