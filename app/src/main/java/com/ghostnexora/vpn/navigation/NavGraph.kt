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
    modifier: Modifier = Modifier,
    onOpenMenu: () -> Unit = {}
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
                onOpenMenu = onOpenMenu,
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
                onOpenMenu = onOpenMenu,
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
            LogsScreen(onOpenMenu = onOpenMenu)
        }

        composable(Screen.Settings.route) {
            SettingsScreen(
                onOpenMenu = onOpenMenu,
                onOpenLanguage = { navController.navigate(Screen.Language.route) { launchSingleTop = true } }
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

@Composable
fun GhostNavigationDrawer(
    navController: NavHostController,
    drawerState: DrawerState,
    gesturesEnabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val currentBackStack by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStack?.destination?.route

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = gesturesEnabled,
        scrimColor = BackgroundDeep.copy(alpha = 0.7f),
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.width(Dimens.DrawerWidth),
                drawerContainerColor = SurfaceDark,
                drawerContentColor = TextPrimary,
                drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)
            ) {
                val navigate: (Screen) -> Unit = { screen ->
                    coroutineScope.launch { drawerState.close() }
                    navController.navigateToTopLevel(screen, currentRoute)
                }
                Column(
                    Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = Dimens.SpaceMD)
                        .padding(top = Dimens.SpaceMD, bottom = Dimens.SpaceXL),
                    verticalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
                ) {
                    DrawerHeader(onClose = { coroutineScope.launch { drawerState.close() } })
                    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
                        DrawerQuickAction(Screen.CreateProfile, Modifier.weight(1f), onClick = navigate)
                        DrawerQuickAction(Screen.Import, Modifier.weight(1f), onClick = navigate)
                    }
                    val groups = listOf(
                        R.string.drawer_connection to listOf(Screen.Dashboard, Screen.Profiles, Screen.AppRouting),
                        R.string.drawer_files to listOf(Screen.Import, Screen.Export),
                        R.string.drawer_system to listOf(Screen.Logs, Screen.Settings, Screen.About)
                    )
                    groups.forEach { (label, screens) ->
                        Column(verticalArrangement = Arrangement.spacedBy(Dimens.SpaceXS)) {
                            Text(
                                stringResource(label).uppercase(),
                                modifier = Modifier.padding(start = Dimens.SpaceSM, bottom = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = TextTertiary
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(SurfaceDim)
                                    .padding(6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                screens.forEach { screen ->
                                    GhostDrawerItem(
                                        screen = screen,
                                        isSelected = currentRoute == screen.route,
                                        onClick = { navigate(screen) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        content = content
    )
}

@Composable
private fun DrawerHeader(onClose: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.linearGradient(listOf(PrimaryContainer, SecondaryContainer))
            )
            .padding(Dimens.SpaceLG)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(OnPrimaryContainer.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(androidx.compose.ui.res.painterResource(com.ghostnexora.vpn.R.drawable.ic_nexora_logo), null, tint = OnPrimaryContainer, modifier = Modifier.size(30.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    color = OnPrimaryContainer,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    stringResource(R.string.drawer_version, BuildConfig.VERSION_NAME),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(OnPrimaryContainer.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = OnPrimaryContainer,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd)) {
            Icon(Icons.Filled.Close, stringResource(R.string.drawer_close), tint = OnPrimaryContainer)
        }
    }
}

/** Large tonal shortcut shown under the header. */
@Composable
private fun DrawerQuickAction(screen: Screen, modifier: Modifier, onClick: (Screen) -> Unit) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(TertiaryContainer)
            .clickable(role = Role.Button) { onClick(screen) }
            .padding(Dimens.SpaceMD),
        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
    ) {
        Icon(screen.iconSelected, contentDescription = null, tint = OnTertiaryContainer, modifier = Modifier.size(24.dp))
        Text(
            stringResource(screen.title),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = OnTertiaryContainer,
            maxLines = 1
        )
    }
}

@Composable
private fun GhostDrawerItem(
    screen: Screen,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (isSelected) PrimaryContainer else Color.Transparent)
            .selectable(selected = isSelected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = Dimens.SpaceSM, vertical = Dimens.SpaceSM),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (isSelected) OnPrimaryContainer.copy(alpha = 0.14f) else SurfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isSelected) screen.iconSelected else screen.icon,
                contentDescription = null,
                tint = if (isSelected) OnPrimaryContainer else BrandCyan,
                modifier = Modifier.size(Dimens.DrawerIconSize)
            )
        }
        Text(
            text = stringResource(screen.title),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            color = if (isSelected) OnPrimaryContainer else TextPrimary
        )
        if (isSelected) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(OnPrimaryContainer)
            )
        }
    }
}
