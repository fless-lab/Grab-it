package com.raouf.grabit.ui.preview

import com.raouf.grabit.ui.components.icon
import com.raouf.grabit.engine.Formats
import com.raouf.grabit.domain.model.FileKind
import com.raouf.grabit.ui.qualityName
import com.raouf.grabit.plural
import com.raouf.grabit.str
import com.raouf.grabit.R
import com.raouf.grabit.ui.formatBytes
import com.raouf.grabit.ui.components.ChoiceChip
import com.raouf.grabit.domain.model.siteNameOf
import com.raouf.grabit.domain.model.VideoSource
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import com.raouf.grabit.domain.model.VideoFormat
import com.raouf.grabit.ui.player.PlayerActivity

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PreviewScreen(
    onBack: () -> Unit,
    onDownloadStarted: () -> Unit = onBack,
    onOpenInBrowser: (String) -> Unit = {},
    onOpenList: (String) -> Unit = {},
    onOpenTorrent: (String) -> Unit = {},
    viewModel: PreviewViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        TopAppBar(
            title = { Text(str(R.string.download), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, str(R.string.back))
                }
            },
            actions = {
                if (state.info != null && !state.isLoading) {
                    IconButton(onClick = { viewModel.refresh() }) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = str(R.string.refresh),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background,
            ),
        )

        when {
            state.isLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(32.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            str(R.string.looking_at_the_page),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            state.error != null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Rounded.Error,
                            null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(40.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            state.error!!,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 32.dp),
                        )
                        Spacer(Modifier.height(16.dp))
                        TextButton(onClick = { viewModel.retry() }) {
                            Text(str(R.string.retry), color = MaterialTheme.colorScheme.primary)
                        }
                        if (state.canOpenInBrowser) {
                            TextButton(onClick = { onOpenInBrowser(viewModel.url) }) {
                                Text(str(R.string.open_in_the_browser), color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        if (state.canQueueForLater) {
                            TextButton(onClick = { viewModel.queueForLater() }) {
                                Text(str(R.string.download_when_im_back_online), color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }

            state.downloadStarted -> {
                // Auto-navigate to home when download starts
                LaunchedEffect(Unit) {
                    kotlinx.coroutines.delay(600)
                    onDownloadStarted()
                }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            str(R.string.added_to_your_downloads),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                }
            }

            state.info != null -> {
                val info = state.info!!
                // Its address didn't say so
                if (info.formats.firstOrNull()?.let { it.formatId == Formats.FILE && it.ext == "torrent" } == true) {
                    LaunchedEffect(Unit) { onOpenTorrent(info.url) }
                    return@Column
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                ) {
                    // Thumbnail
                    if (info.thumbnail != null) {
                        AsyncImage(
                            model = info.thumbnail,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        )
                        Spacer(Modifier.height(16.dp))
                    }

                    val fileKind = info.formats.firstOrNull()?.takeIf { it.formatId == Formats.FILE }?.let { FileKind.of(it.ext) }
                    val other = fileKind?.takeIf { !it.isMedia }
                    if (other != null) {
                        Box(
                            Modifier.padding(top = 8.dp).size(72.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center,
                        ) { Icon(other.icon, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary) }
                        Spacer(Modifier.height(16.dp))
                    }

                    // Title
                    Text(
                        text = info.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )

                    // Meta line
                    Spacer(Modifier.height(4.dp))
                    val meta = if (other != null) with(info.formats.first()) {
                        listOfNotNull(siteNameOf(info.url), quality.ifEmpty { null }, filesize?.let(::formatBytes)).joinToString(", ")
                    } else buildString {
                        append(if (info.source == VideoSource.OTHER) siteNameOf(info.url) else info.source.displayName)
                        if (info.uploader != null) append(", ${info.uploader}")
                        if (info.duration != null) {
                            val m = info.duration / 60
                            val s = info.duration % 60
                            append(", ${m}:${s.toString().padStart(2, '0')}")
                        }
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    info.listUrl?.let { list ->
                        TextButton({ onOpenList(list) }, contentPadding = PaddingValues(vertical = 8.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null, Modifier.size(20.dp))
                            Text(str(R.string.see_the_whole_list), Modifier.padding(start = 8.dp))
                        }
                    }
                    Spacer(Modifier.height(if (info.listUrl == null) 24.dp else 12.dp))

                    // Video formats
                    val videoFormats = info.formats.filter { !it.isAudioOnly && other == null }
                    val audioFormats = info.formats.filter { it.isAudioOnly }

                    if (videoFormats.isNotEmpty()) {
                        Text(
                            text = str(R.string.video),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            videoFormats.forEach { format ->
                                FormatChip(
                                    format = format,
                                    selected = state.selectedFormat == format,
                                    onClick = { viewModel.selectFormat(format) },
                                )
                            }
                        }
                    }

                    if (audioFormats.isNotEmpty()) {
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = str(R.string.sound_only),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            audioFormats.forEach { format ->
                                FormatChip(
                                    format = format,
                                    selected = state.selectedFormat == format,
                                    onClick = { viewModel.selectFormat(format) },
                                )
                            }
                        }
                    }

                    // Subtitles section
                    if (info.subtitleLanguages.isNotEmpty() && state.selectedFormat?.isAudioOnly == false) {
                        Spacer(Modifier.height(16.dp))
                        // Toggle row
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (state.subtitlesEnabled) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                )
                                .clickable { viewModel.toggleSubtitles(!state.subtitlesEnabled) }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            androidx.compose.foundation.layout.Row(
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Rounded.ClosedCaption,
                                    contentDescription = null,
                                    tint = if (state.subtitlesEnabled) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.padding(start = 8.dp))
                                Text(
                                    text = str(R.string.download_subtitles),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (state.subtitlesEnabled) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = plural(R.plurals.languages, info.subtitleLanguages.size),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        // Language chips (shown when enabled)
                        if (state.subtitlesEnabled) {
                            Spacer(Modifier.height(8.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                info.subtitleLanguages.forEach { lang ->
                                    val selected = lang in state.selectedSubLangs
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .then(
                                                if (selected) Modifier
                                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                                    .border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
                                                else Modifier
                                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                            )
                                            .clickable { viewModel.toggleSubLang(lang) }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                    ) {
                                        Text(
                                            text = lang.uppercase(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(24.dp))

                    // Play + Download buttons
                    val context = LocalContext.current
                    androidx.compose.foundation.layout.Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Play (stream without downloading)
                        if (other == null) OutlinedButton(
                            onClick = {
                                PlayerActivity.watchOnline(context, info.url, info.title, info.thumbnail)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.padding(start = 4.dp))
                            Text(str(R.string.play), style = MaterialTheme.typography.titleSmall)
                        }

                        // Download
                        Button(
                            onClick = { viewModel.startDownload() },
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        ) {
                            Icon(
                                Icons.Rounded.Download,
                                null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.padding(start = 4.dp))
                            Text(str(R.string.download), style = MaterialTheme.typography.titleSmall)
                        }
                    }

                    Spacer(Modifier.height(32.dp))
                }
            }
        }
    }
}

@Composable
private fun FormatChip(
    format: VideoFormat,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val size = format.filesize?.takeIf { it > 0 }?.let { "  ${formatBytes(it)}" }.orEmpty()
    ChoiceChip(qualityName(format.quality) + size, selected, onClick)
}

