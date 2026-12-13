package com.ghostnexora.vpn.data.model

import androidx.annotation.StringRes
import com.ghostnexora.vpn.R

/** IP protocol preference of an HCR profile. */
enum class HcrIpProtocol(val id: String, val label: String) {
    AUTO("auto", "Auto"),
    IPV4("ipv4", "IPv4"),
    IPV6("ipv6", "IPv6");

    companion object {
        fun fromId(value: String?): HcrIpProtocol =
            entries.firstOrNull { it.id.equals(value?.trim(), ignoreCase = true) } ?: AUTO
    }
}

/**
 * Typed view of an HCR (DragonCore HTTP/Custom Relay) profile. The SSH
 * credentials live in [VpnProfile.username]/[VpnProfile.password] and the
 * panel host/port in [VpnProfile.host]/[VpnProfile.port]; the transport
 * tuning below lives in [VpnProfile.payload], encoded with [XrayOptionCodec].
 *
 * Defaults are this client's own choice (the DragonCore server only
 * documents its side: 16384-byte download frames, 10 s poll timeout):
 * 4 parallel upload connections, 4 frames per poll, automatic chunk size
 * by calibration, adaptive download on, 10 s connect timeout, 2 retries.
 */
data class HcrOptions(
    /** Wrap the TCP connection to the panel in TLS. */
    val useTls: Boolean = false,
    /** Parallel upload connections, 1..16. */
    val upload: Int = 4,
    /** Download frames requested per poll, 1..32. */
    val batch: Int = 4,
    /** Bytes per upload frame, 1..32768; 0 means automatic by calibration. */
    val chunk: Int = 0,
    /** Grow/shrink the poll batch with the measured download throughput. */
    val adaptiveDownload: Boolean = true,
    /** Measure the Connect round-trip and pick the chunk size from it. */
    val autoCalibration: Boolean = true,
    /** TCP/TLS connect timeout, seconds, 1..120. */
    val connectTimeoutSec: Int = 10,
    /** Reconnect attempts for the initial transport open, 0..10. */
    val retries: Int = 2,
    /** Resolve the panel host to an address before connecting. */
    val resolveDns: Boolean = true,
    val ipProtocol: HcrIpProtocol = HcrIpProtocol.AUTO,
    val extras: Map<String, String> = emptyMap()
) {
    /** Chunk size actually sent on the wire (0 is resolved by calibration). */
    fun effectiveChunkSize(calibratedRttMs: Long): Int {
        if (chunk > 0) return chunk.coerceIn(1, 32768)
        if (!autoCalibration) return 8192
        return when {
            calibratedRttMs < 100 -> 16384
            calibratedRttMs < 300 -> 8192
            else -> 4096
        }
    }

    @StringRes
    fun validationError(): Int? = when {
        upload !in 1..16 -> R.string.hcr_err_upload
        batch !in 1..32 -> R.string.hcr_err_batch
        chunk !in 0..32768 -> R.string.hcr_err_chunk
        connectTimeoutSec !in 1..120 -> R.string.hcr_err_timeout
        retries !in 0..10 -> R.string.hcr_err_retries
        else -> null
    }

    fun encode(): String {
        val values = mutableListOf(
            "up" to upload.toString(),
            "batch" to batch.toString(),
            "chunk" to chunk.toString(),
            "timeout" to connectTimeoutSec.toString(),
            "retry" to retries.toString(),
            "ip" to ipProtocol.id
        )
        if (useTls) values += "tls" to "1"
        // adapt/calib/dns default to true on parse, so they must always be
        // written; omitting one when false would silently flip it to true.
        values += "adapt" to if (adaptiveDownload) "1" else "0"
        values += "calib" to if (autoCalibration) "1" else "0"
        values += "dns" to if (resolveDns) "1" else "0"
        extras.forEach { (key, value) -> values += key to value }
        return XrayOptionCodec.encode(values)
    }

    companion object {
        private val knownKeys = setOf(
            "tls", "up", "batch", "chunk", "adapt", "calib", "timeout", "retry", "dns", "ip"
        )

        private fun flag(value: String?): Boolean =
            value != null && (value == "1" || value.equals("true", true))

        private fun intValue(map: Map<String, String>, key: String, fallback: Int): Int =
            map[key]?.toIntOrNull() ?: fallback

        @JvmStatic
        fun parse(payload: String): HcrOptions {
            val map = XrayOptionCodec.decode(payload)
            return HcrOptions(
                useTls = flag(map["tls"]),
                upload = intValue(map, "up", 4).coerceIn(1, 16),
                batch = intValue(map, "batch", 4).coerceIn(1, 32),
                chunk = intValue(map, "chunk", 0).coerceIn(0, 32768),
                adaptiveDownload = if (map.containsKey("adapt")) flag(map["adapt"]) else true,
                autoCalibration = if (map.containsKey("calib")) flag(map["calib"]) else true,
                connectTimeoutSec = intValue(map, "timeout", 10).coerceIn(1, 120),
                retries = intValue(map, "retry", 2).coerceIn(0, 10),
                resolveDns = if (map.containsKey("dns")) flag(map["dns"]) else true,
                ipProtocol = HcrIpProtocol.fromId(map["ip"]),
                extras = map.filterKeys { it !in knownKeys }.filterValues(String::isNotBlank)
            )
        }
    }
}
