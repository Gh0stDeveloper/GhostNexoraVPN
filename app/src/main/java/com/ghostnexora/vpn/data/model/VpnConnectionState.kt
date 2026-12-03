package com.ghostnexora.vpn.data.model

import com.ghostnexora.vpn.R

sealed class VpnConnectionState {
    data object Disconnected : VpnConnectionState()
    data class Connecting(val profileName: String = "") : VpnConnectionState()
    data class Reconnecting(
        val profileName: String = "",
        val attempt: Int = 1,
        val nextRetryMs: Long = 0L
    ) : VpnConnectionState()
    data class Connected(
        val profileName: String = "",
        val serverIp: String = "",
        val connectedSince: Long = System.currentTimeMillis()
    ) : VpnConnectionState()
    data object Disconnecting : VpnConnectionState()
    data class Error @JvmOverloads constructor(
        val message: String = "",
        val profileName: String = "",
        /** Stable classification used by the connection toast (e.g. SSH-401, EXPIRED). */
        val code: String = ""
    ) : VpnConnectionState()

    val isConnected: Boolean get() = this is Connected
    val isConnecting: Boolean get() = this is Connecting || this is Reconnecting
    val isDisconnected: Boolean get() = this is Disconnected
    val hasError: Boolean get() = this is Error

    val labelRes: Int get() = when (this) {
        is Disconnected -> R.string.status_disconnected
        is Connecting -> R.string.status_connecting
        is Reconnecting -> R.string.status_reconnecting
        is Connected -> R.string.status_protected
        is Disconnecting -> R.string.status_disconnecting
        is Error -> R.string.status_error_short
    }

    val actionLabelRes: Int get() = when (this) {
        is Disconnected -> R.string.btn_connect
        is Connecting -> R.string.status_connecting
        is Reconnecting, is Connected -> R.string.btn_disconnect
        is Disconnecting -> R.string.status_closing
        is Error -> R.string.btn_retry
    }

    fun label(): String = when (this) {
        is Disconnected -> "Desconectado"
        is Connecting -> "Verificando…"
        is Reconnecting -> "Reconectando…"
        is Connected -> "Conectado"
        is Disconnecting -> "Desconectando…"
        is Error -> "Error"
    }

    fun actionLabel(): String = when (this) {
        is Disconnected -> "Conectar"
        is Connecting -> "Verificando…"
        is Reconnecting -> "Desconectar"
        is Connected -> "Desconectar"
        is Disconnecting -> "Cerrando…"
        is Error -> "Reintentar"
    }
}
