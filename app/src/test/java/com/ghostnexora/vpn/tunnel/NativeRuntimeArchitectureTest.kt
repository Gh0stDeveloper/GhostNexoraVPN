package com.ghostnexora.vpn.tunnel

import com.ghostnexora.vpn.data.model.ConnectionMode
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.util.AppText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeRuntimeArchitectureTest {
    @Test
    fun everyEnabledModeHasAnExplicitRuntimePlan() {
        ConnectionMode.entries
            .filter { it.supported }
            .forEach { mode ->
                val plan = NativeRuntimeArchitecture.plan(mode)
                assertTrue(plan.tunAdapter.contains("TUN", ignoreCase = true))
                assertTrue(plan.protocolCore.isNotBlank())
                assertTrue(NativeRuntimeArchitecture.statusLine(mode).isNotBlank())
            }
    }

    @Test
    fun sshUsesLocalSocksAndCarriesUdpOnlyThroughUdpgw() {
        val plan = NativeRuntimeArchitecture.plan(ConnectionMode.SSH_DIRECT)

        assertTrue(plan.protocolCore.contains("JSch"))
        assertTrue(plan.localHop?.contains("SOCKS5") == true)
        assertTrue(plan.isCarriesTcp())
        assertTrue(plan.isCarriesUdp())
        assertEquals(AppText.get(R.string.rt_11), plan.limitations)
    }

    @Test
    fun udpModeIsHysteria2InsideXray() {
        val plan = NativeRuntimeArchitecture.plan(ConnectionMode.UDP)

        assertTrue(plan.protocolCore.contains("Hysteria2", ignoreCase = true))
        assertTrue(plan.protocolCore.contains("Xray", ignoreCase = true))
        assertTrue(plan.isCarriesUdp())
        assertEquals(AppText.get(R.string.rt_22), plan.limitations)
    }

    @Test
    fun naiveModeBridgesThroughLocalSocks() {
        val plan = NativeRuntimeArchitecture.plan(ConnectionMode.NAIVE)

        assertTrue(plan.protocolCore.contains("naive", ignoreCase = true))
        assertTrue(plan.localHop?.contains("SOCKS5") == true)
        assertTrue(plan.localHop?.contains("naive") == true)
        assertTrue(plan.isCarriesTcp())
        assertTrue(plan.isCarriesUdp())
        assertEquals(AppText.get(R.string.rt_naive), plan.limitations)
    }
}
