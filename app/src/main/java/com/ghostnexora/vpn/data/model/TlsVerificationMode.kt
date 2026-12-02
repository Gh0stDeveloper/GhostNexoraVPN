package com.ghostnexora.vpn.data.model

import androidx.annotation.StringRes
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.util.AppText

/**
 * Política TLS aplicada únicamente a los transportes SSH encapsulados en TLS.
 *
 * El host del perfil siempre conserva dos responsabilidades: extremo TCP real
 * e identidad lógica SSH. El SNI se envía únicamente en ClientHello para que
 * el servidor TLS seleccione el certificado o virtual host correspondiente.
 *
 * CUSTOM_SNI es una política explícita de interoperabilidad: permite una
 * cadena privada/autofirmada y no exige coincidencia entre el SNI y los SAN.
 * Nunca sustituye el host SSH por el dominio SNI como destino físico. La
 * identidad final continúa protegida por la huella SSH persistente.
 */
enum class TlsVerificationMode(
    val id: String,
    @StringRes val labelRes: Int,
    @StringRes val descriptionRes: Int,
    val verifiesHostname: Boolean,
    val verifiesCertificateChain: Boolean
) {
    STRICT(
        id = "strict",
        labelRes = R.string.tls_mode_strict,
        descriptionRes = R.string.tls_mode_strict_desc,
        verifiesHostname = true,
        verifiesCertificateChain = true
    ),
    CUSTOM_SNI(
        id = "custom_sni",
        labelRes = R.string.tls_mode_custom_sni,
        descriptionRes = R.string.tls_mode_custom_sni_desc,
        verifiesHostname = false,
        verifiesCertificateChain = false
    );

    /** Localized name. */
    val label: String get() = AppText.get(labelRes)

    /** Localized description. */
    val description: String get() = AppText.get(descriptionRes)

    companion object {
        fun fromStored(value: String?): TlsVerificationMode = when (value?.trim()?.lowercase()) {
            CUSTOM_SNI.id,
            "custom",
            "http_custom",
            "injector",
            "relaxed_hostname",
            "allow_sni_mismatch" -> CUSTOM_SNI

            else -> STRICT
        }
    }
}
