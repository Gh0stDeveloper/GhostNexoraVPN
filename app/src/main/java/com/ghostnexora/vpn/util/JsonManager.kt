package com.ghostnexora.vpn.util

import org.json.JSONObject
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.ghostnexora.vpn.BuildConfig
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.data.model.ConnectionMode
import com.ghostnexora.vpn.data.model.ProxyConfig
import com.ghostnexora.vpn.data.model.TlsVerificationMode
import com.ghostnexora.vpn.data.model.VpnProfile
import com.ghostnexora.vpn.security.AppManagedConfigKeyProvider
import com.ghostnexora.vpn.security.DeviceBoundConfigCodec
import com.ghostnexora.vpn.security.Gnx3ConfigCodec
import com.ghostnexora.vpn.security.Gnx3ConfigException
import com.ghostnexora.vpn.security.Gnx3ProtectionKey
import com.ghostnexora.vpn.security.Gnx3ProtectionMode
import com.ghostnexora.vpn.security.HtmlNoteSanitizer
import com.ghostnexora.vpn.security.LockedProfileVault
import com.ghostnexora.vpn.security.NativeGuard
import com.ghostnexora.vpn.security.NexoraGuard
import com.ghostnexora.vpn.security.TrustedClock
import com.ghostnexora.vpn.security.NexoraGuardException
import com.ghostnexora.vpn.security.SecureConfigCodec
import com.ghostnexora.vpn.security.SecureConfigException
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonSyntaxException
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class JsonManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appManagedKeyProvider: AppManagedConfigKeyProvider,
    private val lockedProfileVault: LockedProfileVault,
    private val deviceBoundCodec: DeviceBoundConfigCodec
) {
    private val gson: Gson = GsonBuilder().serializeNulls().create()

    fun importFromUri(uri: Uri, passphrase: CharArray? = null): ImportResult {
        return try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                input.readBytesLimited(MAX_IMPORT_BYTES)
            } ?: return ImportResult.Error(AppText.get(R.string.import_err_open))
            try {
                parseImportBytes(bytes, passphrase)
            } finally {
                NativeGuard.wipe(bytes)
            }
        } catch (error: Throwable) {
            ImportResult.Error(AppText.get(R.string.import_err_read, safeError(error)))
        }
    }

    fun importFromString(rawText: String, passphrase: CharArray? = null): ImportResult {
        if (rawText.isBlank()) return ImportResult.Error(AppText.get(R.string.import_err_empty_content))
        if (rawText.length > MAX_IMPORT_TEXT_CHARS) {
            return ImportResult.Error(AppText.get(R.string.import_err_text_too_large))
        }
        return if (Gnx3ConfigCodec.isTextEnvelope(rawText)) {
            runCatching { Gnx3ConfigCodec.decodeTextEnvelope(rawText) }
                .fold(
                    onSuccess = { parseGnx3(it, passphrase) },
                    onFailure = { ImportResult.Error(safeError(it)) }
                )
        } else if (SecureConfigCodec.isTextEnvelope(rawText)) {
            val password = passphrase ?: return ImportResult.PasswordRequired(AppText.get(R.string.import_err_password_required))
            runCatching { SecureConfigCodec.decodeTextEnvelope(rawText) }
                .fold(
                    onSuccess = { parseEncrypted(it, password) },
                    onFailure = { ImportResult.Error(safeError(it)) }
                )
        } else {
            parseImportText(rawText)
        }
    }

    /**
     * Saves the bundle as `Download/Nexora Tunnel/<fileName>.nxt`, keeping
     * exactly the name chosen by the user. An earlier export with the same
     * name is replaced.
     */
    fun exportToDownloads(
        profiles: List<VpnProfile>,
        options: BundleExportOptions,
        fileName: String
    ): Uri? = writeToDownloads(encodeBundle(profiles, options), fileName)

    fun exportToUri(uri: Uri, profiles: List<VpnProfile>, options: BundleExportOptions): Boolean {
        val encrypted = encodeBundle(profiles, options)
        return context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
            output.write(encrypted)
            true
        } ?: false
    }

    fun exportIndividualToCache(
        profile: VpnProfile,
        options: IndividualExportOptions,
        fileName: String
    ): File {
        require(!profile.isLocked) {
            AppText.get(R.string.import_err_locked_reexport)
        }
        val encrypted = encryptIndividual(profile, options)
        val root = File(context.cacheDir, "shared_configs").apply { mkdirs() }
        root.listFiles()
            ?.filter { System.currentTimeMillis() - it.lastModified() > SHARED_FILE_MAX_AGE_MS }
            ?.forEach { it.deleteRecursively() }
        // A private subfolder per share keeps the exact user file name.
        val directory = File(root, UUID.randomUUID().toString()).apply { mkdirs() }
        return File(directory, exportFileName(fileName, profile.name)).apply {
            writeBytes(encrypted)
        }
    }

    fun exportIndividualToDownloads(
        profile: VpnProfile,
        options: IndividualExportOptions,
        fileName: String
    ): Uri? = writeToDownloads(encryptIndividual(profile, options), fileName.ifBlank { profile.name })

    /** Final file name: the user's name without forbidden characters, plus `.nxt`. */
    fun exportFileName(requested: String, fallback: String = DEFAULT_FILE_NAME): String {
        val base = requested.trim()
            .removeSuffix(".$FILE_EXTENSION")
            .replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_")
            .trim()
            .take(96)
            .ifBlank { fallback.trim().replace(Regex("""[\\/:*?"<>|]"""), "_").take(96) }
            .ifBlank { DEFAULT_FILE_NAME }
        return "$base.$FILE_EXTENSION"
    }

    fun validatePassphrase(passphrase: CharArray): ValidationResult =
        if (SecureConfigCodec.validatePassphrase(passphrase)) {
            ValidationResult(true, AppText.get(R.string.import_password_valid), 0)
        } else {
            ValidationResult(false, AppText.get(R.string.import_password_short), 0)
        }

    private fun parseImportBytes(bytes: ByteArray, passphrase: CharArray?): ImportResult {
        if (bytes.isEmpty()) return ImportResult.Error(AppText.get(R.string.import_err_empty_file))
        if (NexoraGuard.isNxt(bytes)) return parseNxt(bytes, passphrase)
        if (bytes.size >= GNX4_MAGIC.size && GNX4_MAGIC.indices.all { bytes[it] == GNX4_MAGIC[it] }) {
            val inner = NativeGuard.openGnx4(bytes)
            try {
                return parseBinaryEnvelope(inner, passphrase)
                    ?: ImportResult.Error(AppText.get(R.string.import_err_unknown_format))
            } finally {
                NativeGuard.wipe(inner)
            }
        }
        return parseBinaryEnvelope(bytes, passphrase)
            ?: importFromString(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"), passphrase)
    }

    /** Opens a `.nxt` file sealed by the Rust protection module. */
    private fun parseNxt(bytes: ByteArray, passphrase: CharArray?): ImportResult {
        val flags = NexoraGuard.flags(bytes)
        if (flags >= 0 && flags and NexoraGuard.FLAG_PASSWORD != 0 && (passphrase == null || passphrase.isEmpty())) {
            return ImportResult.PasswordRequired(context.getString(R.string.nxt_password_required))
        }
        // The expiry is read from the authenticated header and checked against the
        // trusted time before anything is decrypted.
        val expiresAt = NexoraGuard.expiryMillis(bytes)
        var trustedNow = 0L
        if (expiresAt > 0) {
            trustedNow = TrustedClock.nowMillis()
            if (trustedNow <= 0) return ImportResult.Error(context.getString(R.string.nxt_time_unavailable))
            if (trustedNow >= expiresAt) {
                return ImportResult.Error(context.getString(R.string.nxt_expired, formatDateTime(expiresAt)))
            }
        }
        val plaintext = try {
            NexoraGuard.open(bytes, passphrase, DeviceIdentity.id(context), trustedNow)
        } catch (error: NexoraGuardException) {
            return when (error.code) {
                NexoraGuardException.PASSWORD_REQUIRED ->
                    ImportResult.PasswordRequired(context.getString(R.string.nxt_password_required))
                NexoraGuardException.WRONG_PASSWORD ->
                    ImportResult.PasswordRequired(context.getString(R.string.nxt_wrong_password))
                NexoraGuardException.DEVICE_MISMATCH ->
                    ImportResult.Error(context.getString(R.string.nxt_device_mismatch))
                NexoraGuardException.UNAVAILABLE ->
                    ImportResult.Error(context.getString(R.string.nxt_unavailable))
                NexoraGuardException.EXPIRED ->
                    ImportResult.Error(context.getString(R.string.nxt_expired, formatDateTime(expiresAt)))
                NexoraGuardException.TIME_UNAVAILABLE ->
                    ImportResult.Error(context.getString(R.string.nxt_time_unavailable))
                else -> ImportResult.Error(context.getString(R.string.nxt_corrupted))
            }
        }
        return try {
            importDocument(
                plaintext.toString(Charsets.UTF_8),
                sourceName = context.getString(R.string.nxt_source),
                expiresAt = expiresAt.coerceAtLeast(0L)
            )
        } catch (error: Throwable) {
            ImportResult.Error(safeError(error))
        } finally {
            NativeGuard.wipe(plaintext)
        }
    }

    /**
     * Imports a decoded document: a bundle (`profiles`) or one profile
     * document with its creator lock policy.
     */
    private fun importDocument(json: String, sourceName: String, expiresAt: Long = 0L): ImportResult {
        if (com.google.gson.JsonParser.parseString(json).asJsonObject.has("profiles")) {
            return parseGnx3Bundle(json, sourceName, expiresAt)
        }
        val document = gson.fromJson(json, Gnx3ProfileDocument::class.java)
            ?: return ImportResult.Error(AppText.get(R.string.import_err_empty_package))
        require(document.packageId.isNotBlank()) { AppText.get(R.string.import_err_package_identity) }
        if (document.locked) NativeGuard.requireProtectedRuntime()
        val mapped = document.profile?.toVpnProfile()
            ?: return ImportResult.Error(AppText.get(R.string.import_err_no_valid_profile))
        val sanitizedNote = HtmlNoteSanitizer.sanitize(document.noteHtml.orEmpty())
        val imported = mapped.copy(
            id = UUID.randomUUID().toString(),
            noteHtml = sanitizedNote,
            notes = "",
            isLocked = document.locked,
            sealedConfig = "",
            lockedPackageId = document.packageId,
            protectionVersion = 3,
            createdAt = System.currentTimeMillis(),
            lastUsed = "",
            isFavorite = false,
            expiresAt = expiresAt
        )
        val ready = if (document.locked) lockedProfileVault.seal(imported, document.packageId) else imported
        return ImportResult.Success(
            profiles = listOf(lockedProfileVault.visible(ready)),
            sourceName = sourceName,
            storageProfiles = listOf(ready)
        )
    }

    private fun parseBinaryEnvelope(bytes: ByteArray, passphrase: CharArray?): ImportResult? =
        if (DeviceBoundConfigCodec.matches(bytes)) {
            val plaintext = deviceBoundCodec.decrypt(bytes)
            try {
                parseGnx3Bundle(plaintext.toString(Charsets.UTF_8), "GNX")
            } finally {
                NativeGuard.wipe(plaintext)
            }
        } else if (Gnx3ConfigCodec.isEncrypted(bytes)) {
            parseGnx3(bytes, passphrase)
        } else if (SecureConfigCodec.isEncrypted(bytes)) {
            passphrase?.let { parseEncrypted(bytes, it) }
                ?: ImportResult.PasswordRequired(AppText.get(R.string.import_err_password_required_file))
        } else {
            null
        }

    private fun parseEncrypted(bytes: ByteArray, passphrase: CharArray): ImportResult {
        return try {
            val json = SecureConfigCodec.decrypt(bytes, passphrase)
            parseJson(json)?.let { result ->
                when (result) {
                    is ImportResult.Success -> result.copy(sourceName = "GNX2")
                    else -> result
                }
            } ?: ImportResult.Error(AppText.get(R.string.import_err_no_profiles_inside))
        } catch (error: SecureConfigException) {
            ImportResult.Error(error.message ?: AppText.get(R.string.import_err_cannot_open))
        } catch (error: Throwable) {
            ImportResult.Error(safeError(error))
        }
    }

    private fun parseGnx3(
        bytes: ByteArray,
        passphrase: CharArray?
    ): ImportResult {
        return try {
            val info = Gnx3ConfigCodec.inspect(bytes)
            if (info.locked) NativeGuard.requireProtectedRuntime()
            val decoded = when (info.protectionMode) {
                Gnx3ProtectionMode.PASSWORD -> {
                    val password = passphrase ?: return ImportResult.PasswordRequired(
                        AppText.get(R.string.import_err_password_required_config)
                    )
                    Gnx3ConfigCodec.decrypt(
                        bytes,
                        Gnx3ProtectionKey.Password(password)
                    )
                }
                Gnx3ProtectionMode.APP_MANAGED -> {
                    val appKey = appManagedKeyProvider.obtain()
                    try {
                        Gnx3ConfigCodec.decrypt(
                            bytes,
                            Gnx3ProtectionKey.AppManaged(appKey)
                        )
                    } finally {
                        NativeGuard.wipe(appKey)
                    }
                }
            }
            // Older GNX3 exports store one profile under "profile".
            if (com.google.gson.JsonParser.parseString(decoded.json).asJsonObject.has("profiles")) {
                require(!decoded.info.locked) { AppText.get(R.string.import_err_invalid_lock) }
                return parseGnx3Bundle(decoded.json, "GNX3")
            }
            val document = gson.fromJson(decoded.json, Gnx3ProfileDocument::class.java)
                ?: return ImportResult.Error(AppText.get(R.string.import_err_package_empty))
            require(document.formatVersion == 3) { AppText.get(R.string.import_err_unsupported_document) }
            require(document.packageId.isNotBlank()) { AppText.get(R.string.import_err_package_no_identity) }
            require(document.locked == decoded.info.locked) {
                AppText.get(R.string.import_err_lock_altered)
            }
            val mapped = document.profile?.toVpnProfile()
                ?: return ImportResult.Error(AppText.get(R.string.import_err_package_no_profile))
            val sanitizedNote = HtmlNoteSanitizer.sanitize(document.noteHtml.orEmpty())
            val imported = mapped.copy(
                id = UUID.randomUUID().toString(),
                noteHtml = sanitizedNote,
                notes = "",
                isLocked = document.locked,
                sealedConfig = "",
                lockedPackageId = document.packageId,
                protectionVersion = 3,
                createdAt = System.currentTimeMillis(),
                lastUsed = "",
                isFavorite = false
            )
            val ready = if (document.locked) {
                lockedProfileVault.seal(imported, document.packageId)
            } else {
                imported
            }
            ImportResult.Success(
                profiles = listOf(lockedProfileVault.visible(ready)),
                sourceName = if (document.locked) {
                    AppText.get(R.string.import_source_individual_locked)
                } else {
                    AppText.get(R.string.import_source_individual)
                },
                storageProfiles = listOf(ready)
            )
        } catch (error: Gnx3ConfigException) {
            ImportResult.Error(error.message ?: AppText.get(R.string.import_err_open_config))
        } catch (error: Throwable) {
            ImportResult.Error(safeError(error))
        }
    }

    private fun parseImportText(rawText: String): ImportResult {
        if (rawText.isBlank()) return ImportResult.Error(AppText.get(R.string.import_err_empty_file))
        val trimmed = rawText.trim()
        val dnstt = if (trimmed.startsWith("{")) runCatching { JSONObject(trimmed) }.getOrNull() else null
        if (dnstt?.optString("type") == "gnx-dnstt") {
            return runCatching {
                val config = com.ghostnexora.vpn.tunnel.DnsTunnelProfile.parse(trimmed)
                ImportResult.Success(listOf(VpnProfile(
                    name = dnstt.optString("name").ifBlank { "DNSTT + ${config.backend.connectionModeLabel}" },
                    host = config.domain,
                    port = 53,
                    connectionMode = ConnectionMode.DNSTT.id,
                    method = ConnectionMode.DNSTT.family,
                    payload = trimmed
                )), AppText.get(R.string.import_source_dnstt))
            }.getOrElse { ImportResult.Error(AppText.get(R.string.import_err_dnstt)) }
        }
        if (com.ghostnexora.vpn.tunnel.openvpn.OvpnConfig.looksLikeOvpn(trimmed)) {
            return try {
                val config = com.ghostnexora.vpn.tunnel.openvpn.OvpnConfig.parse(trimmed)
                val remote = config.remotes.first()
                ImportResult.Success(listOf(VpnProfile(
                    name = "OpenVPN ${remote.host}",
                    host = remote.host,
                    port = remote.port,
                    username = config.inlineUsername.orEmpty(),
                    password = config.inlinePassword.orEmpty(),
                    connectionMode = ConnectionMode.OPENVPN.id,
                    method = ConnectionMode.OPENVPN.family,
                    payload = trimmed
                )), AppText.get(R.string.import_source_openvpn))
            } catch (error: com.ghostnexora.vpn.tunnel.openvpn.OvpnException) {
                ImportResult.Error(error.message ?: AppText.get(R.string.import_err_openvpn))
            }
        }
        com.ghostnexora.vpn.data.model.WireGuardImport.parseConf(trimmed)?.let { wireGuard ->
            return ImportResult.Success(listOf(wireGuard.toProfile()), AppText.get(R.string.import_source_wireguard))
        }
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            val xrayProfiles = ProtocolLinkParser.parseXrayJson(trimmed)
            if (xrayProfiles.isNotEmpty()) {
                return ImportResult.Success(xrayProfiles, AppText.get(R.string.import_source_xray_json))
            }
            parseJson(trimmed)?.let { return it }
        }

        val protocolProfiles = ProtocolLinkParser.parseText(rawText)
        if (protocolProfiles.isNotEmpty()) {
            val source = when {
                rawText.contains("vmess://", true) -> AppText.get(R.string.import_source_vmess)
                rawText.contains("vless://", true) -> AppText.get(R.string.import_source_vless)
                rawText.contains("ss://", true) -> AppText.get(R.string.import_source_shadowsocks)
                rawText.contains("trojan://", true) -> AppText.get(R.string.import_source_trojan)
                rawText.contains("hysteria2://", true) || rawText.contains("hy2://", true) -> AppText.get(R.string.import_source_hysteria2)
                rawText.contains("ssh://", true) -> AppText.get(R.string.import_source_ssh)
                rawText.contains("wireguard://", true) || rawText.contains("wg://", true) -> AppText.get(R.string.import_source_wireguard_links)
                rawText.contains("[Interface]", true) -> AppText.get(R.string.import_source_wireguard)
                else -> AppText.get(R.string.import_source_links)
            }
            return ImportResult.Success(protocolProfiles, source)
        }
        return ImportResult.Error(AppText.get(R.string.import_err_unrecognized))
    }

    private fun parseJson(jsonString: String): ImportResult? {
        val trimmed = jsonString.trim()
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return null
        return try {
            if (trimmed.startsWith("[")) {
                val profiles = gson.fromJson(trimmed, Array<VpnProfileJson>::class.java)?.toList().orEmpty()
                val mapped = profiles.mapNotNull(VpnProfileJson::toVpnProfile)
                if (mapped.isEmpty()) ImportResult.Error(AppText.get(R.string.import_err_no_profiles))
                else ImportResult.Success(mapped, AppText.get(R.string.import_source_legacy_json))
            } else {
                val document = gson.fromJson(trimmed, VpnProfileDocument::class.java)
                val mapped = document?.profiles.orEmpty().mapNotNull(VpnProfileJson::toVpnProfile)
                if (mapped.isEmpty()) ImportResult.Error(AppText.get(R.string.import_err_no_profiles))
                else ImportResult.Success(mapped, document?.appName ?: AppText.get(R.string.import_source_external))
            }
        } catch (error: JsonSyntaxException) {
            ImportResult.Error(AppText.get(R.string.import_err_malformed_json, error.message?.take(80).orEmpty()))
        } catch (error: Throwable) {
            ImportResult.Error(safeError(error))
        }
    }

    private fun parseGnx3Bundle(json: String, sourceName: String, expiresAt: Long = 0L): ImportResult {
        val bundle = gson.fromJson(json, VpnProfileDocument::class.java)
        val locked = bundle?.locked == true
        if (locked) NativeGuard.requireProtectedRuntime()
        val packageId = bundle?.packageId?.takeIf(String::isNotBlank) ?: UUID.randomUUID().toString()
        val bundleNote = HtmlNoteSanitizer.sanitize(bundle?.noteHtml.orEmpty())
        val imported = bundle?.profiles.orEmpty().map { entry ->
            val profile = requireNotNull(entry.toVpnProfile()) { AppText.get(R.string.import_err_invalid_profile_in_package) }
            profile.copy(
                id = UUID.randomUUID().toString(),
                noteHtml = bundleNote.ifBlank { HtmlNoteSanitizer.sanitize(profile.displayNoteHtml) },
                notes = if (locked) "" else profile.notes,
                isLocked = locked,
                sealedConfig = "",
                lockedPackageId = if (locked) packageId else profile.lockedPackageId,
                protectionVersion = if (locked) 3 else profile.protectionVersion,
                lastUsed = if (locked) "" else profile.lastUsed,
                isFavorite = if (locked) false else profile.isFavorite,
                expiresAt = expiresAt
            )
        }
        require(imported.isNotEmpty()) { AppText.get(R.string.import_err_package_without_profiles) }
        val ready = if (locked) imported.map { lockedProfileVault.seal(it, packageId) } else imported
        return ImportResult.Success(
            profiles = ready.map(lockedProfileVault::visible),
            sourceName = sourceName,
            storageProfiles = ready
        )
    }

    private fun encodeBundle(profiles: List<VpnProfile>, options: BundleExportOptions): ByteArray {
        require(profiles.isNotEmpty() && profiles.none(VpnProfile::isLocked))
        val sanitizedNote = HtmlNoteSanitizer.sanitize(options.noteHtml)
        val exported = profiles.map { profile ->
            profile.copy(
                id = UUID.randomUUID().toString(),
                noteHtml = sanitizedNote.ifBlank { profile.displayNoteHtml },
                notes = if (options.locked) "" else profile.notes,
                isLocked = options.locked,
                sealedConfig = "",
                protectionVersion = if (options.locked) 3 else profile.protectionVersion,
                lastUsed = if (options.locked) "" else profile.lastUsed,
                isFavorite = if (options.locked) false else profile.isFavorite
            )
        }
        val json = exportPlainJson(exported, options.locked, sanitizedNote).toByteArray(Charsets.UTF_8)
        return try {
            sealNxt(json, options.password, options.deviceId, effectiveExpiry(options.expiresAtMillis, profiles))
        } finally {
            NativeGuard.wipe(json)
        }
    }

    private fun encryptIndividual(
        profile: VpnProfile,
        options: IndividualExportOptions
    ): ByteArray {
        require(!profile.isLocked) {
            AppText.get(R.string.import_err_locked_reexport)
        }
        val packageId = UUID.randomUUID().toString()
        val sanitizedNote = HtmlNoteSanitizer.sanitize(options.noteHtml)
        val exportedProfile = profile.copy(
            id = UUID.randomUUID().toString(),
            noteHtml = sanitizedNote,
            notes = "",
            isLocked = options.locked,
            sealedConfig = "",
            lockedPackageId = packageId,
            protectionVersion = 3,
            lastUsed = "",
            isFavorite = false
        )
        val document = Gnx3ProfileDocument(
            packageId = packageId,
            locked = options.locked,
            noteHtml = sanitizedNote,
            exportedAt = utcNow(),
            profile = exportedProfile.toJson()
        )
        val jsonBytes = gson.toJson(document).toByteArray(Charsets.UTF_8)
        return try {
            sealNxt(jsonBytes, options.password, options.deviceId,
                effectiveExpiry(options.expiresAtMillis, listOf(profile)))
        } finally {
            NativeGuard.wipe(jsonBytes)
        }
    }

    /**
     * Expiry of the exported file: the date chosen by the user, never later than
     * the expiry of a profile that was itself imported from an expiring file.
     */
    private fun effectiveExpiry(requested: Long, profiles: List<VpnProfile>): Long =
        (profiles.map(VpnProfile::expiresAt) + requested).filter { it > 0 }.minOrNull() ?: 0L

    fun formatDateTime(epochMillis: Long): String =
        java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
            .format(java.util.Date(epochMillis))

    private fun sealNxt(plaintext: ByteArray, password: CharArray?, deviceId: String?, expiresAt: Long): ByteArray {
        val device = deviceId?.takeIf(String::isNotBlank)?.let {
            requireNotNull(DeviceIdentity.normalize(it)) { context.getString(R.string.nxt_invalid_device) }
        }
        return try {
            NexoraGuard.seal(plaintext, password, device, expiresAt)
        } catch (error: NexoraGuardException) {
            throw IllegalStateException(
                context.getString(
                    if (error.code == NexoraGuardException.UNAVAILABLE) R.string.nxt_unavailable else R.string.nxt_seal_failed
                )
            )
        }
    }

    private fun exportPlainJson(
        profiles: List<VpnProfile>,
        locked: Boolean = false,
        noteHtml: String = ""
    ): String {
        val document = VpnProfileDocument(
            appName = "Nexora Tunnel VPN",
            version = BuildConfig.VERSION_NAME,
            exportedAt = utcNow(),
            packageId = UUID.randomUUID().toString(),
            locked = locked,
            noteHtml = noteHtml,
            profiles = profiles.map(VpnProfile::toJson)
        )
        return gson.toJson(document)
    }

    private fun utcNow(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())

    private fun writeToDownloads(bytes: ByteArray, fileName: String): Uri? {
        val safeFileName = exportFileName(fileName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relativePath = Environment.DIRECTORY_DOWNLOADS + File.separator + EXPORT_FOLDER + File.separator
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val resolver = context.contentResolver
            // Reuse an earlier export with the same name so Android does not
            // rename the new file to "name (1).nxt".
            val existing = resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?",
                arrayOf(safeFileName, relativePath),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    android.content.ContentUris.withAppendedId(collection, cursor.getLong(0))
                } else {
                    null
                }
            }
            if (existing != null) {
                val replaced = runCatching {
                    resolver.openOutputStream(existing, "wt")?.use { output ->
                        output.write(bytes)
                        output.flush()
                        true
                    } ?: false
                }.getOrDefault(false)
                if (replaced) return existing
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeFileName)
                put(MediaStore.MediaColumns.MIME_TYPE, MIME_GNX)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: return null
            return try {
                val stream = resolver.openOutputStream(uri)
                if (stream == null) {
                    resolver.delete(uri, null, null)
                    return null
                }
                stream.use { output ->
                    output.write(bytes)
                    output.flush()
                }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } catch (error: Throwable) {
                resolver.delete(uri, null, null)
                throw error
            }
        }
        // Android 8–9: the public Downloads folder needs a storage permission
        // the app does not request, so use the app's own Documents folder.
        val directory = File(
            context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir,
            EXPORT_FOLDER
        ).apply { mkdirs() }
        val output = File(directory, safeFileName)
        output.writeBytes(bytes)
        return Uri.fromFile(output)
    }

    /** Human-readable location of automatic exports. */
    fun exportLocation(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${Environment.DIRECTORY_DOWNLOADS}/$EXPORT_FOLDER"
        } else {
            "Android/data/${context.packageName}/files/${Environment.DIRECTORY_DOCUMENTS}/$EXPORT_FOLDER"
        }

    private fun java.io.InputStream.readBytesLimited(maxBytes: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            total += read
            require(total <= maxBytes) { AppText.get(R.string.import_err_file_too_large) }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun safeError(error: Throwable): String =
        error.message?.take(160)?.takeIf(String::isNotBlank) ?: AppText.get(R.string.import_err_unavailable)

    companion object {
        private val GNX4_MAGIC = "GNX4".toByteArray(Charsets.US_ASCII)
        private const val GNX4_OVERHEAD = 4 + 16 + 24 + 12 + 1088 + 32 + 2 * 16
        const val MAX_IMPORT_BYTES = 32 * 1024 * 1024
        const val MAX_IMPORT_TEXT_CHARS = 44 * 1024 * 1024
        const val MIME_GNX = "application/vnd.ghostnexora.gnx"
        const val FILE_EXTENSION = "nxt"
        const val EXPORT_FOLDER = "Nexora Tunnel"
        const val DEFAULT_FILE_NAME = "nexora_configuraciones"
        private const val SHARED_FILE_MAX_AGE_MS = 24 * 60 * 60 * 1000L
    }
}

/**
 * Export options. Every file is protected with the application key; a
 * password and a recipient device ID are optional extra factors.
 */
data class BundleExportOptions(
    val locked: Boolean = false,
    val noteHtml: String = "",
    val password: CharArray? = null,
    val deviceId: String? = null,
    /** Expiry of the file in epoch milliseconds; 0 = never. */
    val expiresAtMillis: Long = 0L
)

data class IndividualExportOptions(
    val locked: Boolean,
    val noteHtml: String,
    val password: CharArray? = null,
    val deviceId: String? = null,
    /** Expiry of the file in epoch milliseconds; 0 = never. */
    val expiresAtMillis: Long = 0L
)

data class Gnx3ProfileDocument(
    val formatVersion: Int = 3,
    val packageId: String = "",
    val locked: Boolean = false,
    val noteHtml: String? = "",
    val exportedAt: String? = null,
    val profile: VpnProfileJson? = null
)

data class VpnProfileDocument(
    val appName: String? = "Nexora Tunnel VPN",
    val version: String? = BuildConfig.VERSION_NAME,
    val exportedAt: String? = null,
    val packageId: String? = "",
    val locked: Boolean = false,
    val noteHtml: String? = "",
    val profiles: List<VpnProfileJson>? = null
)

data class VpnProfileJson(
    val id: String? = null,
    val name: String? = null,
    val host: String? = null,
    val port: Int? = 443,
    val username: String? = "",
    val password: String? = "",
    val method: String? = "ssh",
    val connectionMode: String? = null,
    val sslEnabled: Boolean? = true,
    val sni: String? = "",
    val tlsVerificationMode: String? = TlsVerificationMode.STRICT.id,
    val payload: String? = "",
    val udpgw: String? = "",
    val transportPayload: String? = "",
    val proxy: ProxyJson? = null,
    val tags: List<String>? = emptyList(),
    val notes: String? = "",
    val noteHtml: String? = "",
    val enabled: Boolean? = true,
    val lastUsed: String? = ""
) {
    fun toVpnProfile(): VpnProfile? {
        val resolvedHost = host?.trim().orEmpty()
        if (resolvedHost.isEmpty()) return null
        return VpnProfile(
            id = id?.takeIf(String::isNotBlank) ?: UUID.randomUUID().toString(),
            name = name?.trim()?.ifEmpty { resolvedHost } ?: resolvedHost,
            host = resolvedHost,
            port = port?.takeIf { it in 1..65535 } ?: 443,
            username = username.orEmpty(),
            password = password.orEmpty(),
            method = method ?: "ssh",
            connectionMode = ConnectionMode.fromStored(connectionMode, method, sslEnabled).id,
            sslEnabled = sslEnabled ?: false,
            sni = sni.orEmpty(),
            tlsVerificationMode = TlsVerificationMode.fromStored(tlsVerificationMode).id,
            payload = payload.orEmpty(),
            udpgw = udpgw.orEmpty().trim(),
            transportPayload = transportPayload.orEmpty(),
            proxy = ProxyConfig(
                host = proxy?.host.orEmpty(),
                port = proxy?.port ?: 0,
                type = proxy?.type.orEmpty()
            ),
            tagsRaw = tags?.joinToString(",").orEmpty(),
            notes = notes.orEmpty(),
            noteHtml = HtmlNoteSanitizer.sanitize(noteHtml.orEmpty()),
            enabled = enabled ?: true,
            lastUsed = lastUsed.orEmpty(),
            createdAt = System.currentTimeMillis()
        )
    }
}

data class ProxyJson(
    val host: String? = "",
    val port: Int? = 0,
    val type: String? = ""
)

fun VpnProfile.toJson() = VpnProfileJson(
    id = id,
    name = name,
    host = host,
    port = port,
    username = username,
    password = password,
    method = method,
    connectionMode = connectionMode,
    sslEnabled = sslEnabled,
    sni = sni,
    tlsVerificationMode = selectedTlsVerificationMode.id,
    payload = payload,
    udpgw = udpgw,
    transportPayload = transportPayload,
    proxy = ProxyJson(proxy.host, proxy.port, proxy.type),
    tags = tags,
    notes = notes,
    noteHtml = HtmlNoteSanitizer.sanitize(displayNoteHtml),
    enabled = enabled,
    lastUsed = lastUsed
)

sealed class ImportResult {
    data class Success(
        val profiles: List<VpnProfile>,
        val sourceName: String,
        val storageProfiles: List<VpnProfile> = profiles
    ) : ImportResult()
    data class PasswordRequired(val message: String) : ImportResult()
    data class Error(val message: String) : ImportResult()
}

data class ValidationResult(
    val isValid: Boolean,
    val message: String,
    val profileCount: Int
)
