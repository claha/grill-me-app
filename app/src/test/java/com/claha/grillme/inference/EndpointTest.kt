package com.claha.grillme.inference

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EndpointTest {
    @Test
    fun normalizesPastedAddresses() {
        val base = "https://example.com/v1"
        for (raw in listOf(
            base, " $base/ ", "$base///", "$base/chat/completions", "$base/chat/completions/", "$base/models",
            "$base#top", "example.com/v1", "https://EXAMPLE.com:443/v1",
        )) {
            assertEquals(raw, base, parseEndpoint(raw).toString())
        }
        assertEquals("https://example.com/v1/models", parseEndpoint(base)!!.resource("models").toString())
        assertEquals("https://example.com/models", parseEndpoint("https://example.com")!!.resource("models").toString())
        assertEquals("https://example.com/v1/models?v=2", parseEndpoint("$base?v=2")!!.resource("models").toString())
        assertEquals("http://192.168.1.5:11434/v1", parseEndpoint("192.168.1.5:11434/v1").toString())
        assertEquals("http://localhost:8080/", parseEndpoint("localhost:8080").toString())
    }

    @Test
    fun rejectsWhatIsNotAWebAddress() {
        for (raw in listOf("", "  ", "ftp://example.com", "https://", "not a url", "https://exa mple.com")) {
            assertNull(raw, parseEndpoint(raw))
        }
    }

    @Test
    fun knowsLocalHosts() {
        for (host in listOf(
            "localhost", "127.0.0.1", "127.8.8.8", "10.0.0.1", "172.16.0.1", "172.31.255.255", "192.168.0.10",
            "169.254.1.1", "100.64.0.1", "100.127.0.1", "[::1]", "[fd12::1]", "[fc00::1]", "[fe80::1]", "[::ffff:10.0.0.1]",
            "nas", "nas.local", "nas.lan", "nas.home.arpa", "nas.internal", "my-server",
        )) {
            assertTrue(host, isLocalHost("http://$host/".toHttpUrl().host))
        }
    }

    @Test
    fun knowsPublicHosts() {
        for (host in listOf(
            "example.com", "8.8.8.8", "172.15.0.1", "172.32.0.1", "192.169.0.1", "100.63.0.1", "100.128.0.1", "11.0.0.1",
            "[2001:db8::1]", "[::ffff:8.8.8.8]", "[::2]", "local.example.com", "nas.local.example.com",
            "134744072", "0x8080808", "10.1", "010.0.0.1", "10.0.0.1.example.com", "10.example.com",
        )) {
            assertFalse(host, isLocalHost("http://$host/".toHttpUrl().host))
        }
    }

    @Test
    fun knowsOpenCode() {
        assertTrue(isOpenCode("opencode.ai"))
        assertTrue(isOpenCode("api.opencode.ai"))
        assertFalse(isOpenCode("notopencode.ai"))
        assertFalse(isOpenCode("opencode.ai.example.com"))
    }

    @Test
    fun followsOnlyRedirectsThatKeepTheKeySafe() {
        val from = "https://example.com/v1/models".toHttpUrl()
        assertEquals("https://example.com/v2/models", safeRedirect(from, "/v2/models").toString())
        assertNull(safeRedirect(from, "https://other.com/v1/models"))
        assertNull(safeRedirect(from, "https://api.example.com/v1/models"))
        assertNull(safeRedirect(from, "https://example.com:8443/v1/models"))
        assertNull(safeRedirect(from, "http://example.com/v1/models"))
        assertNull(safeRedirect(from, "ftp://example.com/"))
        assertNull(safeRedirect(from, null))
        val local = "http://nas.local/v1/models".toHttpUrl()
        assertEquals("https://nas.local/v1/models", safeRedirect(local, "https://nas.local/v1/models").toString())
    }
}
