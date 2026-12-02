package com.ghostnexora.vpn.ui.screens.history

import com.ghostnexora.vpn.R
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ghostnexora.vpn.data.model.LogEntry
import com.ghostnexora.vpn.data.model.VpnProfile
import com.ghostnexora.vpn.data.repository.ProfileRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import javax.inject.Inject

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val repository: ProfileRepository,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val _selectedProfileId = MutableStateFlow<String?>(null)
    val selectedProfileId: StateFlow<String?> = _selectedProfileId.asStateFlow()

    val profiles: StateFlow<List<VpnProfile>> = repository.allProfiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val historyLogs: StateFlow<List<LogEntry>> = combine(
        repository.allLogs,
        _selectedProfileId
    ) { allLogs, profileId ->
        val filtered = if (profileId == null) {
            allLogs
        } else {
            allLogs.filter { it.profileId == profileId }
        }
        filtered.sortedWith(
            compareByDescending<LogEntry> { it.timestamp }.thenByDescending { it.id }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val selectedProfileName: StateFlow<String> = combine(
        profiles,
        selectedProfileId
    ) { allProfiles, profileId ->
        when (profileId) {
            null -> context.getString(R.string.history_all_profiles)
            else -> allProfiles.firstOrNull { it.id == profileId }?.name?.ifBlank { context.getString(R.string.profile_unnamed) }
                ?: context.getString(R.string.history_deleted_profile)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), context.getString(R.string.history_all_profiles))

    fun selectProfile(profileId: String?) {
        _selectedProfileId.value = profileId
    }

    fun clearFilter() {
        _selectedProfileId.update { null }
    }
}
