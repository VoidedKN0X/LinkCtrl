package com.vknxworks.linkctrl.ui.nav
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import com.vknxworks.linkctrl.ui.theme.islandSource

import com.vknxworks.linkctrl.ui.theme.pulseBackground
import com.vknxworks.linkctrl.ui.theme.PulseStatusBar
import com.vknxworks.linkctrl.ui.theme.pulseGlow
import com.vknxworks.linkctrl.ui.theme.LocalCtrlColors
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.annotation.StringRes
import com.vknxworks.linkctrl.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.SettingsRemote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.vknxworks.linkctrl.container
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.linkctrl.ui.components.LocalBottomClearance
import com.vknxworks.linkctrl.ui.components.CtrlBottomBar
import com.vknxworks.linkctrl.ui.components.TabItem
import com.vknxworks.linkctrl.ui.theme.CtrlColors
import androidx.navigation.toRoute
import com.vknxworks.linkctrl.ui.devices.DeviceScreen
import com.vknxworks.linkctrl.ui.devices.DevicesScreen
import com.vknxworks.linkctrl.ui.devices.FoundItOverlay
import com.vknxworks.linkctrl.ui.devices.PairPrompt
import com.vknxworks.linkctrl.ui.devices.PluginsScreen
import com.vknxworks.linkctrl.ui.remote.CommandsScreen
import com.vknxworks.linkctrl.ui.remote.RemoteScreen
import com.vknxworks.linkctrl.ui.remote.TouchpadScreen
import com.vknxworks.linkctrl.ui.remote.VolumeScreen
import com.vknxworks.linkctrl.ui.settings.AddressesScreen
import com.vknxworks.linkctrl.ui.settings.NotificationAppsScreen
import com.vknxworks.linkctrl.ui.settings.SettingsScreen
import com.vknxworks.linkctrl.ui.settings.TouchpadSettingsScreen
import com.vknxworks.linkctrl.ui.settings.YouScreen

@Composable
fun AppRoot() {
    Surface(Modifier.fillMaxSize().pulseBackground(), color = androidx.compose.ui.graphics.Color.Transparent, contentColor = androidx.compose.material3.MaterialTheme.colorScheme.onBackground) {
        MainScaffold()
        if (com.vknxworks.linkctrl.ui.lock.AppLock.request == null) com.vknxworks.linkctrl.ui.components.SettingsNotice(androidx.compose.ui.platform.LocalContext.current.container.settings.safe)
    }
}

private data class TopDest(val route: Any, @StringRes val label: Int, val icon: ImageVector, val selectedIcon: ImageVector)

/** The tab's icon and its name in the phone's language. */
@Composable
private fun TopDest.item(): TabItem = TabItem(stringResource(label), icon, selectedIcon)

/** Only content tabs: Settings, Backup and About open from the profile picture. */
private val topDestinations = listOf(
    TopDest(DevicesRoute, R.string.tab_devices, Icons.Outlined.Devices, Icons.Filled.Devices),
    TopDest(RemoteRoute, R.string.tab_remote, Icons.Outlined.SettingsRemote, Icons.Filled.SettingsRemote),
)

@Composable
private fun MainScaffold() {
    val navController = rememberNavController()
    // A device's screen asked for by a notification opens on top.
    val opening by OpenRequests.pending.collectAsStateWithLifecycle()
    LaunchedEffect(opening) {
        val r = opening ?: return@LaunchedEffect
        OpenRequests.pending.value = null
        navController.navigate(r) { launchSingleTop = false }
    }
    val navigator = remember(navController) { Navigator(navController) }
    val backStack by navController.currentBackStackEntryAsState()
    val dest = backStack?.destination
    val selectedIndex = topDestinations.indexOfFirst { top -> dest?.hierarchy?.any { it.hasRoute(top.route::class) } == true }

    fun selectTab(i: Int) {
        // The tab you're already on: back to the top of its page.
        if (i == selectedIndex) {
            TabReselect.fire(topDestinations[i].route)
            return
        }
        navController.navigate(topDestinations[i].route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    CompositionLocalProvider(LocalNavigator provides navigator) {
        // One navigation host for both layouts: turning the phone keeps the page you were on and what you typed.
        val host = remember(navController) { androidx.compose.runtime.movableContentOf { AppNavHost(navController) } }
        BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).pulseGlow(LocalCtrlColors.current.isDark).windowInsetsPadding(sideInsets())) {
            if (maxWidth >= 600.dp) {
                // Tablets and unfolded foldables: a side rail.
                Row(Modifier.fillMaxSize()) {
                    NavigationRail(
                        containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = androidx.compose.material3.MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.fillMaxHeight().statusBarsPadding(),
                    ) {
                        Spacer(Modifier.weight(1f))
                        topDestinations.forEachIndexed { i, dest ->
                            val top = dest.item()
                            val selected = i == selectedIndex
                            NavigationRailItem(
                                selected = selected,
                                onClick = { selectTab(i) },
                                icon = { Icon(if (selected) top.selectedIcon else top.icon, contentDescription = top.label) },
                                label = { Text(top.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = CtrlColors.OnAccent,
                                    selectedTextColor = CtrlColors.Text,
                                    indicatorColor = CtrlColors.Accent,
                                    unselectedIconColor = CtrlColors.Muted,
                                    unselectedTextColor = CtrlColors.Muted,
                                ),
                            )
                        }
                        Spacer(Modifier.weight(1f))
                    }
                    Box(Modifier.weight(1f).fillMaxHeight().navigationBarsPadding()) { host() }
                }
            } else {
                PhoneLayout(
                    host = host,
                    showTabs = selectedIndex >= 0,
                    selectedIndex = selectedIndex,
                    onSelect = ::selectTab,
                )
            }
            PulseStatusBar(LocalCtrlColors.current.isDark)
            PairPrompt()
            com.vknxworks.linkctrl.ui.devices.NewPairingPrompt()
            FoundItOverlay()
        }
    }
}

/**
 * Phones: content runs edge to edge and scrolls under the floating bottom bar (20dp from the sides, 28dp
 * above the navigation bar). The bar shows on the main tabs; the tools and other pushed screens get the
 * full height (the reader too).
 */
@Composable
private fun PhoneLayout(
    host: @Composable () -> Unit,
    showTabs: Boolean,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val density = LocalDensity.current
    var overlayHeight by remember { mutableStateOf(0.dp) }

    CompositionLocalProvider(LocalBottomClearance provides if (showTabs) overlayHeight else 0.dp) {
        Box(Modifier.fillMaxSize()) {
            host()
            AnimatedVisibility(
                visible = showTabs,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { overlayHeight = with(density) { it.height.toDp() } },
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
                ) {
                    CtrlBottomBar(
                        items = topDestinations.map { it.item() },
                        selectedIndex = selectedIndex,
                        onSelect = onSelect,
                    )
                }
            }
        }
    }
}

@Composable
private fun AppNavHost(navController: NavHostController) {
    NavHost(navController, startDestination = DevicesRoute, modifier = Modifier.islandSource()) {
        composable<DevicesRoute> { DevicesScreen() }
        composable<RemoteRoute> { RemoteScreen() }
        composable<YouRoute> { YouScreen() }
        composable<SettingsRoute> { SettingsScreen() }
        composable<NotificationAppsRoute> { NotificationAppsScreen() }
        composable<AddressesRoute> { AddressesScreen() }
        composable<TouchpadSettingsRoute> { TouchpadSettingsScreen() }
        composable<DeviceRoute> { DeviceScreen(it.toRoute<DeviceRoute>().id) }
        composable<PluginsRoute> { PluginsScreen(it.toRoute<PluginsRoute>().id) }
        composable<TouchpadRoute> { r -> r.toRoute<TouchpadRoute>().let { TouchpadScreen(it.id, it.presenter) } }
        composable<CommandsRoute> { CommandsScreen(it.toRoute<CommandsRoute>().id) }
        composable<VolumeRoute> { VolumeScreen(it.toRoute<VolumeRoute>().id) }
    }
}

/** Screens a notification asked for, waiting for the app to show them. */
object OpenRequests {
    val pending = kotlinx.coroutines.flow.MutableStateFlow<DeviceRoute?>(null)
}

/**
 * Sideways, the navigation buttons and the camera cutout sit at the left or right edge: the screens keep clear of
 * them (the background still runs edge to edge).
 */
@Composable
private fun sideInsets(): androidx.compose.foundation.layout.WindowInsets =
    androidx.compose.foundation.layout.WindowInsets.navigationBars.union(androidx.compose.foundation.layout.WindowInsets.displayCutout)
        .only(androidx.compose.foundation.layout.WindowInsetsSides.Horizontal)
