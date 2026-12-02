package com.ghostnexora.vpn.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PayloadGeneratorTest {
    @Test
    fun everyCombinationIsAValidPayload() {
        PayloadMethod.entries.forEach { method ->
            PayloadInjection.entries.forEach { injection ->
                listOf("", "bug.example.com").forEach { bug ->
                    val raw = PayloadGenerator.generate(
                        PayloadSpec(method, injection, bug, headers = PayloadHeader.entries.toSet())
                    )
                    val validation = PayloadEngine.validate(raw)
                    assertTrue("$method $injection: ${validation.errors}", validation.isValid)
                    val plan = PayloadEngine.compile(raw, PayloadContext("vpn.example.com", 443), 1L)
                    assertTrue(plan.rendered.contains("\r\n\r\n"))
                }
            }
        }
    }

    @Test
    fun injectionModesPlaceTheBugHostAsExpected() {
        val spec = PayloadSpec(bugHost = "bug.com", headers = setOf(PayloadHeader.HOST))
        assertEquals(
            "CONNECT [host_port] HTTP/1.1[crlf]Host: bug.com[crlf][crlf]",
            PayloadGenerator.generate(spec)
        )
        assertTrue(PayloadGenerator.generate(spec.copy(injection = PayloadInjection.FRONT_QUERY))
            .startsWith("CONNECT bug.com@[host_port] HTTP/1.1"))
        assertTrue(PayloadGenerator.generate(spec.copy(injection = PayloadInjection.BACK_QUERY))
            .startsWith("CONNECT [host_port]@bug.com HTTP/1.1"))
        val front = PayloadGenerator.generate(spec.copy(injection = PayloadInjection.FRONT_INJECT))
        assertTrue(front.startsWith("GET http://bug.com/ HTTP/1.1") && front.endsWith("CONNECT [host_port] HTTP/1.1[crlf][crlf]"))
        val split = PayloadGenerator.generate(spec.copy(injection = PayloadInjection.SPLIT, http11 = false))
        assertTrue(split.contains("[split]CONNECT [host_port] HTTP/1.0"))
        val upgrade = PayloadGenerator.generate(spec.copy(headers = setOf(PayloadHeader.CONNECTION, PayloadHeader.UPGRADE)))
        assertTrue(upgrade.contains("Connection: Upgrade[crlf]Upgrade: websocket"))
    }
}
