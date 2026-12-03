package com.ghostnexora.vpn.data.model

import com.ghostnexora.vpn.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TuicOptionsTest {
    @Test
    fun defaultsMatchTuicV5Recommendations() {
        val options = TuicOptions()
        assertEquals(TuicCongestion.BBR, options.congestion)
        assertEquals(TuicUdpRelay.NATIVE, options.udpRelay)
        assertEquals("h3", options.alpn)
        assertFalse(options.zeroRtt)
        assertFalse(options.allowInsecure)
    }

    @Test
    fun roundTripsThroughPayload() {
        val original = TuicOptions(
            congestion = TuicCongestion.CUBIC,
            udpRelay = TuicUdpRelay.QUIC,
            alpn = "h3,h2",
            zeroRtt = true,
            allowInsecure = true
        )
        val restored = TuicOptions.parse(original.encode())
        assertEquals(TuicCongestion.CUBIC, restored.congestion)
        assertEquals(TuicUdpRelay.QUIC, restored.udpRelay)
        assertEquals("h3,h2", restored.alpn)
        assertTrue(restored.zeroRtt)
        assertTrue(restored.allowInsecure)
    }

    @Test
    fun validationRequiresUuidAndPassword() {
        val options = TuicOptions()
        assertEquals(R.string.tuic_err_uuid, options.validationError("", "secret"))
        assertEquals(R.string.tuic_err_password, options.validationError("id", ""))
        assertNull(options.validationError("id", "secret"))
    }
}
