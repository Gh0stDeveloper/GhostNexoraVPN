package com.ghostnexora.vpn.ui.screens.language

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.OptionCard
import com.ghostnexora.vpn.ui.theme.ScreenHeader
import com.ghostnexora.vpn.ui.theme.SectionCard
import com.ghostnexora.vpn.util.AppLanguage

/** Language selection inside the app, without opening Android settings. */
@Composable
fun LanguageScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(AppLanguage.current(context)) }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = stringResource(R.string.settings_language),
            icon = Icons.Outlined.Translate,
            onBack = onBack
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.ScreenPadding, vertical = Dimens.SpaceSM),
            verticalArrangement = Arrangement.spacedBy(Dimens.SpaceLG)
        ) {
            SectionCard(
                title = stringResource(R.string.language_title),
                subtitle = stringResource(R.string.language_hint),
                icon = Icons.Outlined.Translate
            ) {
                AppLanguage.Option.entries.forEach { option ->
                    OptionCard(
                        title = stringResource(option.labelRes),
                        description = stringResource(option.descriptionRes),
                        selected = option == selected,
                        onClick = {
                            if (option != selected) {
                                selected = option
                                (context as? Activity)?.let { AppLanguage.apply(it, option) }
                            }
                        }
                    )
                }
            }
        }
    }
}
