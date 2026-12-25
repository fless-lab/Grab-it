package com.raouf.grabit.ui.browser

import com.raouf.grabit.plural
import com.raouf.grabit.str
import com.raouf.grabit.R
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** How many tabs are open; opens the overview. */
@Composable
internal fun TabsButton(count: Int, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    IconButton(onClick, Modifier.semantics { contentDescription = plural(R.plurals.tabs_open, count) }) {
        Box(Modifier.size(22.dp).border(2.dp, ink, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
            Text(if (count > 99) "∞" else "$count", style = MaterialTheme.typography.labelSmall, color = ink, maxLines = 1)
        }
    }
}

@Composable
internal fun TabsOverview(
    tabs: List<BrowserTab>, current: BrowserTab,
    onShow: (BrowserTab) -> Unit, onClose: (BrowserTab) -> Unit, onNew: () -> Unit, onCloseAll: () -> Unit, onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp, 8.dp, 8.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onDismiss) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, str(R.string.back), tint = MaterialTheme.colorScheme.onBackground) }
            Text(
                str(R.string.tabs), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground,
            )
            TextButton(onCloseAll) { Text(str(R.string.close_all)) }
        }
        LazyVerticalGrid(
            GridCells.Adaptive(150.dp), Modifier.weight(1f), rememberLazyGridState(tabs.indexOf(current).coerceAtLeast(0)),
            contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(tabs, key = { it.id }) { tab -> TabCard(tab, tab === current, Modifier.animateItem(), { onShow(tab) }) { onClose(tab) } }
        }
        Button(onNew, Modifier.fillMaxWidth().padding(16.dp, 8.dp).height(52.dp), shape = RoundedCornerShape(14.dp)) {
            Icon(Icons.Rounded.Add, null)
            Text(str(R.string.new_tab), Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
private fun TabCard(tab: BrowserTab, here: Boolean, modifier: Modifier, onClick: () -> Unit, onClose: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val colors = MaterialTheme.colorScheme
    val name = if (tab.home) str(R.string.new_tab) else tab.title.ifBlank { shownHost(tab.url) }
    Column(modifier) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.8f).clip(shape).background(colors.surface)
                .then(if (here) Modifier.border(2.dp, colors.primary, shape) else Modifier)
                .semantics { selected = here; contentDescription = name }.clickable(role = Role.Tab, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            val picture = tab.picture.takeIf { !tab.home }
            if (picture != null) Image(picture, null, Modifier.fillMaxSize(), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop)
            else Icon(Icons.Rounded.Explore, null, Modifier.size(40.dp), tint = colors.outline)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                name, Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).clearAndSetSemantics {}
                    .padding(horizontal = 4.dp, vertical = 12.dp),
                style = MaterialTheme.typography.titleSmall, color = colors.onBackground,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClose) { Icon(Icons.Rounded.Close, str(R.string.close_x, name), Modifier.size(20.dp), tint = colors.onSurfaceVariant) }
        }
    }
}

/** What can be done with a link held under the finger. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LinkSheet(
    address: String, onDismiss: () -> Unit, onNewTab: () -> Unit, onDownload: () -> Unit, onCopy: () -> Unit, onShare: () -> Unit,
) {
    ModalBottomSheet(onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text(
                address.substringAfter("://"), Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            LinkAction(Icons.Rounded.Tab, str(R.string.open_in_a_new_tab), onNewTab)
            LinkAction(Icons.Rounded.Download, str(R.string.download_the_video), onDownload)
            LinkAction(Icons.Rounded.ContentCopy, str(R.string.copy_the_link), onCopy)
            LinkAction(Icons.Rounded.Share, str(R.string.share), onShare)
        }
    }
}

@Composable
private fun LinkAction(icon: ImageVector, label: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
}
