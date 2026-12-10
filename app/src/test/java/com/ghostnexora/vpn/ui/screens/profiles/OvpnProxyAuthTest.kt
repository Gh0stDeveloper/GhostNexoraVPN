package com.ghostnexora.vpn.ui.screens.profiles

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OvpnProxyAuthTest {
    private val base = "client\ndev tun\nproto tcp\nremote vpn.example.com 443\n" +
        "http-proxy 10.0.0.1 8080\n<ca>\nXXXX\n</ca>\n"

    @Test
    fun addsAuthBlockAndCustomHeaders() {
        val out = OvpnProxyAuth.apply(base, "alice", "s3cret", listOf("X-Custom: 1", "User-Agent: Gnx"))
        assertTrue(out.contains("http-proxy-user-pass [inline]\n<http-proxy-user-pass>\nalice\ns3cret\n</http-proxy-user-pass>"))
        assertTrue(out.contains("http-proxy-option CUSTOM-HEADER X-Custom: 1"))
        assertTrue(out.contains("http-proxy-option CUSTOM-HEADER User-Agent: Gnx"))
        assertTrue(out.contains("http-proxy 10.0.0.1 8080"))
    }

    @Test
    fun replacesPreviousAuthAndHeaders() {
        val first = OvpnProxyAuth.apply(base, "alice", "s3cret", listOf("X-Custom: 1"))
        val out = OvpnProxyAuth.apply(first, "bob", "pw2", listOf("X-New: y"))
        assertFalse(out.contains("alice"))
        assertFalse(out.contains("X-Custom"))
        assertTrue(out.contains("bob\npw2"))
        assertTrue(out.contains("http-proxy-option CUSTOM-HEADER X-New: y"))
    }

    @Test
    fun clearingRemovesAuthAndHeadersButKeepsTheRest() {
        val first = OvpnProxyAuth.apply(base, "alice", "s3cret", listOf("X-Custom: 1"))
        val out = OvpnProxyAuth.apply(first, "", "", emptyList())
        assertFalse(out.contains("http-proxy-user-pass"))
        assertFalse(out.contains("CUSTOM-HEADER"))
        assertTrue(out.contains("remote vpn.example.com 443"))
    }

    @Test
    fun keepsOtherProxyOptions() {
        val withAgent = base + "http-proxy-option AGENT Mozilla/5.0\nhttp-proxy-option VERSION 1.1\n"
        val out = OvpnProxyAuth.apply(withAgent, "u", "p", emptyList())
        assertTrue(out.contains("http-proxy-option AGENT Mozilla/5.0"))
        assertTrue(out.contains("http-proxy-option VERSION 1.1"))
    }
}
