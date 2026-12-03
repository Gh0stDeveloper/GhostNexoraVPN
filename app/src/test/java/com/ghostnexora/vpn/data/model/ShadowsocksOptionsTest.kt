package com.ghostnexora.vpn.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShadowsocksOptionsTest {
    @Test
    fun bareCipherPayloadStaysBackwardCompatible() {
        val options = ShadowsocksOptions.parse("aes-256-gcm")
        assertEquals(ShadowsocksCipher.AES_256_GCM, options.cipher)
        assertEquals(ShadowsocksPlugin.NONE, options.plugin)
        // A plugin-less profile is written back as the bare cipher id, never rewritten.
        assertEquals("aes-256-gcm", options.encode())
    }

    @Test
    fun blankPayloadFallsBackToDefaultCipher() {
        val options = ShadowsocksOptions.parse("")
        assertEquals(ShadowsocksCipher.AES_256_GCM, options.cipher)
        assertEquals(ShadowsocksPlugin.NONE, options.plugin)
    }

    @Test
    fun v2rayPluginRoundTripsWithTls() {
        val original = ShadowsocksOptions(
            cipher = ShadowsocksCipher.CHACHA20,
            plugin = ShadowsocksPlugin.V2RAY,
            tls = true,
            host = "cdn.example.com",
            path = "/ss"
        )
        val restored = ShadowsocksOptions.parse(original.encode())
        assertEquals(ShadowsocksCipher.CHACHA20, restored.cipher)
        assertEquals(ShadowsocksPlugin.V2RAY, restored.plugin)
        assertTrue(restored.tlsActive)
        assertEquals("cdn.example.com", restored.host)
        assertEquals("/ss", restored.path)
    }

    @Test
    fun obfsHttpPluginIgnoresTls() {
        val options = ShadowsocksOptions(
            cipher = ShadowsocksCipher.AES_128_GCM,
            plugin = ShadowsocksPlugin.OBFS_HTTP,
            tls = true,
            host = "a.example.com",
            path = "/"
        )
        // TLS only applies to the WebSocket plugin.
        assertFalse(options.tlsActive)
        val restored = ShadowsocksOptions.parse(options.encode())
        assertEquals(ShadowsocksPlugin.OBFS_HTTP, restored.plugin)
        assertFalse(restored.tlsActive)
    }

    @Test
    fun pathIsNormalizedWithLeadingSlash() {
        val options = ShadowsocksOptions(plugin = ShadowsocksPlugin.V2RAY, path = "tunnel")
        assertTrue(options.encode().contains("path=/tunnel"))
    }
}
