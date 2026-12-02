package com.ghostnexora.vpn.ui

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Content handed to the app by another application. */
sealed interface IncomingImport {
    /** A file opened or shared from WhatsApp, Telegram, a file manager, etc. */
    data class File(val uri: Uri) : IncomingImport

    /** A share link (vless://, vmess://, ...) or text shared to the app. */
    data class Text(val text: String) : IncomingImport
}

/**
 * Single-slot handoff between MainActivity, which receives the intent, and the
 * Import screen, which validates the content and asks the user to confirm.
 * Nothing is saved until the user confirms the preview.
 */
object IncomingImportBus {
    private val _pending = MutableStateFlow<IncomingImport?>(null)
    val pending: StateFlow<IncomingImport?> = _pending.asStateFlow()

    fun offer(item: IncomingImport) {
        _pending.value = item
    }

    fun consume(): IncomingImport? {
        val item = _pending.value
        _pending.value = null
        return item
    }
}

private val linkSchemes = setOf("vless", "vmess", "trojan", "ss", "hysteria2", "hy2", "ssh")

/** Extracts importable content from a VIEW or SEND intent, or null. */
fun Intent.toIncomingImport(): IncomingImport? = when (action) {
    Intent.ACTION_VIEW -> {
        val uri = data
        when {
            uri == null -> null
            uri.scheme?.lowercase() in linkSchemes -> IncomingImport.Text(uri.toString())
            uri.scheme == "content" -> IncomingImport.File(uri)
            else -> null
        }
    }
    Intent.ACTION_SEND -> {
        val stream = IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)
        val text = getStringExtra(Intent.EXTRA_TEXT)?.trim()
        when {
            stream != null && stream.scheme == "content" -> IncomingImport.File(stream)
            !text.isNullOrBlank() -> IncomingImport.Text(text.take(256 * 1024))
            else -> null
        }
    }
    else -> null
}
