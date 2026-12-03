package com.ghostnexora.vpn.security

import java.nio.CharBuffer

/** Error raised by the native file protection, with its status [code]. */
class NexoraGuardException(val code: Int) : Exception("NXT error $code") {
    companion object {
        const val FORMAT = 1
        const val PASSWORD_REQUIRED = 2
        const val WRONG_PASSWORD = 3
        const val DEVICE_MISMATCH = 4
        const val CORRUPTED = 5
        const val INVALID_INPUT = 6
        const val RANDOM = 7
        const val EXPIRED = 8
        const val TIME_UNAVAILABLE = 9
        const val UNAVAILABLE = 100
    }
}

/**
 * Bridge to the Rust library that seals and opens `.nxt` configuration files.
 *
 * Every file is protected with the application key embedded in the native
 * library. A creator password (never stored, only a verifier derived from
 * it) and a recipient device ID can be added as extra factors.
 */
object NexoraGuard {
    const val FLAG_PASSWORD = 0x01
    const val FLAG_DEVICE = 0x02
    const val FLAG_EXPIRY = 0x04
    private val MAGIC = byteArrayOf('N'.code.toByte(), 'X'.code.toByte(), 'T'.code.toByte(), '1'.code.toByte())

    private val loaded: Boolean = runCatching {
        System.loadLibrary("nexoraguard")
        true
    }.getOrDefault(false)

    @JvmStatic
    private external fun nativeSeal(input: ByteArray, password: ByteArray?, deviceId: String?, expiresAt: Long): ByteArray?

    @JvmStatic
    private external fun nativeOpen(input: ByteArray, password: ByteArray?, deviceId: String?, now: Long): ByteArray?

    @JvmStatic
    private external fun nativeExpiry(input: ByteArray): Long

    @JvmStatic
    private external fun nativeInspect(input: ByteArray): Int

    @JvmStatic
    private external fun nativeGuardStatus(): Int

    const val GUARD_DEBUGGER = 0x01
    const val GUARD_ROOT = 0x02
    const val GUARD_EMULATOR = 0x04

    /**
     * Bitmask of the tamper signals the native layer detects (debugger, root,
     * emulator). 0 means the environment looks clean; -1 when the native
     * library is unavailable. Deeper, cross-process protection is handled by
     * the separate Nexora-Shield project.
     */
    fun guardStatus(): Int = if (loaded) runCatching { nativeGuardStatus() }.getOrDefault(-1) else -1

    val isAvailable: Boolean get() = loaded

    fun isNxt(bytes: ByteArray): Boolean =
        bytes.size >= MAGIC.size && MAGIC.indices.all { bytes[it] == MAGIC[it] }

    /** Header flags of an NXT file, or -1 when it is not one. */
    fun flags(bytes: ByteArray): Int = if (loaded) nativeInspect(bytes) else -1

    /** Expiry of an NXT file in epoch milliseconds, 0 when it does not expire, -1 when unknown. */
    fun expiryMillis(bytes: ByteArray): Long {
        if (!loaded) return -1
        val seconds = nativeExpiry(bytes)
        return if (seconds > 0) seconds * 1000L else seconds
    }

    /** @param expiresAtMillis expiry in epoch milliseconds, or 0 for a file that never expires */
    fun seal(plaintext: ByteArray, password: CharArray?, deviceId: String?, expiresAtMillis: Long = 0L): ByteArray {
        if (!loaded) throw NexoraGuardException(NexoraGuardException.UNAVAILABLE)
        val passwordBytes = password?.takeIf { it.isNotEmpty() }?.let(::utf8)
        try {
            return unwrap(nativeSeal(plaintext, passwordBytes, deviceId?.takeIf(String::isNotBlank),
                if (expiresAtMillis > 0) expiresAtMillis / 1000L else 0L))
        } finally {
            passwordBytes?.fill(0)
        }
    }

    /**
     * @param trustedNowMillis current time from [TrustedClock]; required to
     * open files that expire (0 = unknown, which rejects those files).
     */
    fun open(data: ByteArray, password: CharArray?, deviceId: String?, trustedNowMillis: Long): ByteArray {
        if (!loaded) throw NexoraGuardException(NexoraGuardException.UNAVAILABLE)
        val passwordBytes = password?.takeIf { it.isNotEmpty() }?.let(::utf8)
        try {
            return unwrap(nativeOpen(data, passwordBytes, deviceId?.takeIf(String::isNotBlank),
                if (trustedNowMillis > 0) trustedNowMillis / 1000L else 0L))
        } finally {
            passwordBytes?.fill(0)
        }
    }

    private fun unwrap(result: ByteArray?): ByteArray {
        if (result == null || result.isEmpty()) throw NexoraGuardException(NexoraGuardException.FORMAT)
        val status = result[0].toInt()
        if (status != 0) {
            result.fill(0)
            throw NexoraGuardException(status)
        }
        val payload = result.copyOfRange(1, result.size)
        result.fill(0)
        return payload
    }

    private fun utf8(chars: CharArray): ByteArray {
        val buffer = Charsets.UTF_8.encode(CharBuffer.wrap(chars))
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        if (buffer.hasArray()) buffer.array().fill(0)
        return bytes
    }
}
