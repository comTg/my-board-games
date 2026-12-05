package org.boardgames.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RelayAddressTest {
    @Test fun acceptsAndNormalizesHttpsRelayRoots() {
        assertEquals("https://relay.example.org", parseRelayAddress(" HTTPS://Relay.Example.Org:443/ "))
        assertEquals("https://192.0.2.1:8443", parseRelayAddress("https://192.0.2.1:8443"))
        assertEquals("https://[2001:db8::1]:8443", parseRelayAddress("https://[2001:db8::1]:8443/"))
    }

    @Test fun rejectsOtherUrlsAndCredentials() {
        for (address in listOf("", "http://relay.example.org", "relay.example.org", "https://relay.example.org/a",
            "https://user@relay.example.org", "https://relay.example.org/?key=secret", "https://relay.example.org/#",
            "https://relay.example.org:", "https://relay.example.org:99999", "https://relay.example.org:0", "https:///")) {
            assertNull(address, parseRelayAddress(address))
        }
    }
}
