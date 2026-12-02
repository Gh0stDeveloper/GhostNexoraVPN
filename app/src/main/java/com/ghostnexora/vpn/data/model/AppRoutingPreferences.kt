package com.ghostnexora.vpn.data.model

import androidx.annotation.StringRes
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.util.AppText

enum class AppRoutingMode(
    val id: String,
    @StringRes val labelRes: Int,
    @StringRes val descriptionRes: Int
) {
    ALL(
        id = "all",
        labelRes = R.string.routing_all,
        descriptionRes = R.string.routing_all_desc
    ),
    ONLY_SELECTED(
        id = "only_selected",
        labelRes = R.string.routing_only_selected,
        descriptionRes = R.string.routing_only_selected_desc
    ),
    EXCLUDE_SELECTED(
        id = "exclude_selected",
        labelRes = R.string.routing_exclude_selected,
        descriptionRes = R.string.routing_exclude_selected_desc
    );

    /** Localized name. */
    val label: String get() = AppText.get(labelRes)

    /** Localized description. */
    val description: String get() = AppText.get(descriptionRes)

    companion object {
        fun fromId(value: String?): AppRoutingMode = entries.firstOrNull { it.id == value } ?: ALL
    }
}

data class AppRoutingPreferences(
    val mode: AppRoutingMode = AppRoutingMode.ALL,
    val packages: Set<String> = emptySet()
) {
    val normalizedPackages: Set<String>
        get() = packages
            .asSequence()
            .map(String::trim)
            .filter { it.isNotBlank() && PACKAGE_PATTERN.matches(it) }
            .toSortedSet()

    val requiresSelection: Boolean get() = mode == AppRoutingMode.ONLY_SELECTED
    val isValid: Boolean get() = !requiresSelection || normalizedPackages.isNotEmpty()

    companion object {
        private val PACKAGE_PATTERN = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")
    }
}