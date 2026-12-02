package com.ghostnexora.vpn.security

import com.ghostnexora.vpn.util.AppText
import com.ghostnexora.vpn.R

import android.os.Debug
import java.security.SecureRandom

/** Puente JNI para el sobre GNX4 y el endurecimiento de formatos anteriores. */
object NativeGuard {
    private const val FALLBACK_DOMAIN = "GhostNexoraVPN|GNX2|secure-config"

    private val exportRandom = SecureRandom()

    private val nativeLoaded: Boolean = runCatching {
        System.loadLibrary("ghostguard")
        true
    }.getOrDefault(false)

    @JvmStatic
    private external fun nativeDomainSeparator(): ByteArray

    @JvmStatic
    private external fun nativeWipe(buffer: ByteArray)

    @JvmStatic
    private external fun nativeGnx3KeyFragment(): ByteArray

    @JvmStatic
    private external fun nativeRuntimeCompromised(): Boolean

    @JvmStatic
    private external fun nativeSealGnx4(input: ByteArray, randomness: ByteArray): ByteArray?

    @JvmStatic
    private external fun nativeOpenGnx4(input: ByteArray): ByteArray?

    fun sealGnx4(input: ByteArray): ByteArray {
        check(nativeLoaded) { AppText.get(R.string.sec_unavailable) }
        // XChaCha20 nonce, AES-GCM nonce and encapsulation randomness for ML-KEM and X25519.
        val randomness = ByteArray(24 + 12 + 32 + 32)
        return try {
            exportRandom.nextBytes(randomness)
            checkNotNull(nativeSealGnx4(input, randomness)) { AppText.get(R.string.sec_seal_failed) }
        } finally {
            wipe(randomness)
        }
    }

    fun openGnx4(input: ByteArray): ByteArray {
        check(nativeLoaded) { AppText.get(R.string.sec_unavailable) }
        return requireNotNull(nativeOpenGnx4(input)) { AppText.get(R.string.sec_invalid_file) }
    }

    fun domainSeparator(): ByteArray = if (nativeLoaded) {
        runCatching { nativeDomainSeparator() }
            .getOrElse { FALLBACK_DOMAIN.toByteArray(Charsets.UTF_8) }
    } else {
        FALLBACK_DOMAIN.toByteArray(Charsets.UTF_8)
    }

    fun wipe(vararg buffers: ByteArray?) {
        buffers.filterNotNull().forEach { buffer ->
            if (nativeLoaded) {
                runCatching { nativeWipe(buffer) }
                    .onFailure { buffer.fill(0) }
            } else {
                buffer.fill(0)
            }
        }
    }

    /**
     * Fragmento de diversificación para el modo GNX3 administrado por la app.
     * No se trata como una clave maestra: se combina con la firma del APK y el
     * paquete. Cualquier secreto incluido en un cliente distribuido puede ser
     * recuperado por un atacante con control total del dispositivo.
     */
    fun gnx3KeyFragment(): ByteArray = if (nativeLoaded) {
        runCatching { nativeGnx3KeyFragment() }
            .getOrElse { fallbackGnx3Fragment() }
    } else {
        fallbackGnx3Fragment()
    }

    fun isInstrumentationDetected(): Boolean {
        if (Debug.isDebuggerConnected() || Debug.waitingForDebugger()) return true
        return nativeLoaded && runCatching { nativeRuntimeCompromised() }.getOrDefault(false)
    }

    fun requireProtectedRuntime() {
        check(!isInstrumentationDetected()) {
            AppText.get(R.string.sec_instrumentation)
        }
    }

    private fun fallbackGnx3Fragment(): ByteArray =
        byteArrayOf(
            0x6f, 0x05, 0x50, 0x38, 0x7d, 0x11, 0x64, 0x2e,
            0x17, 0x6a, 0x08, 0x5d, 0x3c, 0x21, 0x73, 0x49,
            0x0f, 0x62, 0x55, 0x14, 0x7b, 0x28, 0x03, 0x6e,
            0x19, 0x45, 0x2a, 0x72, 0x59, 0x0c, 0x67, 0x31
        )
}
