package com.ghostnexora.vpn.ui.screens.importexport

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ghostnexora.vpn.data.model.VpnProfile
import com.ghostnexora.vpn.data.repository.ProfileRepository
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.util.BundleExportOptions
import com.ghostnexora.vpn.util.ImportResult
import com.ghostnexora.vpn.util.DeviceIdentity
import com.ghostnexora.vpn.util.JsonManager
import com.ghostnexora.vpn.util.ProfileTechnicalSummaries
import com.ghostnexora.vpn.util.ProfileTechnicalSummary
import com.ghostnexora.vpn.util.ValidationResult
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ImportExportViewModel @Inject constructor(
    private val repository: ProfileRepository,
    private val jsonManager: JsonManager,
    @ApplicationContext private val context: Context
) : ViewModel() {
    private val _importState = MutableStateFlow(ImportUiState())
    val importState: StateFlow<ImportUiState> = _importState.asStateFlow()

    private val _exportState = MutableStateFlow(ExportUiState())
    val exportState: StateFlow<ExportUiState> = _exportState.asStateFlow()

    private var pendingImportProfiles: List<VpnProfile> = emptyList()

    val allProfiles: StateFlow<List<VpnProfile>> = repository.allProfiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setImportPassword(value: String) {
        _importState.update { it.copy(password = value.take(256), error = null) }
    }

    fun setExportPassword(value: String) {
        _exportState.update { it.copy(password = value.take(256), error = null) }
    }

    fun setExportPasswordConfirmation(value: String) {
        _exportState.update { it.copy(passwordConfirmation = value.take(256), error = null) }
    }

    fun onFilePicked(uri: Uri) = loadFile(uri)

    private fun loadFile(uri: Uri, retry: Boolean = false) {
        if (_importState.value.isLoading) return
        viewModelScope.launch {
            val password = if (retry) _importState.value.password.toCharArray() else charArrayOf()
            try {
                loadImportResult(
                    fileName = resolveFileName(uri),
                    sourceLabel = context.getString(R.string.import_source_file),
                    loader = { jsonManager.importFromUri(uri, password.takeIf { it.isNotEmpty() }) },
                    selectedUri = uri,
                    selectedRawText = null
                )
            } finally {
                password.fill('\u0000')
            }
        }
    }

    fun retryEncryptedImport() {
        val state = _importState.value
        when {
            state.selectedUri != null -> loadFile(state.selectedUri, retry = true)
            state.selectedRawText != null -> loadText(
                state.selectedRawText,
                state.sourceName.ifBlank { context.getString(R.string.import_source_text) },
                retry = true
            )
        }
    }

    fun onTextProvided(rawText: String, sourceLabel: String = context.getString(R.string.import_source_clipboard)) =
        loadText(rawText, sourceLabel)

    private fun loadText(rawText: String, sourceLabel: String, retry: Boolean = false) {
        if (_importState.value.isLoading) return
        viewModelScope.launch {
            val password = if (retry) _importState.value.password.toCharArray() else charArrayOf()
            try {
                loadImportResult(
                    fileName = "${sourceLabel.lowercase().replace(' ', '_')}.txt",
                    sourceLabel = sourceLabel,
                    loader = { jsonManager.importFromString(rawText, password.takeIf { it.isNotEmpty() }) },
                    selectedUri = null,
                    selectedRawText = rawText
                )
            } finally {
                password.fill('\u0000')
            }
        }
    }

    fun confirmImport(merge: Boolean) {
        val profiles = pendingImportProfiles
        if (profiles.isEmpty() || _importState.value.isLoading) return
        viewModelScope.launch {
            _importState.update { it.copy(isLoading = true, error = null) }
            val existing = if (merge) repository.allProfiles.first() else emptyList()
            if (!merge) repository.deleteAllProfiles()
            // Re-importing keeps every profile: a name that already exists gets a
            // numeric suffix instead of replacing or being skipped.
            val usedNames = existing.mapTo(mutableSetOf()) { it.name.trim().lowercase() }
            val unique = profiles.map { profile ->
                val name = uniqueName(profile.name.trim(), usedNames)
                usedNames += name.lowercase()
                if (name == profile.name) profile else profile.copy(name = name)
            }
            if (unique.isNotEmpty()) {
                repository.saveProfiles(unique)
                // The newly imported configuration becomes the active profile so
                // its creator note is immediately available on the home screen.
                repository.setActiveProfileId(unique.first().id)
            }
            pendingImportProfiles = emptyList()
            _importState.update {
                it.copy(
                    isLoading = false,
                    importSuccess = true,
                    importedCount = unique.size,
                    skippedDuplicateCount = 0,
                    password = "",
                    passwordRequired = false,
                    previewProfiles = emptyList(),
                    technicalSummaries = emptyList(),
                    validation = null,
                    duplicateCount = 0,
                    selectedUri = null,
                    selectedRawText = null
                )
            }
        }
    }

    /** Appends " 2", " 3"… to [base] until it is not already in [used] (case-insensitive). */
    private fun uniqueName(base: String, used: Set<String>): String {
        val name = base.ifBlank { context.getString(R.string.profile_default_name) }
        if (name.lowercase() !in used) return name
        var index = 2
        while ("$name $index".lowercase() in used) index++
        return "$name $index"
    }

    fun resetImport() {
        pendingImportProfiles = emptyList()
        _importState.value = ImportUiState()
    }

    fun clearImportMessage() {
        _importState.update { it.copy(importSuccess = false, error = null) }
    }

    private suspend fun loadImportResult(
        fileName: String,
        sourceLabel: String,
        loader: suspend () -> ImportResult,
        selectedUri: Uri?,
        selectedRawText: String?
    ) {
        val retry = _importState.value.let { state ->
            state.passwordRequired && state.selectedUri == selectedUri && state.selectedRawText == selectedRawText
        }
        pendingImportProfiles = emptyList()
        _importState.update { it.copy(isLoading = true, error = null, password = "") }
        try {
            when (val result = withContext(Dispatchers.IO) { loader() }) {
                is ImportResult.Success -> {
                    pendingImportProfiles = result.storageProfiles
                    _importState.update {
                        it.copy(
                            isLoading = false,
                            selectedUri = selectedUri,
                            selectedRawText = selectedRawText,
                            fileName = fileName,
                            previewProfiles = result.profiles,
                            technicalSummaries = result.profiles.map(ProfileTechnicalSummaries::from),
                            sourceName = result.sourceName.ifBlank { sourceLabel },
                            validation = ValidationResult(
                                true,
                                context.getString(R.string.import_msg_valid),
                                result.profiles.size
                            ),
                            duplicateCount = 0,
                            passwordRequired = false,
                            error = null
                        )
                    }
                }

                is ImportResult.PasswordRequired -> _importState.update {
                    pendingImportProfiles = emptyList()
                    it.copy(
                        isLoading = false,
                        selectedUri = selectedUri,
                        selectedRawText = selectedRawText,
                        fileName = fileName,
                        sourceName = sourceLabel,
                        passwordRequired = true,
                        previewProfiles = emptyList(),
                        technicalSummaries = emptyList(),
                        validation = null,
                        duplicateCount = 0,
                        error = result.message
                    )
                }

                is ImportResult.Error -> _importState.update {
                    pendingImportProfiles = emptyList()
                    it.copy(
                        isLoading = false,
                        selectedUri = selectedUri,
                        selectedRawText = selectedRawText,
                        fileName = fileName,
                        sourceName = sourceLabel,
                        error = result.message,
                        passwordRequired = retry,
                        previewProfiles = emptyList(),
                        technicalSummaries = emptyList(),
                        duplicateCount = 0,
                        validation = ValidationResult(false, result.message, 0)
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            _importState.update {
                it.copy(isLoading = false, error = context.getString(R.string.import_msg_unexpected, error.message?.take(120).orEmpty()))
            }
        }
    }

    fun toggleProfileSelection(profileId: String) {
        val current = _exportState.value.selectedIds.toMutableSet()
        if (profileId in current) current.remove(profileId) else current.add(profileId)
        _exportState.update { it.copy(selectedIds = current) }
    }

    fun toggleSelectAll(profiles: List<VpnProfile>) {
        val allIds = profiles.filterNot(VpnProfile::isLocked).map(VpnProfile::id).toSet()
        val current = _exportState.value.selectedIds
        _exportState.update {
            it.copy(selectedIds = if (current.size == allIds.size) emptySet() else allIds)
        }
    }

    fun setExportUsePassword(enabled: Boolean) {
        _exportState.update { it.copy(usePassword = enabled, password = "", passwordConfirmation = "", error = null) }
    }

    fun setExportFileName(value: String) {
        _exportState.update { it.copy(fileName = value.take(96), error = null) }
    }

    /** Folder where automatic exports are saved, for display. */
    val exportLocation: String get() = jsonManager.exportLocation()

    fun exportFileName(): String = jsonManager.exportFileName(_exportState.value.fileName)

    fun setExportLockConfig(enabled: Boolean) {
        _exportState.update { it.copy(lockConfig = enabled, error = null) }
    }

    fun setExportNoteHtml(value: String) {
        _exportState.update { it.copy(noteHtml = value.take(20_000), error = null) }
    }

    fun setExportLockDevice(enabled: Boolean) {
        _exportState.update { it.copy(lockDevice = enabled, error = null) }
    }

    fun setExportDeviceId(value: String) {
        _exportState.update { it.copy(deviceId = value.trim().take(80), error = null) }
    }

    fun useThisDeviceForExport() {
        _exportState.update { it.copy(deviceId = DeviceIdentity.id(context), error = null) }
    }

    fun setExportExpiry(epochMillis: Long) {
        _exportState.update { it.copy(expiresAt = epochMillis, error = null) }
    }

    fun exportSelected(allProfiles: List<VpnProfile>) = export(
        allProfiles,
        savedPath = "$exportLocation/${exportFileName()}"
    ) { selection, options ->
        jsonManager.exportToDownloads(selection, options, _exportState.value.fileName) != null
    }

    fun exportToUri(uri: Uri, allProfiles: List<VpnProfile>) = export(allProfiles, savedPath = null) { selection, options ->
        jsonManager.exportToUri(uri, selection, options)
    }

    private fun export(
        allProfiles: List<VpnProfile>,
        savedPath: String?,
        write: (List<VpnProfile>, BundleExportOptions) -> Boolean
    ) {
        val state = _exportState.value
        if (state.isLoading) return
        val selection = resolveExportSelection(allProfiles)
        if (selection.isEmpty() || !state.passwordValid) {
            _exportState.update { it.copy(error = context.getString(R.string.export_invalid_selection)) }
            return
        }
        if (state.lockDevice && DeviceIdentity.normalize(state.deviceId) == null) {
            _exportState.update { it.copy(error = context.getString(R.string.nxt_invalid_device)) }
            return
        }
        if (state.expiresAt in 1..System.currentTimeMillis() + 60_000L) {
            _exportState.update { it.copy(error = context.getString(R.string.export_expiry_past)) }
            return
        }
        val password = state.password.takeIf { state.usePassword }?.toCharArray()
        val options = BundleExportOptions(
            locked = state.lockConfig,
            noteHtml = state.noteHtml,
            password = password,
            deviceId = state.deviceId.takeIf { state.lockDevice },
            expiresAtMillis = state.expiresAt
        )
        _exportState.update { it.copy(isLoading = true, error = null, savedPath = savedPath) }
        viewModelScope.launch {
            try {
                if (withContext(Dispatchers.IO) { write(selection, options) }) {
                    markExportSuccess(selection.size)
                } else {
                    exportFailed(context.getString(R.string.export_error))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                exportFailed(error.message ?: context.getString(R.string.export_error))
            } finally {
                password?.fill('\u0000')
            }
        }
    }

    private fun exportFailed(message: String) {
        _exportState.update { it.copy(isLoading = false, error = message) }
    }

    fun clearExportMessage() {
        _exportState.update { it.copy(exportSuccess = false, error = null) }
    }

    private fun markExportSuccess(count: Int) {
        _exportState.update {
            it.copy(
                isLoading = false,
                exportSuccess = true,
                exportedCount = count,
                password = "",
                passwordConfirmation = ""
            )
        }
    }

    private fun resolveExportSelection(allProfiles: List<VpnProfile>): List<VpnProfile> =
        allProfiles
            .filterNot(VpnProfile::isLocked)
            .let { eligible ->
                if (_exportState.value.selectedIds.isEmpty()) eligible
                else eligible.filter { it.id in _exportState.value.selectedIds }
            }

    private fun resolveFileName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && index >= 0) cursor.getString(index) else null
        } ?: uri.lastPathSegment ?: "configuracion.gnx"
    }.getOrDefault("configuracion.gnx")
}

data class ImportUiState(
    val isLoading: Boolean = false,
    val selectedUri: Uri? = null,
    val selectedRawText: String? = null,
    val fileName: String = "",
    val sourceName: String = "",
    val previewProfiles: List<VpnProfile> = emptyList(),
    val technicalSummaries: List<ProfileTechnicalSummary> = emptyList(),
    val validation: ValidationResult? = null,
    val duplicateCount: Int = 0,
    val password: String = "",
    val passwordRequired: Boolean = false,
    val importSuccess: Boolean = false,
    val importedCount: Int = 0,
    val skippedDuplicateCount: Int = 0,
    val error: String? = null
) {
    val hasFile: Boolean get() = selectedUri != null || selectedRawText != null
    val canImport: Boolean get() = previewProfiles.isNotEmpty() && !isLoading
}

data class ExportUiState(
    val isLoading: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val usePassword: Boolean = false,
    val lockConfig: Boolean = false,
    val noteHtml: String = "",
    val lockDevice: Boolean = false,
    val deviceId: String = "",
    /** Expiry of the exported file in epoch milliseconds; 0 = never. */
    val expiresAt: Long = 0L,
    val fileName: String = JsonManager.DEFAULT_FILE_NAME,
    val password: String = "",
    val passwordConfirmation: String = "",
    val exportSuccess: Boolean = false,
    val exportedCount: Int = 0,
    val savedPath: String? = null,
    val error: String? = null
) {
    val hasSelection: Boolean get() = selectedIds.isNotEmpty()
    val passwordValid: Boolean
        get() = !usePassword || password.isNotEmpty()
}
