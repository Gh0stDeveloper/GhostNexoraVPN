package com.ghostnexora.vpn.navigation

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.ghostnexora.vpn.BuildConfig
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.ui.screens.about.AboutScreen
import com.ghostnexora.vpn.ui.screens.approuting.AppRoutingScreen
import com.ghostnexora.vpn.ui.screens.dashboard.DashboardScreen
import com.ghostnexora.vpn.ui.screens.importexport.ExportScreen
import com.ghostnexora.vpn.ui.screens.importexport.ImportScreen
import com.ghostnexora.vpn.ui.screens.logs.LogsScreen
import com.ghostnexora.vpn.ui.screens.language.LanguageScreen
import com.ghostnexora.vpn.ui.screens.profiles.CreateEditProfileScreen
import com.ghostnexora.vpn.ui.screens.profiles.ProfileListScreen
import com.ghostnexora.vpn.ui.screens.settings.SettingsScreen
import com.ghostnexora.vpn.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun GhostNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    // A short cross-fade only: sliding whole screens sideways was reported as
    // disorienting. With animations disabled screens switch instantly.
    val animate = UiPreferences.animations
    NavHost(
        navController = navController,
        startDestination = Screen.Dashboard.route,
        modifier = modifier,
        enterTransition = { if (animate) fadeIn(tween(160)) else EnterTransition.None },
        exitTransition = { if (animate) fadeOut(tween(120)) else ExitTransition.None },
        popEnterTransition = { if (animate) fadeIn(tween(160)) else EnterTransition.None },
        popExitTransition = { if (animate) fadeOut(tween(120)) else ExitTransition.None }
    ) {
        composable(Screen.Dashboard.route) { entry ->
            DashboardScreen(
                lifecycleOwner = entry,
                onNavigateToProfiles = {
                    navController.navigate(Screen.Profiles.route) {
                        popUpTo(Screen.Dashboard.route) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            )
        }

        composable(Screen.Profiles.route) {
            ProfileListScreen(
                onImport = { navController.navigate(Screen.Import.route) { launchSingleTop = true } },
                onCreateNew = { navController.navigate(Screen.CreateProfile.route) },
                onEditProfile = { profileId ->
                    navController.navigate(Screen.EditProfile.createRoute(profileId))
                }
            )
        }

        composable(Screen.CreateProfile.route) {
            CreateEditProfileScreen(
                profileId = null,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.EditProfile.route,
            arguments = listOf(
                navArgument(Screen.EditProfile.ARG_PROFILE_ID) {
                    type = NavType.StringType
                }
            )
        ) { backStackEntry ->
            val profileId = backStackEntry.arguments
                ?.getString(Screen.EditProfile.ARG_PROFILE_ID)
            CreateEditProfileScreen(
                profileId = profileId,
                onBack = { navController.popBackStack() }
            )
        }

        composable(Screen.AppRouting.route) {
            AppRoutingScreen(onBack = { navController.popBackStack() })
        }

        composable(Screen.Import.route) {
            ImportScreen(onBack = { navController.popBackStack() })
        }

        composable(Screen.Export.route) {
            ExportScreen(onBack = { navController.popBackStack() })
        }

        composable(Screen.Logs.route) {
            LogsScreen()
        }

        composable(Screen.Settings.route) {
            SettingsScreen(
                onOpenLanguage = { navController.navigate(Screen.Language.route) { launchSingleTop = true } },
                onOpenAppRouting = { navController.navigate(Screen.AppRouting.route) { launchSingleTop = true } },
                onOpenExport = { navController.navigate(Screen.Export.route) { launchSingleTop = true } },
                onOpenAbout = { navController.navigate(Screen.About.route) { launchSingleTop = true } }
            )
        }

        composable(Screen.Language.route) {
            LanguageScreen(onBack = { navController.popBackStack() })
        }

        composable(Screen.About.route) {
            AboutScreen(onBack = { navController.popBackStack() })
        }
    }
}

/** Floating pill-shaped navigation bar for the four main sections. */
@Composable
fun GhostBottomBar(navController: NavHostController, currentRoute: String?) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = Dimens.ScreenPadding, end = Dimens.ScreenPadding, bottom = Dimens.SpaceSM)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(12.dp, RoundedCornerShape(32.dp), clip = false)
                .clip(RoundedCornerShape(32.dp))
                .background(SurfaceVariant)
                .padding(horizontal = Dimens.SpaceXS, vertical = Dimens.SpaceSM)
                .selectableGroup(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            Screen.bottomItems.forEach { screen ->
                val selected = currentRoute == screen.route
                val label = stringResource(screen.title)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(20.dp))
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            onClick = { navController.navigateToTopLevel(screen, currentRoute) }
                        )
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 64.dp, height = 32.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (selected) PrimaryContainer else Color.Transparent),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (selected) screen.iconSelected else screen.icon,
                            contentDescription = null,
                            tint = if (selected) OnPrimaryContainer else TextSecondary
                        )
                    }
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) BrandCyan else TextSecondary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private fun NavHostController.navigateToTopLevel(screen: Screen, currentRoute: String?) {
    if (currentRoute == screen.route) return
    navigate(screen.route) {
        popUpTo(Screen.Dashboard.route) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
