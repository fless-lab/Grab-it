package com.raouf.grabit.ui.search

import com.raouf.grabit.Words
import androidx.annotation.StringRes
import com.raouf.grabit.str
import com.raouf.grabit.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.raouf.grabit.domain.model.SearchResult
import com.raouf.grabit.domain.model.SearchSite
import com.raouf.grabit.domain.model.linkIn
import java.util.Locale

@Composable
fun SearchScreen(onBack: () -> Unit, onOpen: (url: String) -> Unit, viewModel: SearchViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var words by rememberSaveable { mutableStateOf(state.words) }
    val focus = LocalFocusManager.current
    val list = rememberLazyListState()
    val nearEnd by remember { derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.layoutInfo.totalItemsCount - 4 } }
    LaunchedEffect(nearEnd, state.results?.size) { if (nearEnd && state.results?.isNotEmpty() == true) viewModel.more() }
    LaunchedEffect(state.words, state.site) { list.scrollToItem(0) }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, str(R.string.back), tint = MaterialTheme.colorScheme.onBackground) }
            Row(
                Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surface)
                    .padding(start = 18.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    words, { words = it }, Modifier.weight(1f), singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        focus.clearFocus()
                        linkIn(words)?.let(onOpen) ?: viewModel.search(words)
                    }),
                )
                if (words.isNotEmpty()) IconButton({ words = "" }) {
                    Icon(Icons.Rounded.Close, str(R.string.clear), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SearchSite.entries.forEach { site -> FilterChip(state.site == site, { viewModel.setSite(site) }, { Text(site.label) }, colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primary, selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
            )) }
        }
        val results = state.results
        when {
            results == null && state.error == null -> Placeholders()
            results.isNullOrEmpty() -> Message(state.error ?: str(R.string.nothing_found_for_x, state.words), state.error?.let { viewModel::retry })
            else -> LazyColumn(state = list, contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
                items(results, key = { it.url }) { Result(it, if (state.site == SearchSite.SOUNDCLOUD) R.string.plays else R.string.views) { focus.clearFocus(); onOpen(it.url) } }
                item {
                    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), contentAlignment = Alignment.Center) {
                        if (state.loading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        else if (state.error != null) TextButton(viewModel::retry) { Text(str(R.string.load_more)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Result(result: SearchResult, @StringRes counted: Int, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Box(Modifier.size(144.dp, 81.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            AsyncImage(result.thumbnail, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            val badge = if (result.live) str(R.string.live) else result.duration?.let(::clock)
            if (badge != null) Text(
                badge, style = MaterialTheme.typography.labelSmall, color = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp)
                    .background(if (result.live) Color(0xFFD32F2F) else Color.Black.copy(alpha = .78f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(result.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            result.author?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            result.views?.let { Text(str(counted, shortCount(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun Placeholders() = Column {
    val tone = MaterialTheme.colorScheme.surface
    repeat(7) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Box(Modifier.size(144.dp, 81.dp).background(tone, RoundedCornerShape(10.dp)))
            Spacer(Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth().height(14.dp).background(tone, RoundedCornerShape(4.dp)))
                Box(Modifier.fillMaxWidth(.6f).height(14.dp).background(tone, RoundedCornerShape(4.dp)))
                Box(Modifier.fillMaxWidth(.35f).height(10.dp).background(tone, RoundedCornerShape(4.dp)))
            }
        }
    }
}

@Composable
private fun Message(text: String, onRetry: (() -> Unit)?) = Column(
    Modifier.fillMaxSize().padding(48.dp), Arrangement.Center, Alignment.CenterHorizontally,
) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    if (onRetry != null) TextButton(onRetry) { Text(str(R.string.retry)) }
}

internal fun clock(seconds: Long): String {
    val rest = String.format(Locale.ROOT, "%02d", seconds % 60)
    return if (seconds < 3600) "${seconds / 60}:$rest" else String.format(Locale.ROOT, "%d:%02d:%s", seconds / 3600, seconds / 60 % 60, rest)
}

internal fun shortCount(n: Long): String = when {
    n < 1_000 -> "$n"
    n < 1_000_000 -> str(R.string.thousands, "${n / 1_000}")
    n < 10_000_000 -> str(R.string.millions, "%.1f".format(Words.locale, n / 100_000 / 10.0))
    n < 1_000_000_000 -> str(R.string.millions, "${n / 1_000_000}")
    else -> str(R.string.billions, "%.1f".format(Words.locale, n / 100_000_000 / 10.0))
}
