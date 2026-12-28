package com.raouf.grabit.ui.navigation

import android.widget.Toast
import android.content.Context
import com.raouf.grabit.ui.torrent.TorrentScreen
import com.raouf.grabit.engine.torrent.isTorrentLink
import com.raouf.grabit.str
import com.raouf.grabit.R
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.compose.ui.platform.LocalContext
import com.raouf.grabit.domain.model.isPlaylistUrl
import com.raouf.grabit.ui.browser.BrowserScreen
import com.raouf.grabit.ui.home.HomeScreen
import com.raouf.grabit.ui.lists.ListDetailScreen
import com.raouf.grabit.ui.lists.ListsScreen
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.ui.Modifier
import androidx.navigation.compose.currentBackStackEntryAsState
import com.raouf.grabit.ui.onboarding.OnboardingScreen
import com.raouf.grabit.ui.player.PlayerActivity
import com.raouf.grabit.ui.playlist.PlaylistDetailScreen
import com.raouf.grabit.ui.playlist.PlaylistScreen
import com.raouf.grabit.ui.preview.PreviewScreen
import com.raouf.grabit.ui.search.SearchScreen
import com.raouf.grabit.ui.settings.SettingsScreen

object Routes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val PREVIEW = "preview/{url}?referer={referer}&title={title}"
    const val PLAYLIST = "playlist/{url}?sound={sound}"
    const val PLAYLIST_DETAIL = "playlist_detail/{playlistId}"
    const val TORRENT = "torrent/{url}"
    const val BROWSER = "browser?url={url}"
    const val SEARCH = "search/{words}"
    const val LIST = "list/{listId}"
    const val LISTS = "lists"
    const val SETTINGS = "settings"
    const val SAFE_ZONE = "safe_zone"

    fun preview(url: String): String =
        "preview/${Uri.encode(url)}"

    /** A media address found on a page, which is needed to fetch and to name it. */
    fun media(url: String, page: String, title: String): String =
        "${preview(url)}?referer=${Uri.encode(page)}&title=${Uri.encode(title)}"

    fun browser(url: String? = null): String =
        if (url == null) "browser" else "browser?url=${Uri.encode(url)}"

    fun search(words: String): String = "search/${Uri.encode(words)}"

    fun playlist(url: String, sound: Boolean = false): String =
        "playlist/${Uri.encode(url)}?sound=$sound"

    fun playlistDetail(playlistId: String): String =
        "playlist_detail/${Uri.encode(playlistId)}"

    /** Route to the right screen based on URL type */
    fun forUrl(url: String, sound: Boolean = false): String = when {
        isTorrentLink(url) -> torrent(url)
        isPlaylistUrl(url) -> playlist(url, sound)
        else -> preview(url)
    }

    fun torrent(url: String): String = "torrent/${Uri.encode(url)}"
}

@Composable
fun GrabitNavGraph(
    navController: NavHostController,
    sharedUrl: String?,
    sharedSound: Boolean = false,
    onSharedUrlConsumed: () -> Unit = {},
    clipboardUrl: String? = null,
    onDismissClipboard: () -> Unit = {},
    startDestination: String,
    onOnboardingComplete: (folderUri: String?) -> Unit,
    banner: @Composable () -> Unit = {},
) {
    // Handle shared URL at graph level (works from any screen)
    LaunchedEffect(sharedUrl) {
        if (!sharedUrl.isNullOrBlank()) {
            navController.navigate(Routes.forUrl(sharedUrl, sharedSound))
            onSharedUrlConsumed()
        }
    }

    val context = LocalContext.current
    var browserHome by remember { mutableStateOf(true) }
    val current = navController.currentBackStackEntryAsState().value?.destination?.route
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        bottomBar = { MainBar(current, browserHome, navController, banner) },
    ) { inner ->
    NavHost(
        navController = navController,
        startDestination = startDestination,
        modifier = Modifier.padding(inner).consumeWindowInsets(inner),
        enterTransition = { fadeIn(tween(SCREEN_FADE_MS)) },
        exitTransition = { fadeOut(tween(SCREEN_FADE_MS)) },
    ) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(
                onFolderSelected = { uri ->
                    onOnboardingComplete(uri)
                    navController.navigate(Routes.HOME) {
                        popUpTo(Routes.ONBOARDING) { inclusive = true }
                    }
                },
                onSkip = {
                    onOnboardingComplete(null)
                    navController.navigate(Routes.HOME) {
                        popUpTo(Routes.ONBOARDING) { inclusive = true }
                    }
                },
            )
        }

        composable(Routes.HOME) {
            val context = LocalContext.current
            HomeScreen(
                onNavigateToPreview = { url ->
                    navController.navigate(Routes.forUrl(url))
                },
                onSearch = { navController.navigate(Routes.search(it)) },
                onNavigateToBrowser = {
                    navController.navigate(Routes.browser())
                },
                onNavigateToSafeZone = {
                    val activity = context as? androidx.fragment.app.FragmentActivity
                    if (activity != null && com.raouf.grabit.data.security.BiometricHelper.isAvailable(activity)) {
                        com.raouf.grabit.data.security.BiometricHelper.authenticate(
                            activity = activity,
                            title = str(R.string.safe_zone),
                            subtitle = str(R.string.verify_to_access_hidden_downloads),
                            onSuccess = { navController.navigate(Routes.SAFE_ZONE) },
                        )
                    } else {
                        navController.navigate(Routes.SAFE_ZONE)
                    }
                },
                onPlay = { PlayerActivity.play(context, it) },
                onWatch = { PlayerActivity.watchNow(context, it) },
                onNavigateToPlaylistDetail = { playlistId ->
                    navController.navigate(Routes.playlistDetail(playlistId))
                },
                clipboardUrl = clipboardUrl,
                onDismissClipboard = onDismissClipboard,
            )
        }

        composable(
            route = Routes.PREVIEW,
            arguments = listOf(
                navArgument("url") { type = NavType.StringType },
                navArgument("referer") { type = NavType.StringType; nullable = true },
                navArgument("title") { type = NavType.StringType; nullable = true },
            ),
        ) {
            PreviewScreen(
                onOpenInBrowser = { url -> navController.navigate(Routes.browser(url)) },
                onOpenTorrent = { url -> navController.navigate(Routes.torrent(url)) { popUpTo(Routes.PREVIEW) { inclusive = true } } },
                onOpenList = { url -> navController.navigate(Routes.playlist(url)) },
                onBack = { navController.popBackStack() },
                onDownloadStarted = { afterDownload(navController, context) },
            )
        }

        composable(Routes.TORRENT, arguments = listOf(navArgument("url") { type = NavType.StringType })) {
            TorrentScreen(
                onBack = { navController.popBackStack() },
                onDownloadStarted = { afterDownload(navController, context) },
            )
        }

        composable(
            route = Routes.PLAYLIST,
            arguments = listOf(
                navArgument("url") { type = NavType.StringType },
                navArgument("sound") { type = NavType.BoolType; defaultValue = false },
            ),
        ) {
            PlaylistScreen(
                onBack = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.PLAYLIST_DETAIL,
            arguments = listOf(navArgument("playlistId") { type = NavType.StringType }),
        ) {
            val context = LocalContext.current
            PlaylistDetailScreen(
                onBack = { navController.popBackStack() },
                onPlay = { PlayerActivity.play(context, it) },
                onWatch = { PlayerActivity.watchNow(context, it) },
            )
        }

        composable(
            route = Routes.BROWSER,
            arguments = listOf(navArgument("url") { type = NavType.StringType; nullable = true }),
        ) { entry ->
            BrowserScreen(
                initialUrl = entry.arguments?.getString("url"),
                onDownloadMedia = { media, page, title -> navController.navigate(if (isTorrentLink(media)) Routes.torrent(media) else Routes.media(media, page, title)) },
                onBack = { navController.popBackStack() },
                onHome = { browserHome = it },
                onDownloads = { navController.popBackStack(Routes.HOME, inclusive = false) },
                onDownloadUrl = { url ->
                    navController.navigate(Routes.forUrl(url))
                },
            )
        }

        composable(Routes.SEARCH, arguments = listOf(navArgument("words") { type = NavType.StringType })) {
            SearchScreen(onBack = { navController.popBackStack() }, onOpen = { navController.navigate(Routes.forUrl(it)) })
        }

        composable(Routes.LIST, arguments = listOf(navArgument("listId") { type = NavType.LongType })) {
            val context = LocalContext.current
            ListDetailScreen(onBack = { navController.popBackStack() }, onPlay = { file, list, shuffle -> PlayerActivity.play(context, file, list, shuffle) })
        }

        composable(Routes.SETTINGS) {
            SettingsScreen()
        }

        composable(Routes.LISTS) { ListsScreen(onOpen = { navController.navigate("list/$it") }) }

        composable(Routes.SAFE_ZONE) {
            val context = LocalContext.current
            com.raouf.grabit.ui.safezone.SafeZoneScreen(
                onBack = { navController.popBackStack() },
                onDownloadClick = { download ->
                    if (download.filePath != null) PlayerActivity.play(context, download)
                },
            )
        }
    }
    }
}

private const val SCREEN_FADE_MS = 160

/** Someone who was on a site goes back to it; otherwise the list of downloads is where to look next. */
private fun afterDownload(navController: NavHostController, context: Context) {
    if (navController.previousBackStackEntry?.destination?.route == Routes.BROWSER) {
        navController.popBackStack()
        Toast.makeText(context, str(R.string.added_to_your_downloads), Toast.LENGTH_SHORT).show()
    } else navController.navigate(Routes.HOME) { popUpTo(Routes.HOME) { inclusive = true } }
}
