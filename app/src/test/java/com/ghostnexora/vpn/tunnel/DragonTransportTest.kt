package com.ghostnexora.vpn.tunnel

import com.ghostnexora.vpn.data.model.BhttpOptions
import com.ghostnexora.vpn.data.model.ConnectionMode
import com.ghostnexora.vpn.data.model.HcrIpProtocol
import com.ghostnexora.vpn.data.model.HcrOptions
import com.ghostnexora.vpn.data.model.VpnProfile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.TreeMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

/**
 * HCR/BHTTP framing vectors, option round-trips and loopback transport
 * tests against minimal fake DragonCore servers implemented from the same
 * reference sources as the engines (DragonCoreNEWCLI internal/hcr/server.go
 * and internal/bhttp/{protocol,server,session}.go).
 *
 * The cipher vectors are cross-checked against an independent Python
 * implementation of the documented SHA-256 stream ciphers, so a bug shared
 * by the fake servers and the engines cannot hide here.
 */
class DragonTransportTest {
    private val sessionId = ByteArray(16) { it.toByte() }
    private val payload = "hello world, this is a test payload!".toByteArray(Charsets.UTF_8)

    private fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        return out
    }

    // ── HCR framing ──────────────────────────────────────────────────────

    @Test
    fun hcrHeaderRoundTrip() {
        val authKey = ByteArray(32) { (it + 1).toByte() }
        val encoded = HcrFraming.encodeRequestHeader(2, sessionId, authKey, 7L, 123)
        assertEquals(62, encoded.size)
        val header = HcrFraming.decodeRequestHeader(encoded)
        assertEquals(2, header.code)
        assertEquals(1, header.version)
        assertArrayEquals(sessionId, header.sessionId)
        assertArrayEquals(authKey, header.authKey)
        assertEquals(7L, header.sequence)
        assertEquals(123, header.payloadLen)

        val response = HcrFraming.encodeResponseHeader(1, 9L, 55)
        assertEquals(14, response.size)
        val decoded = HcrFraming.decodeResponseHeader(response)
        assertEquals(1, decoded.status)
        assertEquals(1, decoded.version)
        assertEquals(9L, decoded.sequence)
        assertEquals(55, decoded.payloadLen)
    }

    @Test
    fun hcrMaskMatchesReferenceVector() {
        val masked = HcrFraming.mask(payload, sessionId, 2, 0L, HcrFraming.DIR_REQUEST)
        assertArrayEquals(
            hexToBytes("2e156a16cdcaa8c74f32cf81b75b2d0b9e598dec3f5f599cc51c0e5c5c512c5131b46fdd"),
            masked
        )
        val responseMasked = HcrFraming.mask(payload, sessionId, 2, 5L, HcrFraming.DIR_RESPONSE)
        assertArrayEquals(
            hexToBytes("a4b14d07d6089593956e82bc7867fec12fb28cfdbd8b0f35f991879a25cc371d0240c01a"),
            responseMasked
        )
    }

    @Test
    fun hcrMaskIsSymmetric() {
        val masked = HcrFraming.mask(payload, sessionId, 3, 42L, HcrFraming.DIR_REQUEST)
        assertFalse(masked.contentEquals(payload))
        assertArrayEquals(payload, HcrFraming.mask(masked, sessionId, 3, 42L, HcrFraming.DIR_REQUEST))
    }

    @Test
    fun hcrRejectsBadHeaders() {
        val badCode = HcrFraming.encodeRequestHeader(1, sessionId, ByteArray(32), 0L, 0)
        badCode[0] = 0
        assertThrowsIo { HcrFraming.decodeRequestHeader(badCode) }
        val badVersion = HcrFraming.encodeRequestHeader(1, sessionId, ByteArray(32), 0L, 0)
        badVersion[1] = 2
        assertThrowsIo { HcrFraming.decodeRequestHeader(badVersion) }
        val badLength = HcrFraming.encodeResponseHeader(0, 0L, 0)
        badLength[10] = 0x10.toByte()
        assertThrowsIo { HcrFraming.decodeResponseHeader(badLength) }
    }

    @Test
    fun hcrSplitPollData() {
        val framed = ByteArrayOutputStream()
        fun writeFrame(data: ByteArray) {
            framed.write(byteArrayOf(0, 0, 0, data.size.toByte()))
            framed.write(data)
        }
        writeFrame("abc".toByteArray())
        writeFrame("defgh".toByteArray())
        val frames = HcrFraming.splitPollData(framed.toByteArray())
        assertEquals(2, frames.size)
        assertArrayEquals("abc".toByteArray(), frames[0])
        assertArrayEquals("defgh".toByteArray(), frames[1])
        assertThrowsIo { HcrFraming.splitPollData(byteArrayOf(0, 0, 0, 9, 1, 2)) }
    }

    @Test
    fun hcrConnectTokenValidation() {
        val token = ByteArray(32)
        sessionId.copyInto(token)
        assertTrue(HcrFraming.isValidConnectToken(token, sessionId))
        token[15] = (token[15] + 1).toByte()
        assertFalse(HcrFraming.isValidConnectToken(token, sessionId))
        assertFalse(HcrFraming.isValidConnectToken(ByteArray(16), sessionId))
    }

    // ── BHTTP framing ────────────────────────────────────────────────────

    @Test
    fun bhttpCryptMatchesReferenceVector() {
        assertArrayEquals(
            hexToBytes("56a8d6ca61f963e2258eb9ec58d549d77f7038fbca39a7cb37c385510b3352f42c59b6c6"),
            BhttpFraming.crypt(payload, sessionId, 1, 0L, false)
        )
        assertArrayEquals(
            hexToBytes("2d7a9b2e12b906107542b45be8b211d9a6ef291101dfd94eb8877066dcca715c7718b814"),
            BhttpFraming.crypt(payload, sessionId, 2, 3L, true)
        )
        assertArrayEquals(
            hexToBytes("1185931517511a40b881"),
            BhttpFraming.crypt(BhttpFraming.buildBhp2ProbePayload(false), sessionId, 0, 0L, false)
        )
    }

    @Test
    fun bhttpCryptIsSymmetric() {
        val encrypted = BhttpFraming.crypt(payload, sessionId, 3, 11L, false)
        assertFalse(encrypted.contentEquals(payload))
        assertArrayEquals(payload, BhttpFraming.crypt(encrypted, sessionId, 3, 11L, false))
    }

    @Test
    fun bhttpRequestRoundTrip() {
        val data = "frame-bytes".toByteArray()
        val frame = BhttpFraming.encodeRequest(1, sessionId, 9L, data.size, data)
        assertEquals(29 + data.size, frame.size)
        val header = BhttpFraming.decodeRequestHeader(frame.copyOfRange(0, 29))
        assertEquals(1, header.mode)
        assertArrayEquals(sessionId, header.sessionId)
        assertEquals(9L, header.sequence)
        assertEquals(data.size, header.value)
        assertArrayEquals(data, frame.copyOfRange(29, frame.size))
    }

    @Test
    fun bhttpProbeRoundTrip() {
        assertTrue(BhttpFraming.isValidBhp1Response(BhttpFraming.buildBhp1ProbePayload(false), false))
        val capabilityBody = ByteArray(14)
        capabilityBody[0] = 'B'.code.toByte()
        capabilityBody[1] = 'H'.code.toByte()
        capabilityBody[2] = 'P'.code.toByte()
        capabilityBody[3] = '2'.code.toByte()
        capabilityBody[4] = 2
        HcrFraming.putIntBe(capabilityBody, 6, 7)
        HcrFraming.putIntBe(capabilityBody, 10, 128)
        val capability = BhttpFraming.parseBhp2Response(capabilityBody)
        assertEquals(7, capability.features)
        assertEquals(128, capability.maxLanes)
        assertTrue(capability.supportsLanes())
    }

    @Test
    fun bhttpLaneHelloAndBatchRoundTrip() {
        val hello = BhttpFraming.buildLaneHello(1, false, 7, false)
        assertEquals(12, hello.size)
        assertEquals('B'.code.toByte(), hello[0])
        assertEquals('L'.code.toByte(), hello[1])
        assertEquals(1.toByte(), hello[5])
        assertEquals(7, HcrFraming.getIntBe(hello, 8))

        val welcomeBody = ByteArray(18)
        welcomeBody[0] = 'B'.code.toByte()
        welcomeBody[1] = 'O'.code.toByte()
        welcomeBody[2] = 'K'.code.toByte()
        welcomeBody[3] = '2'.code.toByte()
        welcomeBody[4] = 2
        welcomeBody[5] = 0
        HcrFraming.putIntBe(welcomeBody, 6, 7)
        HcrFraming.putLongBe(welcomeBody, 10, 0L)
        val welcome = BhttpFraming.parseLaneWelcome(welcomeBody)
        assertFalse(welcome.resumed)
        assertEquals(7, welcome.features)
        assertEquals(0L, welcome.nextUploadSequence)

        val batch = BhttpFraming.buildBatchPayload(65536, 4)
        assertEquals(65536, HcrFraming.getIntBe(batch, 0))
        assertEquals(4, ((batch[4].toInt() and 0xFF) shl 8) or (batch[5].toInt() and 0xFF))

        val ackBody = ByteArray(9)
        ackBody[0] = 1
        HcrFraming.putLongBe(ackBody, 1, 41L)
        assertEquals(41L, BhttpFraming.parseUploadAck(ackBody))
        ackBody[0] = 0
        assertEquals(-1L, BhttpFraming.parseUploadAck(ackBody))
    }

    // ── Options ──────────────────────────────────────────────────────────

    @Test
    fun hcrOptionsRoundTrip() {
        val options = HcrOptions(
            useTls = true, upload = 8, batch = 16, chunk = 4096,
            adaptiveDownload = false, autoCalibration = false,
            connectTimeoutSec = 20, retries = 5, resolveDns = false,
            ipProtocol = HcrIpProtocol.IPV6
        )
        assertNull(options.validationError())
        assertEquals(options, HcrOptions.parse(options.encode()))
        assertEquals(HcrOptions(), HcrOptions.parse(""))
        assertEquals(16384, HcrOptions(chunk = 0).effectiveChunkSize(50))
        assertEquals(8192, HcrOptions(chunk = 0).effectiveChunkSize(200))
        assertEquals(4096, HcrOptions(chunk = 0).effectiveChunkSize(900))
        assertEquals(1234, HcrOptions(chunk = 1234).effectiveChunkSize(10))
        assertNotNull(HcrOptions(upload = 0).validationError())
        assertNotNull(HcrOptions(batch = 33).validationError())
        assertNotNull(HcrOptions(retries = 11).validationError())
    }

    @Test
    fun bhttpOptionsRoundTrip() {
        val options = BhttpOptions(
            useTls = true, upSlots = 3, downSlots = 2, resolveDns = false,
            jthcp = true, connectTimeoutSec = 15, retries = 0
        )
        assertNull(options.validationError())
        assertEquals(options, BhttpOptions.parse(options.encode()))
        assertEquals(BhttpOptions(), BhttpOptions.parse(""))
        assertTrue(BhttpOptions.parse("jthcp=1").jthcp)
        assertNotNull(BhttpOptions(upSlots = 9).validationError())
        assertNotNull(BhttpOptions(connectTimeoutSec = 0).validationError())
    }

    @Test
    fun dragonModesAreSshFamily() {
        assertTrue(ConnectionMode.HCR.isSsh)
        assertTrue(ConnectionMode.BHTTP.isSsh)
        assertEquals(ConnectionMode.HCR, ConnectionMode.fromId("hcr"))
        assertEquals(ConnectionMode.BHTTP, ConnectionMode.fromId("bhttp"))
        assertEquals(ConnectionMode.HCR, ConnectionMode.fromStored("hcr", "hcr", false))
        assertEquals(ConnectionMode.BHTTP, ConnectionMode.fromStored(null, "bhttp", false))
        val profile = VpnProfile(
            host = "panel.example.com", port = 443, username = "user", password = "pass",
            connectionMode = ConnectionMode.HCR.id,
            payload = HcrOptions(upload = 2).encode()
        )
        assertEquals(ConnectionMode.HCR, profile.selectedMode)
        assertEquals(2, HcrOptions.parse(profile.payload).upload)
    }

    // ── Queued input stream ──────────────────────────────────────────────

    @Test
    fun queuedInputStreamTimeoutAndEof() {
        val stream = QueuedInputStream()
        stream.feed("abc".toByteArray())
        val first = ByteArray(3)
        assertEquals(3, stream.read(first, 0, 3))
        assertArrayEquals("abc".toByteArray(), first)
        stream.setSoTimeout(100)
        try {
            stream.read()
            fail("expected SocketTimeoutException")
        } catch (_: SocketTimeoutException) {
        }
        stream.signalEof()
        assertEquals(-1, stream.read())
    }

    // ── Loopback transports ──────────────────────────────────────────────

    @Test
    fun hcrTransportEchoesOverLoopback() {
        FakeHcrServer().use { server ->
            val options = HcrOptions(
                upload = 2, batch = 4, chunk = 0,
                connectTimeoutSec = 5, retries = 0
            )
            val profile = VpnProfile(
                host = "127.0.0.1", port = server.port, username = "user", password = "pass",
                connectionMode = ConnectionMode.HCR.id, payload = options.encode()
            )
            val transport = HcrTransport.open(loopbackConnector(), profile, options) {}
            transport.use {
                val socket = transport.socket()
                socket.soTimeout = 10_000
                val out = socket.getOutputStream()
                val input = socket.getInputStream()
                assertEcho(input, out, "hello hcr echo".toByteArray(Charsets.UTF_8))
                assertEcho(input, out, ByteArray(100_000) { (it % 251).toByte() })
            }
        }
    }

    @Test
    fun bhttpV1TransportEchoesOverLoopback() {
        FakeBhttpServer(v2 = false).use { server ->
            val options = BhttpOptions(connectTimeoutSec = 5, retries = 0)
            val profile = VpnProfile(
                host = "127.0.0.1", port = server.port, username = "user", password = "pass",
                connectionMode = ConnectionMode.BHTTP.id, payload = options.encode()
            )
            val transport = BhttpTransport.open(loopbackBhttpConnector(), profile, options) {}
            transport.use {
                val socket = transport.socket()
                socket.soTimeout = 10_000
                val out = socket.getOutputStream()
                val input = socket.getInputStream()
                assertEcho(input, out, "hello bhttp v1".toByteArray(Charsets.UTF_8))
                assertEcho(input, out, ByteArray(50_000) { (it % 251).toByte() })
            }
        }
    }

    @Test
    fun bhttpV2TransportEchoesOverLoopback() {
        FakeBhttpServer(v2 = true).use { server ->
            val options = BhttpOptions(upSlots = 2, downSlots = 2, connectTimeoutSec = 5, retries = 0)
            val profile = VpnProfile(
                host = "127.0.0.1", port = server.port, username = "user", password = "pass",
                connectionMode = ConnectionMode.BHTTP.id, payload = options.encode()
            )
            val transport = BhttpTransport.open(loopbackBhttpConnector(), profile, options) {}
            transport.use {
                val socket = transport.socket()
                socket.soTimeout = 10_000
                val out = socket.getOutputStream()
                val input = socket.getInputStream()
                assertEcho(input, out, "hello bhttp v2 lanes".toByteArray(Charsets.UTF_8))
                assertEcho(input, out, ByteArray(50_000) { (it % 251).toByte() })
            }
        }
    }

    // ── Helpers ──────────────────────────────────────────────────────────

    private fun assertThrowsIo(block: () -> Unit) {
        try {
            block()
            fail("expected IOException")
        } catch (_: IOException) {
        }
    }

    private fun loopbackConnector() = HcrTunnelEngine.TransportConnector { host, port, timeoutMs ->
        Socket().apply { connect(InetSocketAddress(host, port), timeoutMs) }
    }

    private fun loopbackBhttpConnector() = BhttpTunnelEngine.TransportConnector { host, port, timeoutMs ->
        Socket().apply { connect(InetSocketAddress(host, port), timeoutMs) }
    }

    private fun assertEcho(input: InputStream, out: OutputStream, message: ByteArray) {
        out.write(message)
        out.flush()
        val received = ByteArray(message.size)
        var read = 0
        val deadline = System.currentTimeMillis() + 15_000
        while (read < message.size && System.currentTimeMillis() < deadline) {
            val count = input.read(received, read, message.size - read)
            if (count < 0) break
            read += count
        }
        assertEquals("echo size mismatch", message.size, read)
        assertArrayEquals(message, received)
    }

    private fun putInt(out: ByteArrayOutputStream, value: Int) {
        out.write(byteArrayOf(
            (value ushr 24).toByte(), (value ushr 16).toByte(),
            (value ushr 8).toByte(), value.toByte()
        ))
    }

    /** Minimal HCR server: echoes upload bytes back as download frames. */
    private inner class FakeHcrServer : Closeable {
        private val serverSocket = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
        private val executor = Executors.newCachedThreadPool { runnable ->
            Thread(runnable).apply { isDaemon = true }
        }
        private val running = AtomicBoolean(true)
        private val lock = Any()
        private val uploadPending = TreeMap<Long, ByteArray>()
        private var writeSeq = 0L
        private val downFrames = ArrayList<ByteArray>()

        val port: Int get() = serverSocket.localPort

        init {
            executor.execute { acceptLoop() }
        }

        private fun acceptLoop() {
            while (running.get()) {
                try {
                    val socket = serverSocket.accept()
                    executor.execute { handle(socket) }
                } catch (_: IOException) {
                    if (!running.get()) return
                }
            }
        }

        private fun handle(socket: Socket) {
            socket.use { current ->
                val input = current.getInputStream()
                val out = current.getOutputStream()
                while (running.get()) {
                    val header = try {
                        HcrFraming.readRequestHeader(input)
                    } catch (_: IOException) {
                        return
                    }
                    val payload = if (header.payloadLen > 0) {
                        HcrFraming.readFully(input, header.payloadLen)
                    } else {
                        ByteArray(0)
                    }
                    val clear = HcrFraming.mask(
                        payload, header.sessionId, header.code, header.sequence,
                        HcrFraming.DIR_REQUEST
                    )
                    when (header.code) {
                        HcrFraming.REQ_CONNECT -> {
                            val token = ByteArray(32)
                            header.sessionId.copyInto(token)
                            val masked = HcrFraming.mask(
                                token, header.sessionId, header.code, 0L, HcrFraming.DIR_RESPONSE
                            )
                            out.write(HcrFraming.encodeResponseHeader(HcrFraming.STATUS_OK, 0L, masked.size))
                            out.write(masked)
                            out.flush()
                        }
                        HcrFraming.REQ_DATA -> {
                            val respSeq: Long
                            synchronized(lock) {
                                uploadPending[header.sequence] = clear
                                while (uploadPending.containsKey(writeSeq)) {
                                    val data = uploadPending.remove(writeSeq)!!
                                    var offset = 0
                                    while (offset < data.size) {
                                        val take = min(16384, data.size - offset)
                                        downFrames.add(data.copyOfRange(offset, offset + take))
                                        offset += take
                                    }
                                    writeSeq++
                                }
                                respSeq = writeSeq
                            }
                            out.write(HcrFraming.encodeResponseHeader(HcrFraming.STATUS_OK, respSeq, 0))
                            out.flush()
                        }
                        HcrFraming.REQ_POLL -> {
                            val maxChunks = if (clear.size == 2) {
                                ((clear[0].toInt() and 0xFF) shl 8) or (clear[1].toInt() and 0xFF)
                            } else {
                                1
                            }
                            val frames: List<ByteArray>
                            synchronized(lock) {
                                frames = if (header.sequence < downFrames.size) {
                                    downFrames.subList(
                                        header.sequence.toInt(),
                                        min(downFrames.size, (header.sequence + maxChunks).toInt())
                                    ).toList()
                                } else {
                                    emptyList()
                                }
                            }
                            if (frames.isEmpty()) {
                                out.write(HcrFraming.encodeResponseHeader(
                                    HcrFraming.STATUS_POLL_TIMEOUT, header.sequence, 0))
                                out.flush()
                            } else {
                                val framed = ByteArrayOutputStream()
                                for (frame in frames) {
                                    putInt(framed, frame.size)
                                    framed.write(frame)
                                }
                                val bytes = framed.toByteArray()
                                val masked = HcrFraming.mask(
                                    bytes, header.sessionId, header.code, header.sequence,
                                    HcrFraming.DIR_RESPONSE
                                )
                                out.write(HcrFraming.encodeResponseHeader(
                                    HcrFraming.STATUS_POLL_DATA, header.sequence, masked.size))
                                out.write(masked)
                                out.flush()
                            }
                        }
                        HcrFraming.REQ_ACK, HcrFraming.REQ_PING -> {
                            out.write(HcrFraming.encodeResponseHeader(
                                HcrFraming.STATUS_OK, header.sequence, 0))
                            out.flush()
                        }
                        HcrFraming.REQ_CLOSE -> {
                            out.write(HcrFraming.encodeResponseHeader(
                                HcrFraming.STATUS_CLOSED, header.sequence, 0))
                            out.flush()
                            return
                        }
                    }
                }
            }
        }

        override fun close() {
            running.set(false)
            try {
                serverSocket.close()
            } catch (_: IOException) {
            }
            executor.shutdownNow()
        }
    }

    /** Minimal BHTTP server (v1 or v2): echoes upload bytes back as download chunks. */
    private inner class FakeBhttpServer(private val v2: Boolean) : Closeable {
        private val serverSocket = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
        private val executor = Executors.newCachedThreadPool { runnable ->
            Thread(runnable).apply { isDaemon = true }
        }
        private val running = AtomicBoolean(true)
        private val lock = Any()
        private val uploadPending = TreeMap<Long, ByteArray>()
        private var uploadNext = 0L
        // Download side, modelled on the real server (internal/bhttp/session.go):
        // uploads feed one FIFO buffer; AssignDownload takes the next
        // chunk(s) for the requested sequence, caches them by sequence
        // (replays serve from the cache) and advances downloadNext for the
        // sequences it served. Indexing download data by upload sequence
        // is wrong: the client polls ahead while the upload is still in
        // flight, so data pinned to an old index would never be served.
        private val downloadBuffer = ArrayDeque<ByteArray>()
        private val downloadFrames = HashMap<Long, ByteArray>()
        private var downloadNext = 0L
        private var targetOpen = false

        val port: Int get() = serverSocket.localPort

        init {
            executor.execute { acceptLoop() }
        }

        private fun acceptLoop() {
            while (running.get()) {
                try {
                    val socket = serverSocket.accept()
                    executor.execute { handle(socket) }
                } catch (_: IOException) {
                    if (!running.get()) return
                }
            }
        }

        private fun readRequest(input: InputStream): Triple<BhttpFraming.RequestHeader, ByteArray, ByteArray> {
            val headerBytes = HcrFraming.readFully(input, BhttpFraming.HEADER_SIZE)
            val header = BhttpFraming.decodeRequestHeader(headerBytes)
            val payload = if (header.mode == BhttpFraming.MODE_DOWNLOAD
                || header.mode == BhttpFraming.MODE_ACK
            ) {
                ByteArray(0)
            } else {
                HcrFraming.readFully(input, header.value)
            }
            val clear = BhttpFraming.crypt(payload, header.sessionId, header.mode, header.sequence, false)
            return Triple(header, payload, clear)
        }

        private fun writeStatus(out: OutputStream, status: Int, body: ByteArray) {
            val packet = ByteArrayOutputStream()
            packet.write(status)
            putInt(packet, body.size)
            packet.write(body)
            out.write(packet.toByteArray())
            out.flush()
        }

        private fun writeDownload(out: OutputStream, sid: ByteArray, mode: Int, seq: Long, data: ByteArray) {
            val encrypted = BhttpFraming.crypt(data, sid, mode, seq, true)
            val packet = ByteArrayOutputStream()
            packet.write(BhttpFraming.STATUS_DATA)
            putInt(packet, 4 + encrypted.size)
            putInt(packet, data.size)
            packet.write(encrypted)
            out.write(packet.toByteArray())
            out.flush()
        }

        /**
         * Mirrors the real server's Session.AssignDownload
         * (internal/bhttp/session.go): a request ahead of downloadNext waits
         * its turn; a request for the current sequence takes the next FIFO
         * chunk(s), waiting up to 5 s for data to arrive (TakeDownload); a
         * replay of an already-served sequence comes from the cache. Empty
         * chunks are never cached, and data arriving later is picked up by
         * the next poll instead of being pinned to a skipped index.
         */
        private fun assignDownload(sequence: Long, count: Int): List<ByteArray> {
            synchronized(lock) {
                val deadline = System.currentTimeMillis() + 10_000L
                while (sequence > downloadNext) {
                    val remaining = deadline - System.currentTimeMillis()
                    if (remaining <= 0) return List(count) { ByteArray(0) }
                    (lock as Object).wait(min(100L, remaining))
                }
                if (sequence < downloadNext) {
                    return List(count) { offset ->
                        downloadFrames[sequence + offset]?.copyOf() ?: ByteArray(0)
                    }
                }
                val chunks = ArrayList<ByteArray>(count)
                val takeDeadline = System.currentTimeMillis() + 5_000L
                for (offset in 0 until count) {
                    var chunk = downloadBuffer.removeFirstOrNull() ?: ByteArray(0)
                    while (chunk.isEmpty()) {
                        val remaining = takeDeadline - System.currentTimeMillis()
                        if (remaining <= 0) break
                        (lock as Object).wait(min(50L, remaining))
                        chunk = downloadBuffer.removeFirstOrNull() ?: ByteArray(0)
                    }
                    if (chunk.isNotEmpty()) downloadFrames[sequence + offset] = chunk
                    chunks += chunk
                }
                downloadNext += count
                return chunks
            }
        }

        private fun handle(socket: Socket) {
            socket.use { current ->
                val input = current.getInputStream()
                val out = current.getOutputStream()
                var laneRole = 0
                var first = true
                while (running.get()) {
                    val (header, _, clear) = try {
                        readRequest(input)
                    } catch (_: IOException) {
                        return
                    }
                    when {
                        first && header.mode == BhttpFraming.MODE_PROBE -> {
                            if (v2 && clear.size == 10 && clear[0] == 'B'.code.toByte()
                                && clear[1] == 'H'.code.toByte() && clear[2] == 'P'.code.toByte()
                                && clear[3] == '2'.code.toByte() && clear[4] == 2.toByte()
                            ) {
                                val body = ByteArray(14)
                                body[0] = 'B'.code.toByte()
                                body[1] = 'H'.code.toByte()
                                body[2] = 'P'.code.toByte()
                                body[3] = '2'.code.toByte()
                                body[4] = 2
                                HcrFraming.putIntBe(body, 6, 7)
                                HcrFraming.putIntBe(body, 10, 128)
                                val encrypted = BhttpFraming.crypt(
                                    body, header.sessionId, header.mode, header.sequence, true
                                )
                                writeStatus(out, BhttpFraming.STATUS_OK, encrypted)
                            } else if (clear.size == 10 && clear[0] == 'B'.code.toByte()
                                && clear[1] == 'H'.code.toByte() && clear[2] == 'P'.code.toByte()
                                && clear[3] == '1'.code.toByte() && clear[4] == 1.toByte()
                            ) {
                                val encrypted = BhttpFraming.crypt(
                                    clear, header.sessionId, header.mode, header.sequence, true
                                )
                                writeStatus(out, BhttpFraming.STATUS_OK, encrypted)
                            } else {
                                writeStatus(out, BhttpFraming.STATUS_ERROR,
                                    "invalid BHTTP v1 probe".toByteArray())
                            }
                            return
                        }
                        first && header.mode == BhttpFraming.MODE_LANE -> {
                            if (!v2 || clear.size != 12 || clear[0] != 'B'.code.toByte()
                                || clear[1] != 'L'.code.toByte() || clear[2] != 'N'.code.toByte()
                                || clear[3] != '2'.code.toByte() || clear[4] != 2.toByte()
                            ) {
                                writeStatus(out, BhttpFraming.STATUS_ERROR,
                                    "invalid BHTTP v2 lane hello".toByteArray())
                                return
                            }
                            laneRole = clear[5].toInt()
                            synchronized(lock) { targetOpen = true }
                            val body = ByteArray(18)
                            body[0] = 'B'.code.toByte()
                            body[1] = 'O'.code.toByte()
                            body[2] = 'K'.code.toByte()
                            body[3] = '2'.code.toByte()
                            body[4] = 2
                            HcrFraming.putIntBe(body, 6, 7)
                            HcrFraming.putLongBe(body, 10, 0L)
                            val encrypted = BhttpFraming.crypt(
                                body, header.sessionId, header.mode, header.sequence, true
                            )
                            writeStatus(out, BhttpFraming.STATUS_OK, encrypted)
                        }
                        header.mode == BhttpFraming.MODE_UPLOAD -> {
                            if (laneRole == BhttpFraming.LANE_DOWNLOAD) {
                                writeStatus(out, BhttpFraming.STATUS_ERROR,
                                    "upload on download lane".toByteArray())
                                return
                            }
                            if (header.sequence == 0L && clear.isEmpty()) {
                                synchronized(lock) { targetOpen = true }
                                writeStatus(out, BhttpFraming.STATUS_OK, ByteArray(0))
                            } else {
                                val committed: Long
                                synchronized(lock) {
                                    uploadPending[header.sequence] = clear
                                    while (uploadPending.containsKey(uploadNext)) {
                                        val data = uploadPending.remove(uploadNext)!!
                                        var offset = 0
                                        while (offset < data.size) {
                                            val take = min(65536, data.size - offset)
                                            downloadBuffer.add(data.copyOfRange(offset, offset + take))
                                            offset += take
                                        }
                                        uploadNext++
                                    }
                                    committed = uploadNext - 1
                                    (lock as Object).notifyAll()
                                }
                                if (v2) {
                                    val ack = ByteArray(9)
                                    ack[0] = 1
                                    HcrFraming.putLongBe(ack, 1, committed)
                                    writeStatus(out, BhttpFraming.STATUS_OK, ack)
                                } else {
                                    writeStatus(out, BhttpFraming.STATUS_OK, ByteArray(0))
                                }
                            }
                        }
                        header.mode == BhttpFraming.MODE_DOWNLOAD -> {
                            if (laneRole == BhttpFraming.LANE_UPLOAD) {
                                writeStatus(out, BhttpFraming.STATUS_ERROR,
                                    "download on upload lane".toByteArray())
                                return
                            }
                            val chunk = assignDownload(header.sequence, 1)[0]
                            writeDownload(out, header.sessionId, header.mode, header.sequence, chunk)
                        }
                        header.mode == BhttpFraming.MODE_BATCH -> {
                            if (clear.size != 6) {
                                writeStatus(out, BhttpFraming.STATUS_ERROR,
                                    "invalid BHTTP batch request".toByteArray())
                                return
                            }
                            val count = ((clear[4].toInt() and 0xFF) shl 8) or (clear[5].toInt() and 0xFF)
                            val chunks = assignDownload(header.sequence, count)
                            for (offset in 0 until count) {
                                writeDownload(out, header.sessionId, header.mode,
                                    header.sequence + offset, chunks[offset])
                            }
                        }
                        header.mode == BhttpFraming.MODE_ACK -> {
                            writeStatus(out, BhttpFraming.STATUS_OK, ByteArray(0))
                        }
                        else -> {
                            writeStatus(out, BhttpFraming.STATUS_ERROR,
                                "unsupported BHTTP mode".toByteArray())
                            return
                        }
                    }
                    first = false
                }
            }
        }

        override fun close() {
            running.set(false)
            try {
                serverSocket.close()
            } catch (_: IOException) {
            }
            executor.shutdownNow()
        }
    }
}
