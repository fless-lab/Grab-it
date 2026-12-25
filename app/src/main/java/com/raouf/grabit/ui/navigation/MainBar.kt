package com.raouf.grabit.ui.navigation

import com.raouf.grabit.str
import androidx.annotation.StringRes
import com.raouf.grabit.R
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController

private enum class MainPlace(val route: String, @StringRes val label: Int, val icon: ImageVector, val selected: ImageVector) {
    DOWNLOADS(Routes.HOME, R.string.files_tab, Icons.Outlined.VideoLibrary, Icons.Rounded.VideoLibrary),
    BROWSER(Routes.BROWSER, R.string.browser, Icons.Outlined.Explore, Icons.Rounded.Explore),
    LISTS(Routes.LISTS, R.string.lists, Icons.AutoMirrored.Outlined.PlaylistPlay, Icons.AutoMirrored.Rounded.PlaylistPlay),
    SETTINGS(Routes.SETTINGS, R.string.settings, Icons.Outlined.Settings, Icons.Rounded.Settings),
}

/** Over a site, the browser takes the whole screen and has its own bar. */
private val withBar = setOf(Routes.HOME, Routes.LISTS, Routes.SETTINGS)

@Composable
fun MainBar(current: String?, browserHome: Boolean, navController: NavHostController, banner: @Composable () -> Unit) {
    val shown = current in withBar || current == Routes.BROWSER && browserHome
    Column(if (shown) Modifier else Modifier.navigationBarsPadding()) {
        banner()
        if (shown) NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
            MainPlace.entries.forEach { place ->
                val here = place.route == current
                NavigationBarItem(
                    selected = here,
                    onClick = {
                        when {
                            here -> Unit
                            place == MainPlace.BROWSER -> navController.navigate(Routes.browser()) {
                                popUpTo(Routes.HOME) { saveState = true }
                                launchSingleTop = true
                            }
                            else -> navController.navigate(place.route) {
                                popUpTo(Routes.HOME) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    },
                    icon = { Icon(if (here) place.selected else place.icon, null) },
                    label = { Text(str(place.label), style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                        indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }
        }
    }
}
