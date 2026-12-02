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
    private val MAGIC = byteArrayOf('N'.code.toByte(), 'X'.code.toByte(), 'T'.code.toByte(), '1'.code.toByte())

    private val loaded: Boolean = runCatching {
        System.loadLibrary("nexoraguard")
        true
    }.getOrDefault(false)

    @JvmStatic
    private external fun nativeSeal(input: ByteArray, password: ByteArray?, deviceId: String?): ByteArray?

    @JvmStatic
    private external fun nativeOpen(input: ByteArray, password: ByteArray?, deviceId: String?): ByteArray?

    @JvmStatic
    private external fun nativeInspect(input: ByteArray): Int

    val isAvailable: Boolean get() = loaded

    fun isNxt(bytes: ByteArray): Boolean =
        bytes.size >= MAGIC.size && MAGIC.indices.all { bytes[it] == MAGIC[it] }

    /** Header flags of an NXT file, or -1 when it is not one. */
    fun flags(bytes: ByteArray): Int = if (loaded) nativeInspect(bytes) else -1

    fun seal(plaintext: ByteArray, password: CharArray?, deviceId: String?): ByteArray {
        if (!loaded) throw NexoraGuardException(NexoraGuardException.UNAVAILABLE)
        val passwordBytes = password?.takeIf { it.isNotEmpty() }?.let(::utf8)
        try {
            return unwrap(nativeSeal(plaintext, passwordBytes, deviceId?.takeIf(String::isNotBlank)))
        } finally {
            passwordBytes?.fill(0)
        }
    }

    fun open(data: ByteArray, password: CharArray?, deviceId: String?): ByteArray {
        if (!loaded) throw NexoraGuardException(NexoraGuardException.UNAVAILABLE)
        val passwordBytes = password?.takeIf { it.isNotEmpty() }?.let(::utf8)
        try {
            return unwrap(nativeOpen(data, passwordBytes, deviceId?.takeIf(String::isNotBlank)))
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
