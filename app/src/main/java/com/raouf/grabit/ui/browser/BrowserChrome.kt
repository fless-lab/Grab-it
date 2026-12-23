package com.raouf.grabit.ui.browser

import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.raouf.grabit.ui.theme.SourceFacebook
import com.raouf.grabit.ui.theme.SourceInstagram
import com.raouf.grabit.ui.theme.SourceTiktok
import com.raouf.grabit.ui.theme.SourceTwitter
import com.raouf.grabit.ui.theme.SourceYoutube
import org.json.JSONArray
import org.json.JSONException

private data class QuickLink(
    val name: String,
    val url: String,
    val color: Color,
    val domain: String,
) {
    val iconUrl get() = "https://www.google.com/s2/favicons?domain=$domain&sz=128"
}

private val DailymotionBlue = Color(0xFF0066DC)
private val VimeoCyan = Color(0xFF1AB7EA)
private val SoundCloudOrange = Color(0xFFFF5500)
private val RedditOrange = Color(0xFFFF4500)

private val quickLinks = listOf(
    QuickLink("YouTube", "https://m.youtube.com", SourceYoutube, "youtube.com"),
    QuickLink("Instagram", "https://www.instagram.com", SourceInstagram, "instagram.com"),
    QuickLink("TikTok", "https://www.tiktok.com", SourceTiktok, "tiktok.com"),
    QuickLink("Facebook", "https://m.facebook.com", SourceFacebook, "facebook.com"),
    QuickLink("Twitter", "https://x.com", SourceTwitter, "x.com"),
    QuickLink("Reddit", "https://www.reddit.com", RedditOrange, "reddit.com"),
    QuickLink("Dailymotion", "https://www.dailymotion.com", DailymotionBlue, "dailymotion.com"),
    QuickLink("Vimeo", "https://vimeo.com", VimeoCyan, "vimeo.com"),
    QuickLink("SoundCloud", "https://soundcloud.com", SoundCloudOrange, "soundcloud.com"),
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
    url: String,
    progress: Float?,
    canGoBack: Boolean,
    canGoForward: Boolean,
    desktop: Boolean,
    found: Int?,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onHome: () -> Unit,
    onEdit: () -> Unit,
    onGrab: () -> Unit,
    onDesktop: () -> Unit,
    onShare: () -> Unit,
    onClose: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val tint = MaterialTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
        Box(Modifier.fillMaxWidth().height(2.dp)) {
            if (progress != null) LinearProgressIndicator(
                progress = { progress }, modifier = Modifier.fillMaxWidth().height(2.dp),
                color = MaterialTheme.colorScheme.primary, trackColor = Color.Transparent,
            )
        }
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().height(52.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onBack) {
                Icon(if (canGoBack) Icons.AutoMirrored.Rounded.ArrowBack else Icons.Rounded.Home, if (canGoBack) "Back" else "Home", tint = tint)
            }
            Row(
                Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(19.dp)).background(MaterialTheme.colorScheme.surface)
                    .clickable(onClickLabel = "Change the address", onClick = onEdit).padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                if (url.startsWith("https://")) {
                    Icon(Icons.Rounded.Lock, "Secure", Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                }
                Text(shownHost(url), style = MaterialTheme.typography.bodyMedium, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(4.dp))
            if (found != null) GrabButton(found, onGrab)
            Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "Menu", tint = tint) }
                DropdownMenu(menu, { menu = false }) {
                    @Composable
                    fun entry(text: String, icon: ImageVector, enabled: Boolean = true, action: () -> Unit) = DropdownMenuItem(
                        text = { Text(text) }, leadingIcon = { Icon(icon, null) }, enabled = enabled,
                        onClick = { menu = false; action() },
                    )
                    entry("Forward", Icons.AutoMirrored.Rounded.ArrowForward, canGoForward, onForward)
                    entry(if (progress != null) "Stop" else "Reload", if (progress != null) Icons.Rounded.Close else Icons.Rounded.Refresh, true, onReload)
                    entry(if (desktop) "Mobile site" else "Desktop site", Icons.Rounded.DesktopWindows, true, onDesktop)
                    entry("Share", Icons.Rounded.Share, true, onShare)
                    entry("Home", Icons.Rounded.Home, true, onHome)
                    entry("Close the browser", Icons.Rounded.Close, true, onClose)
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
                .clickable(onClickLabel = "Download", role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Download, "Grab the video", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimary) }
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
                    "Search or type an address", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton({ if (text.text.isEmpty()) onDismiss() else text = TextFieldValue("") }) {
                Icon(Icons.Rounded.Close, "Clear", tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    "Found on this page", style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            item { MediaRow("Best version", "Let Grab'it look for every quality", onPage) }
            items(media) { item ->
                MediaRow(item.label, item.url.substringAfter("://").substringBefore('?'), { onMedia(item) })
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
        Text("This page didn't open", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(4.dp))
        Text(
            "Check the address and your connection.", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        TextButton(onClick = onRetry) { Text("Retry") }
    }
}

// ---- Home page with quick links ----

@Composable
internal fun QuickLinksPage(
    onClose: () -> Unit,
    onSearch: () -> Unit,
    onQuickLinkClick: (String) -> Unit,
    staySignedIn: Boolean,
    onStaySignedIn: (Boolean) -> Unit,
    onClearData: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Spacer(Modifier.height(24.dp))

        Text(
            "Grab'it Browser",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Ads blocked",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
                .padding(horizontal = 12.dp, vertical = 4.dp),
        )

        Spacer(Modifier.height(24.dp))
        Row(
            Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp))
                .background(MaterialTheme.colorScheme.surface).clickable(onClick = onSearch).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Text("Search or type an address", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(28.dp))

        Text(
            "Quick access",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, bottom = 12.dp),
        )

        LazyVerticalGrid(
            modifier = Modifier.weight(1f),
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(quickLinks) { link ->
                QuickLinkItem(
                    name = link.name,
                    color = link.color,
                    iconUrl = link.iconUrl,
                    onClick = { onQuickLinkClick(link.url) },
                )
            }
        }

        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .toggleable(staySignedIn, role = Role.Switch, onValueChange = onStaySignedIn).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Stay signed in to sites", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
                Text(
                    if (staySignedIn) "Your history is never kept." else "Everything is erased when you close the browser.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(staySignedIn, onCheckedChange = null)
        }
        var confirm by remember { mutableStateOf(false) }
        TextButton(onClick = { confirm = true }) {
            Text("Sign out everywhere now", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(12.dp))
        if (confirm) {
            AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text("Clear browsing data?") },
                text = { Text("You'll be signed out of every site opened in this browser. Your downloads stay.") },
                confirmButton = { TextButton({ confirm = false; onClearData() }) { Text("Clear") } },
                dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
            )
        }
    }
}

@Composable
private fun QuickLinkItem(
    name: String,
    color: Color,
    iconUrl: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = 0.1f)),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = iconUrl,
                contentDescription = name,
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = name,
            style = TextStyle(fontSize = 11.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
