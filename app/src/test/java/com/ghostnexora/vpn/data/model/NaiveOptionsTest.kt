package com.ghostnexora.vpn.data.model

import com.ghostnexora.vpn.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NaiveOptionsTest {
    private fun naiveProfile(
        host: String = "naive.example.com",
        port: Int = 443,
        username: String = "alice",
        password: String = "secret",
        payload: String = ""
    ) = VpnProfile(
        name = "Naive",
        host = host,
        port = port,
        username = username,
        password = password,
        connectionMode = ConnectionMode.NAIVE.id,
        sslEnabled = true,
        payload = payload
    )

    @Test
    fun defaultsUseHttps() {
        val options = NaiveOptions()
        assertEquals(NaiveProtocol.HTTPS, options.protocol)
        assertEquals("proto=https", options.encode())
    }

    @Test
    fun roundTripsThroughPayload() {
        val original = NaiveOptions(protocol = NaiveProtocol.QUIC)
        assertEquals(NaiveProtocol.QUIC, NaiveOptions.parse(original.encode()).protocol)
        assertEquals(NaiveProtocol.HTTPS, NaiveOptions.parse("").protocol)
        assertEquals(NaiveProtocol.HTTPS, NaiveOptions.parse("proto=bogus").protocol)
    }

    @Test
    fun validationRequiresUsernameAndPassword() {
        val options = NaiveOptions()
        assertEquals(R.string.naive_err_username, options.validationError("", "secret"))
        assertEquals(R.string.naive_err_password, options.validationError("alice", ""))
        assertNull(options.validationError("alice", "secret"))
    }

    @Test
    fun proxyUrlEncodesCredentialsAndKeepsHostPort() {
        val url = NaiveOptions.proxyUrl(
            naiveProfile(username = "al ice", password = "p@ss:word/1")
        )
        assertEquals("https://al%20ice:p%40ss%3Aword%2F1@naive.example.com:443", url)
    }

    @Test
    fun proxyUrlBracketsIpv6Hosts() {
        val url = NaiveOptions.proxyUrl(naiveProfile(host = "2001:db8::1"))
        assertEquals("https://alice:secret@[2001:db8::1]:443", url)
    }

    @Test
    fun argsBuildListenAndProxyFlags() {
        val args = NaiveOptions.args(naiveProfile(payload = "proto=quic"), 10809)
        assertEquals(
            listOf(
                "--listen=socks://127.0.0.1:10809",
                "--proxy=quic://alice:secret@naive.example.com:443"
            ),
            args
        )
        assertTrue(NaiveOptions.args(naiveProfile(), 10809).last().startsWith("--proxy=https://"))
    }

    @Test
    fun argsRejectInvalidProfilesAndPorts() {
        assertThrows(IllegalArgumentException::class.java) {
            NaiveOptions.args(naiveProfile(host = " "), 10809)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NaiveOptions.args(naiveProfile(port = 70000), 10809)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NaiveOptions.args(naiveProfile(username = ""), 10809)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NaiveOptions.args(naiveProfile(password = ""), 10809)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NaiveOptions.args(naiveProfile(), 0)
        }
    }
}
