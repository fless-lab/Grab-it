package com.raouf.grabit.ui.browser

import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Star
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import com.raouf.grabit.str
import com.raouf.grabit.R
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import org.json.JSONArray
import org.json.JSONException

private class QuickLink(val name: String, val url: String, domain: String) {
    val iconUrl = "https://www.google.com/s2/favicons?domain=$domain&sz=128"
}

private val quickLinks = listOf(
    QuickLink("YouTube", "https://m.youtube.com", "youtube.com"),
    QuickLink("Instagram", "https://www.instagram.com", "instagram.com"),
    QuickLink("TikTok", "https://www.tiktok.com", "tiktok.com"),
    QuickLink("Facebook", "https://m.facebook.com", "facebook.com"),
    QuickLink("X", "https://x.com", "x.com"),
    QuickLink("Reddit", "https://www.reddit.com", "reddit.com"),
    QuickLink("LinkedIn", "https://www.linkedin.com", "linkedin.com"),
    QuickLink("Dailymotion", "https://www.dailymotion.com", "dailymotion.com"),
    QuickLink("Vimeo", "https://vimeo.com", "vimeo.com"),
    QuickLink("SoundCloud", "https://soundcloud.com", "soundcloud.com"),
    QuickLink("Twitch", "https://m.twitch.tv", "twitch.tv"),
    QuickLink("Pinterest", "https://www.pinterest.com", "pinterest.com"),
)

private val videoUrlPatterns = listOf(
    Regex("youtube\\.com/watch\\?v="),
    Regex("youtu\\.be/[\\w-]+"),
    Regex("youtube\\.com/shorts/[\\w-]+"),
    Regex("instagram\\.com/(p|reel|tv)/"),
    Regex("tiktok\\.com/.+/video/"),
    Regex("facebook\\.com/.+/videos/"),
    Regex("fb\\.watch/"),
    Regex("twitter\\.com/.+/status/"),
    Regex("x\\.com/.+/status/"),
    Regex("linkedin\\.com/.+/(posts|pulse)/"),
    Regex("dailymotion\\.com/video/"),
    Regex("vimeo\\.com/\\d+"),
    Regex("twitch\\.tv/videos/"),
    Regex("reddit\\.com/.+/comments/"),
    Regex("soundcloud\\.com/.+/.+"),
)

internal fun isVideoPage(url: String): Boolean =
    videoUrlPatterns.any { it.containsMatchIn(url) }

/** The site's name without decoration: what matters to know where you are. */
internal fun shownHost(url: String): String =
    url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':').removePrefix("www.").removePrefix("m.")

/** The only bar over a site: slim, at thumb's reach. */
@Composable
internal fun BrowserBar(
    tab: BrowserTab,
    tabCount: Int,
    found: Int?,
    onTabs: () -> Unit,
    onNewTab: () -> Unit,
    onEdit: () -> Unit,
    onGrab: () -> Unit,
    onDesktop: () -> Unit,
    onShare: () -> Unit,
    onClose: () -> Unit,
    favorite: Boolean,
    onFavorite: () -> Unit,
    onDownloads: () -> Unit,
    blocksAds: Boolean,
    onBlocksAds: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val ink = MaterialTheme.colorScheme.onSurface
    val progress = tab.progress
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
        Box(Modifier.fillMaxWidth().height(2.dp)) {
            if (progress != null) LinearProgressIndicator(
                progress = { progress }, modifier = Modifier.fillMaxWidth().height(2.dp),
                color = MaterialTheme.colorScheme.primary, trackColor = Color.Transparent,
            )
        }
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().height(54.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(tab::back) {
                Icon(if (tab.canGoBack) Icons.AutoMirrored.Rounded.ArrowBack else Icons.Rounded.Home, if (tab.canGoBack) str(R.string.back) else str(R.string.home), tint = ink)
            }
            Row(
                Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface)
                    .clickable(onClickLabel = str(R.string.change_the_address), onClick = onEdit).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (tab.url.startsWith("https://")) {
                    Icon(Icons.Rounded.Lock, str(R.string.secure), Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                }
                Text(shownHost(tab.url), style = MaterialTheme.typography.bodyMedium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(6.dp))
            if (found != null) GrabButton(found, onGrab)
            TabsButton(tabCount, onTabs)
            Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, str(R.string.menu), tint = ink) }
                DropdownMenu(menu, { menu = false }) {
                    @Composable
                    fun entry(text: String, icon: ImageVector, enabled: Boolean = true, action: () -> Unit) = DropdownMenuItem(
                        text = { Text(text) }, leadingIcon = { Icon(icon, null) }, enabled = enabled,
                        onClick = { menu = false; action() },
                    )
                    entry(str(R.string.my_downloads), Icons.Rounded.VideoLibrary, action = onDownloads)
                    entry(str(R.string.new_tab), Icons.Rounded.Add, action = onNewTab)
                    entry(str(R.string.forward), Icons.AutoMirrored.Rounded.ArrowForward, tab.canGoForward) { tab.web?.goForward() }
                    if (progress != null) entry(str(R.string.stop), Icons.Rounded.Close) { tab.web?.stopLoading() }
                    else entry(str(R.string.reload), Icons.Rounded.Refresh) { tab.web?.reload() }
                    entry(if (tab.desktop) str(R.string.mobile_site) else str(R.string.desktop_site), Icons.Rounded.DesktopWindows, action = onDesktop)
                    entry(
                        str(if (favorite) R.string.remove_from_favorites else R.string.add_to_favorites),
                        if (favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline, action = onFavorite,
                    )
                    entry(
                        str(if (blocksAds) R.string.allow_ads_on_this_site else R.string.block_ads_on_this_site),
                        Icons.Rounded.Shield, action = onBlocksAds,
                    )
                    entry(str(R.string.share), Icons.Rounded.Share, action = onShare)
                    entry(str(R.string.home), Icons.Rounded.Home) { tab.home = true }
                    entry(str(R.string.close_the_browser), Icons.Rounded.Close, action = onClose)
                }
            }
        }
    }
}

@Composable
internal fun GrabButton(found: Int, onClick: () -> Unit) {
    BadgedBox(badge = { if (found > 1) Badge { Text("$found") } }) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)
                .clickable(onClickLabel = str(R.string.download), role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Download, str(R.string.grab_the_video), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimary) }
    }
}

/** Covers the site while an address is typed. */
@Composable
internal fun AddressEditor(initial: String, onGo: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BackHandler(onBack = onDismiss)
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }, onClick = onDismiss),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp).height(52.dp).clip(RoundedCornerShape(26.dp))
                .background(MaterialTheme.colorScheme.surface).padding(start = 18.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                BasicTextField(
                    text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { if (text.text.isNotBlank()) onGo(text.text.trim()) }),
                )
                if (text.text.isEmpty()) Text(
                    str(R.string.search_or_type_an_address), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton({ if (text.text.isEmpty()) onDismiss() else text = TextFieldValue("") }) {
                Icon(Icons.Rounded.Close, str(R.string.clear), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

internal const val MAX_MEDIA = 20

internal fun parseList(json: String?): List<String> = try {
    val array = JSONArray(json.orEmpty())
    List(array.length()) { array.getString(it) }
} catch (_: JSONException) {
    emptyList()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaSheet(media: List<FoundMedia>, onDismiss: () -> Unit, onPage: () -> Unit, onMedia: (FoundMedia) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding(), contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                Text(
                    str(R.string.found_on_this_page), style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            item { MediaRow(str(R.string.best_version), str(R.string.let_grabit_look_for_every_quality), onPage) }
            items(media) { item ->
                MediaRow(nameOf(item), item.url.substringAfter("://").substringBefore('?'), { onMedia(item) })
            }
        }
    }
}

@Composable
private fun MediaRow(title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Download, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(
                detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun PageFailed(onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Text(str(R.string.this_page_didnt_open), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(4.dp))
        Text(
            str(R.string.check_the_address_and_your_connection), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        TextButton(onClick = onRetry) { Text(str(R.string.retry)) }
    }
}

/** A new tab: where to go, and what the browser keeps. */
@Composable
internal fun QuickLinksPage(
    tabCount: Int,
    onTabs: () -> Unit,
    onSearch: () -> Unit,
    onOpen: (String) -> Unit,
    favorites: List<Favorite>,
    onRemoveFavorite: (Favorite) -> Unit,
    staySignedIn: Boolean,
    onStaySignedIn: (Boolean) -> Unit,
    onClearData: () -> Unit,
    /** The site of the page this tab was on, to go back to it. */
    left: String?,
    onReturn: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var confirm by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Favorite?>(null) }
    LazyVerticalGrid(
        GridCells.Adaptive(96.dp), Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(16.dp, 14.dp, 16.dp, 32.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(str(R.string.browser), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineLarge, color = colors.onBackground)
                TabsButton(tabCount, onTabs)
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                Modifier.padding(top = 8.dp, bottom = 16.dp).fillMaxWidth().height(60.dp).clip(RoundedCornerShape(18.dp)).background(colors.surface)
                    .clickable(role = Role.Button, onClick = onSearch).padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
                Text(str(R.string.search_or_type_an_address), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
            }
        }
        if (left != null) item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(colors.secondaryContainer)
                    .clickable(role = Role.Button, onClick = onReturn).padding(18.dp, 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, Modifier.size(20.dp), tint = colors.onSecondaryContainer)
                Text(
                    str(R.string.back_to_x, left), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium,
                    color = colors.onSecondaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (favorites.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { Heading(str(R.string.favorites)) }
            items(favorites, key = { it.url }) { kept ->
                SiteItem(kept.name, kept.iconUrl, onLongClick = { removing = kept }) { onOpen(kept.url) }
            }
            item(span = { GridItemSpan(maxLineSpan) }) { Heading(str(R.string.sites)) }
        }
        items(quickLinks) { link -> SiteItem(link.name, link.iconUrl) { onOpen(link.url) } }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(top = 24.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(colors.surface)) {
                Row(
                    Modifier.fillMaxWidth().toggleable(staySignedIn, role = Role.Switch, onValueChange = onStaySignedIn).padding(16.dp, 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(str(R.string.stay_signed_in_to_sites), style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                        Text(
                            if (staySignedIn) str(R.string.sites_remember_you_your_history_is) else str(R.string.sites_forget_you_when_you_close),
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        )
                    }
                    Switch(staySignedIn, onCheckedChange = null)
                }
                Text(
                    str(R.string.sign_out_of_every_site_now), Modifier.fillMaxWidth().clickable(role = Role.Button) { confirm = true }.padding(16.dp),
                    style = MaterialTheme.typography.titleMedium, color = colors.onSurface,
                )
            }
        }
    }
    removing?.let { kept ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(str(R.string.remove_from_favorites)) },
            text = { Text(kept.name) },
            confirmButton = { TextButton({ removing = null; onRemoveFavorite(kept) }) { Text(str(R.string.remove)) } },
            dismissButton = { TextButton({ removing = null }) { Text(str(R.string.cancel)) } },
        )
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(str(R.string.sign_out_of_every_site)) },
        text = { Text(str(R.string.everything_sites_saved_in_this_browser)) },
        confirmButton = { TextButton({ confirm = false; onClearData() }) { Text(str(R.string.sign_out)) } },
        dismissButton = { TextButton({ confirm = false }) { Text(str(R.string.cancel)) } },
    )
}

@Composable
private fun Heading(text: String) = Text(
    text, Modifier.padding(top = 8.dp, start = 4.dp).semantics { heading() },
    style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SiteItem(name: String, iconUrl: String, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) = Column(
    Modifier.clip(RoundedCornerShape(16.dp)).combinedClickable(
        role = Role.Button, onClick = onClick, onLongClick = onLongClick,
        onLongClickLabel = onLongClick?.let { str(R.string.remove_from_favorites) },
    ).padding(vertical = 10.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
        // Without a network the first letter stands in for the picture
        Text(name.take(1).uppercase(), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SubcomposeAsyncImage(iconUrl, null, Modifier.fillMaxSize(), success = {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
                Image(it.painter, null, Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)))
            }
        })
    }
    Text(
        name, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onBackground,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

private fun nameOf(media: FoundMedia): String = when (media.kind) {
    FoundMedia.Kind.STREAM -> str(R.string.media_stream)
    FoundMedia.Kind.VIDEO -> if (media.type.isEmpty()) str(R.string.video) else str(R.string.media_video, media.type)
    FoundMedia.Kind.AUDIO -> str(R.string.media_audio, media.type)
}
