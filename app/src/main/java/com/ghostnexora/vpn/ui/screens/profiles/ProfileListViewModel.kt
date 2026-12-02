package com.ghostnexora.vpn.ui.screens.profiles

import com.ghostnexora.vpn.R
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ghostnexora.vpn.data.model.VpnProfile
import com.ghostnexora.vpn.data.repository.ProfileRepository
import com.ghostnexora.vpn.security.Gnx3ProtectionMode
import com.ghostnexora.vpn.util.IndividualExportOptions
import com.ghostnexora.vpn.util.DeviceIdentity
import com.ghostnexora.vpn.util.JsonManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class ProfileListViewModel @Inject constructor(
    private val repository: ProfileRepository,
    private val jsonManager: JsonManager,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _activeFilter = MutableStateFlow(ProfileFilter.ALL)
    val activeFilter: StateFlow<ProfileFilter> = _activeFilter.asStateFlow()

    private val _uiState = MutableStateFlow(ProfileListUiState())
    val uiState: StateFlow<ProfileListUiState> = _uiState.asStateFlow()

    val activeProfileId: StateFlow<String> = repository.activeProfileId
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    @OptIn(ExperimentalCoroutinesApi::class)
    val profiles: StateFlow<List<VpnProfile>> = combine(
        _searchQuery,
        _activeFilter
    ) { query, filter -> query to filter }
        .flatMapLatest { (query, filter) ->
            when {
                query.isNotBlank() -> repository.searchProfiles(query.trim())
                filter == ProfileFilter.FAVORITES -> repository.favoriteProfiles
                filter == ProfileFilter.ENABLED -> repository.enabledProfiles
                else -> repository.allProfiles
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }

    fun clearSearch() {
        _searchQuery.value = ""
    }

    fun setFilter(filter: ProfileFilter) {
        _activeFilter.value = filter
    }

    fun selectActiveProfile(profileId: String) {
        viewModelScope.launch {
            repository.setActiveProfileId(profileId)
            _uiState.update { it.copy(snackbarMessage = context.getString(R.string.profiles_msg_selected)) }
        }
    }

    fun toggleFavorite(profile: VpnProfile) {
        viewModelScope.launch {
            repository.setFavorite(profile.id, !profile.isFavorite)
            _uiState.update {
                it.copy(snackbarMessage = if (profile.isFavorite) context.getString(R.string.profiles_msg_unfavorite) else context.getString(R.string.profiles_msg_favorite))
            }
        }
    }

    fun duplicateProfile(profile: VpnProfile) {
        if (profile.isLocked) {
            _uiState.update {
                it.copy(snackbarMessage = context.getString(R.string.profiles_msg_locked_duplicate))
            }
            return
        }
        viewModelScope.launch {
            val copy = profile.copy(
                id = UUID.randomUUID().toString(),
                name = uniqueCopyName(profile.name),
                isFavorite = false,
                lastUsed = "",
                createdAt = System.currentTimeMillis()
            )
            repository.saveProfile(copy)
            _uiState.update { it.copy(snackbarMessage = context.getString(R.string.profiles_msg_duplicated, copy.name)) }
        }
    }

    fun requestDelete(profile: VpnProfile) {
        _uiState.update { it.copy(profileToDelete = profile) }
    }

    fun dismissDelete() {
        _uiState.update { it.copy(profileToDelete = null) }
    }

    fun confirmDelete() {
        val profile = _uiState.value.profileToDelete ?: return
        viewModelScope.launch {
            repository.deleteProfile(profile)
            if (activeProfileId.value == profile.id) repository.clearActiveProfile()
            _uiState.update {
                it.copy(
                    profileToDelete = null,
                    snackbarMessage = "\"${profile.name}\" eliminado"
                )
            }
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun openIndividualExport(profile: VpnProfile) {
        if (profile.isLocked) {
            _uiState.update {
                it.copy(snackbarMessage = context.getString(R.string.profiles_msg_locked_export))
            }
            return
        }
        _uiState.update {
            it.copy(
                exportProfile = profile,
                exportLocked = true,
                exportUsePassword = false,
                exportPassword = "",
                exportPasswordConfirmation = "",
                exportLockDevice = false,
                exportDeviceId = "",
                exportExpiresAt = 0L,
                exportFileName = profile.name.trim(),
                exportNoteHtml = profile.displayNoteHtml,
                exportError = null
            )
        }
    }

    fun dismissIndividualExport() {
        _uiState.update {
            it.copy(
                exportProfile = null,
                exportPassword = "",
                exportPasswordConfirmation = "",
                exportError = null
            )
        }
    }

    fun setExportLocked(value: Boolean) {
        _uiState.update { it.copy(exportLocked = value, exportError = null) }
    }

    fun setExportUsePassword(value: Boolean) {
        _uiState.update {
            it.copy(
                exportUsePassword = value,
                exportPassword = if (value) it.exportPassword else "",
                exportPasswordConfirmation = if (value) it.exportPasswordConfirmation else "",
                exportError = null
            )
        }
    }

    fun setExportPassword(value: String) {
        _uiState.update { it.copy(exportPassword = value.take(256), exportError = null) }
    }

    fun setExportPasswordConfirmation(value: String) {
        _uiState.update {
            it.copy(exportPasswordConfirmation = value.take(256), exportError = null)
        }
    }

    /** Folder where automatic exports are saved, for display. */
    val exportLocation: String get() = jsonManager.exportLocation()

    fun setExportFileName(value: String) {
        _uiState.update { it.copy(exportFileName = value.take(96), exportError = null) }
    }

    fun setExportLockDevice(value: Boolean) {
        _uiState.update { it.copy(exportLockDevice = value, exportError = null) }
    }

    fun setExportDeviceId(value: String) {
        _uiState.update { it.copy(exportDeviceId = value.trim().take(80), exportError = null) }
    }

    fun useThisDeviceForExport() {
        _uiState.update { it.copy(exportDeviceId = DeviceIdentity.id(context), exportError = null) }
    }

    fun setExportExpiry(epochMillis: Long) {
        _uiState.update { it.copy(exportExpiresAt = epochMillis, exportError = null) }
    }

    fun setExportNoteHtml(value: String) {
        _uiState.update { it.copy(exportNoteHtml = value.take(64 * 1024), exportError = null) }
    }

    fun exportIndividual(share: Boolean) {
        val state = _uiState.value
        val profile = state.exportProfile ?: return
        if (state.exportUsePassword && state.exportPassword.length < MIN_EXPORT_PASSWORD) {
            _uiState.update { it.copy(exportError = context.getString(R.string.profiles_msg_password_short)) }
            return
        }

        if (state.exportLockDevice && DeviceIdentity.normalize(state.exportDeviceId) == null) {
            _uiState.update { it.copy(exportError = context.getString(R.string.nxt_invalid_device)) }
            return
        }
        if (state.exportExpiresAt in 1..System.currentTimeMillis() + 60_000L) {
            _uiState.update { it.copy(exportError = context.getString(R.string.export_expiry_past)) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(exportInProgress = true, exportError = null) }
            val password = state.exportPassword
                .takeIf { state.exportUsePassword }
                ?.toCharArray()
            try {
                val options = IndividualExportOptions(
                    locked = state.exportLocked,
                    noteHtml = state.exportNoteHtml,
                    password = password,
                    deviceId = state.exportDeviceId.takeIf { state.exportLockDevice },
                    expiresAtMillis = state.exportExpiresAt
                )
                if (share) {
                    val file = jsonManager.exportIndividualToCache(profile, options, state.exportFileName)
                    _uiState.update {
                        it.copy(
                            exportInProgress = false,
                            exportProfile = null,
                            exportPassword = "",
                            exportPasswordConfirmation = "",
                            shareFilePath = file.absolutePath
                        )
                    }
                } else {
                    val uri = jsonManager.exportIndividualToDownloads(profile, options, state.exportFileName)
                    check(uri != null) { context.getString(R.string.profiles_msg_save_failed) }
                    _uiState.update {
                        it.copy(
                            exportInProgress = false,
                            exportProfile = null,
                            exportPassword = "",
                            exportPasswordConfirmation = "",
                            snackbarMessage = context.getString(
                                R.string.profiles_msg_saved_at,
                                "${jsonManager.exportLocation()}/${jsonManager.exportFileName(state.exportFileName, profile.name)}"
                            )
                        )
                    }
                }
            } catch (error: Throwable) {
                _uiState.update {
                    it.copy(
                        exportInProgress = false,
                        exportError = error.message?.take(160)
                            ?: context.getString(R.string.profiles_msg_create_failed)
                    )
                }
            } finally {
                password?.fill('\u0000')
            }
        }
    }

    fun consumeSharedFile() {
        _uiState.update { it.copy(shareFilePath = null) }
    }

    private fun uniqueCopyName(name: String): String {
        val clean = name.trim().ifBlank { context.getString(R.string.profile_default_name) }
        val suffix = context.getString(R.string.profile_copy_suffix)
        return if (clean.endsWith(suffix, ignoreCase = true)) "$clean 2" else "$clean $suffix"
    }
}

data class ProfileListUiState(
    val profileToDelete: VpnProfile? = null,
    val snackbarMessage: String? = null,
    val exportProfile: VpnProfile? = null,
    val exportLocked: Boolean = true,
    val exportUsePassword: Boolean = false,
    val exportPassword: String = "",
    val exportPasswordConfirmation: String = "",
    val exportLockDevice: Boolean = false,
    val exportDeviceId: String = "",
    /** Expiry of the exported file in epoch milliseconds; 0 = never. */
    val exportExpiresAt: Long = 0L,
    val exportFileName: String = "",
    val exportNoteHtml: String = "",
    val exportInProgress: Boolean = false,
    val exportError: String? = null,
    val shareFilePath: String? = null
) {
    val exportPasswordValid: Boolean
        get() = !exportUsePassword ||
            (
                exportPassword.length >= MIN_EXPORT_PASSWORD
                )
}

/** Minimum password length accepted by the file protection module. */
const val MIN_EXPORT_PASSWORD = 6

enum class ProfileFilter(@androidx.annotation.StringRes val labelRes: Int) {
    ALL(R.string.profiles_filter_all),
    FAVORITES(R.string.profiles_filter_favorites),
    ENABLED(R.string.profiles_filter_enabled)
}
