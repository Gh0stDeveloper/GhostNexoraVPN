package com.ghostnexora.vpn.data.model

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Entidad principal que representa un perfil VPN.
 * Mapeada directamente a la tabla Room y al JSON de importación/exportación.
 */
@Entity(tableName = "vpn_profiles")
data class VpnProfile(

    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String = UUID.randomUUID().toString(),

    @ColumnInfo(name = "name")
    val name: String = "",

    @ColumnInfo(name = "host")
    val host: String = "",

    @ColumnInfo(name = "port")
    val port: Int = 443,

    @ColumnInfo(name = "username")
    val username: String = "",

    @ColumnInfo(name = "password")
    val password: String = "",

    // Campo legado para compatibilidad con versiones previas
    @ColumnInfo(name = "method")
    val method: String = "ssh",

    @ColumnInfo(name = "connection_mode")
    val connectionMode: String = ConnectionMode.SSH_DIRECT.id,

    @ColumnInfo(name = "ssl_enabled")
    val sslEnabled: Boolean = false,

    @ColumnInfo(name = "sni")
    val sni: String = "",

    @ColumnInfo(name = "tls_verification_mode", defaultValue = "'strict'")
    val tlsVerificationMode: String = TlsVerificationMode.STRICT.id,

    @ColumnInfo(name = "payload")
    val payload: String = "",

    /**
     * Dirección del BadVPN UDP Gateway (`host:puerto`) en el servidor SSH.
     * Vacío desactiva el reenvío UDP por SSH.
     */
    @ColumnInfo(name = "udpgw", defaultValue = "''")
    val udpgw: String = "",

    /**
     * Payload HTTP enviado antes del transporte en los modos que lo admiten
     * fuera del campo payload (OpenVPN por TCP, cuyo payload es el perfil .ovpn).
     */
    @ColumnInfo(name = "transport_payload", defaultValue = "''")
    val transportPayload: String = "",

    /**
     * Fecha de caducidad (epoch ms) heredada del archivo .nxt importado; 0 si
     * no caduca. Se verifica con [com.ghostnexora.vpn.security.TrustedClock]
     * antes de conectar.
     */
    @ColumnInfo(name = "expires_at", defaultValue = "0")
    val expiresAt: Long = 0L,

    // Proxy embebido (proxy_host, proxy_port, proxy_type)
    @Embedded
    val proxy: ProxyConfig = ProxyConfig(),

    // Tags almacenados como String separado por comas, convertidos en lista
    @ColumnInfo(name = "tags")
    val tagsRaw: String = "",

    @ColumnInfo(name = "notes")
    val notes: String = "",

    @ColumnInfo(name = "note_html", defaultValue = "''")
    val noteHtml: String = "",

    @ColumnInfo(name = "is_locked", defaultValue = "0")
    val isLocked: Boolean = false,

    /**
     * Sobre local AES-GCM protegido por Android Keystore. Solo se utiliza para
     * perfiles GNX3 bloqueados y nunca debe entregarse a la interfaz.
     */
    @ColumnInfo(name = "sealed_config", defaultValue = "''")
    val sealedConfig: String = "",

    @ColumnInfo(name = "locked_package_id", defaultValue = "''")
    val lockedPackageId: String = "",

    @ColumnInfo(name = "protection_version", defaultValue = "0")
    val protectionVersion: Int = 0,

    @ColumnInfo(name = "enabled")
    val enabled: Boolean = true,

    @ColumnInfo(name = "last_used")
    val lastUsed: String = "",

    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "is_favorite")
    val isFavorite: Boolean = false
) {
    /** Convierte el campo raw en lista limpia de tags */
    val tags: List<String>
        get() = tagsRaw
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    /** Representación legible del servidor */
    val serverAddress: String
        get() = if (isLocked) com.ghostnexora.vpn.util.AppText.get(com.ghostnexora.vpn.R.string.profile_hidden) else "$host:$port"

    /** Indica si el perfil tiene credenciales configuradas */
    val hasCredentials: Boolean
        get() = username.isNotEmpty() && password.isNotEmpty()

    /** Modo real seleccionado, con compatibilidad para perfiles antiguos */
    val selectedMode: ConnectionMode
        get() = ConnectionMode.fromStored(connectionMode, method, sslEnabled)

    /** Política de certificado aplicada a los modos SSH sobre TLS. */
    val selectedTlsVerificationMode: TlsVerificationMode
        get() = TlsVerificationMode.fromStored(tlsVerificationMode)

    /** Etiqueta amigable para mostrar en UI */
    val connectionModeLabel: String
        get() = if (isLocked) com.ghostnexora.vpn.util.AppText.get(com.ghostnexora.vpn.R.string.profile_protected_config) else selectedMode.label

    /** True si el perfil requiere un host SNI */
    val requiresSni: Boolean
        get() = selectedMode.requiresSni

    /** True si el perfil requiere proxy */
    val requiresProxy: Boolean
        get() = selectedMode.requiresProxy

    /** True si el perfil requiere payload */
    val requiresPayload: Boolean
        get() = selectedMode.requiresPayload

    /** Nota enriquecida nueva, con compatibilidad para notas de texto antiguas. */
    val displayNoteHtml: String
        get() = noteHtml.ifBlank {
            // Older versions stored an automatic "imported from" text as the note.
            notes.takeUnless { it.startsWith(LEGACY_IMPORT_NOTE) }.orEmpty()
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\n", "<br>")
                .takeIf(String::isNotBlank)
                ?.let { "<p>$it</p>" }
                .orEmpty()
        }

    companion object {
        private const val LEGACY_IMPORT_NOTE = "Importado desde "

        /** Crea un perfil vacío listo para edición */
        fun empty() = VpnProfile(
            id = UUID.randomUUID().toString(),
            createdAt = System.currentTimeMillis()
        )

        /** Convierte lista de tags a String raw para Room */
        fun tagsToRaw(tags: List<String>): String =
            tags.joinToString(",")
    }
}
