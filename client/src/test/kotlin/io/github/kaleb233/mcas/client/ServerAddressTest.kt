package io.github.kaleb233.mcas.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ServerAddressTest {
    @Test
    fun `typed addresses are normalised`() {
        assertEquals("https://mcas.example.org", ServerAddress.parse("mcas.example.org")!!.baseUrl)
        assertEquals("http://192.168.1.20:8420", ServerAddress.parse("192.168.1.20:8420", https = false)!!.baseUrl)
        assertEquals("https://mcas.example.org", ServerAddress.parse("HTTPS://Mcas.Example.org:443/")!!.baseUrl)
        assertEquals("http://nas.local:8080/mcas", ServerAddress.parse(" http://nas.local:8080/mcas/ ")!!.baseUrl)
        assertEquals("/mcas", ServerAddress.parse("nas.local/mcas")!!.basePath)
    }

    @Test
    fun `a scheme in the text wins over the switch`() {
        val address = ServerAddress.parse("http://nas.local:8420", https = true)!!
        assertEquals(false, address.https)
        assertEquals("nas.local:8420", address.withoutScheme)
    }

    @Test
    fun `homelab names and IPv6 work`() {
        val underscore = ServerAddress.parse("my_server:8420", https = false)!!
        assertEquals("my_server", underscore.host)
        assertEquals(8420, underscore.port)
        val v6 = ServerAddress.parse("[fd00::1]:8443")!!
        assertEquals("fd00::1", v6.host)
        assertEquals("https://[fd00::1]:8443", v6.baseUrl)
    }

    @Test
    fun `anything else is no address`() {
        for (text in listOf("", "   ", "ftp://nas.local", "https:", "http:///api", "nas.local:", "user@nas.local", "nas.local?x=1", "nas.local#top", "nas.local:99999", "nas local", "https://")) {
            assertNull(ServerAddress.parse(text), text)
        }
    }
}
