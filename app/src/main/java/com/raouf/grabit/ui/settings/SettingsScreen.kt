package com.raouf.grabit.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.raouf.grabit.data.security.BiometricHelper
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.raouf.grabit.BuildConfig
import com.raouf.grabit.ui.formatBytes
import com.raouf.grabit.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: SettingsViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val folder by viewModel.downloadDir.collectAsStateWithLifecycle()
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        uri?.let {
            context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            viewModel.setDownloadDir(it.toString())
        }
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
    ) {
        Text("Settings", Modifier.padding(top = 14.dp, bottom = 16.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLarge)

        Storage(viewModel)

        Group("Downloads") {
            Line("Folder", folder?.let { Uri.parse(it).lastPathSegment?.substringAfter(':') } ?: "Download/Grabit", { pickFolder.launch(null) }) {
                Text("Change", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
            Toggle("A folder for each site", "YouTube, Facebook and the others apart", viewModel.autoSubfolder.collectAsStateWithLifecycle().value, viewModel::setAutoSubfolder)
            Toggle("Wi-Fi only", "Mobile data is never used. Downloads wait for Wi-Fi.", viewModel.wifiOnly.collectAsStateWithLifecycle().value, viewModel::setWifiOnly)
            val together by viewModel.maxConcurrent.collectAsStateWithLifecycle()
            Line("At the same time", "The others wait for their turn") {
                IconButton({ viewModel.setMaxConcurrent(together - 1) }, enabled = together > 1) { Icon(Icons.Rounded.Remove, "Fewer") }
                Text("$together", style = MaterialTheme.typography.titleLarge)
                IconButton({ viewModel.setMaxConcurrent(together + 1) }, enabled = together < 5) { Icon(Icons.Rounded.Add, "More") }
            }
        }

        Group("Quality") {
            Toggle("Skip the choice", "A shared link downloads at once, in the best quality", viewModel.quickMode.collectAsStateWithLifecycle().value, viewModel::setQuickMode)
            Toggle("Newest video formats", "Sharper for the same size, but some TVs can't play them", viewModel.maxQuality.collectAsStateWithLifecycle().value, viewModel::setMaxQuality)
        }

        Group("Player and browser") {
            Toggle("Keep videos playing", "The sound goes on when the screen is off. Music always does.", viewModel.background.collectAsStateWithLifecycle().value, viewModel::setBackground)
            Toggle("Stay signed in to sites", "History is never kept, whatever you choose here", viewModel.staySignedIn.collectAsStateWithLifecycle().value, viewModel::setStaySignedIn)
            Toggle("Notice copied links", "Offers to download the video link you just copied", viewModel.clipboardMonitor.collectAsStateWithLifecycle().value, viewModel::setClipboardMonitor)
        }

        Group("Look") {
            val mode by viewModel.themeMode.collectAsStateWithLifecycle()
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(16.dp)) {
                ThemeMode.entries.forEachIndexed { index, it ->
                    SegmentedButton(
                        it == mode, { viewModel.setThemeMode(it) }, SegmentedButtonDefaults.itemShape(index, ThemeMode.entries.size), icon = {},
                    ) { Text(it.label, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                }
            }
        }

        Group("Privacy") {
            // Without a lock on the phone nothing could be asked: never look protected when it isn't
            var lockable by remember { mutableStateOf(BiometricHelper.isAvailable(context)) }
            LifecycleResumeEffect(Unit) {
                lockable = BiometricHelper.isAvailable(context)
                onPauseOrDispose { }
            }
            Toggle(
                "Lock Grab'it", if (lockable) "Asks for your fingerprint or your phone's code" else "Set a code or a fingerprint in Android's settings first",
                lockable && viewModel.appLock.collectAsStateWithLifecycle().value, viewModel::setAppLock, enabled = lockable,
            )
            Toggle(
                "Keep out of the gallery", if (folder != null) "Gallery apps don't see your downloads" else "Choose your own folder first, under Downloads",
                viewModel.hideFromGallery.collectAsStateWithLifecycle().value, viewModel::setHideFromGallery, enabled = folder != null,
            )
        }

        Group("About") {
            val engine by viewModel.engineVersion.collectAsStateWithLifecycle()
            val update by viewModel.engineUpdate.collectAsStateWithLifecycle()
            Line("Site support", update ?: engine?.let { "Version $it, kept up to date by itself" } ?: "Not ready", viewModel::updateEngine) {
                Text("Update", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
            Toggle("Update Grab'it by itself", "Version ${BuildConfig.VERSION_NAME}", viewModel.autoUpdate.collectAsStateWithLifecycle().value, viewModel::setAutoUpdate)
            Line("Buy me a coffee", "Grab'it is free, without ads or limits", { context.open("https://ko-fi.com/abdouraoufatarmla") })
            Line("Star it on GitHub", "Helps others find it", { context.open("https://github.com/fless-lab/Grab-it") })
        }
        Spacer(Modifier.height(24.dp))
    }
}

private fun Context.open(url: String) = startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

/** How the phone's storage is shared: Grab'it's files, everything else, and what is left. */
@Composable
private fun Storage(viewModel: SettingsViewModel) {
    val ours by viewModel.totalBytes.collectAsStateWithLifecycle()
    val files by viewModel.totalDownloads.collectAsStateWithLifecycle()
    val space by produceState<Pair<Long, Long>?>(null) {
        value = withContext(Dispatchers.IO) { runCatching { StatFs(Environment.getExternalStorageDirectory().path).run { totalBytes to availableBytes } }.getOrNull() }
    }
    val (total, free) = space ?: return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("${formatBytes(free)} free", style = MaterialTheme.typography.headlineSmall)
        Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            val mine = (ours.toFloat() / total).coerceIn(0f, 1f)
            val others = ((total - free - ours).toFloat() / total).coerceIn(0f, 1f - mine)
            if (mine > 0f) Box(Modifier.weight(mine.coerceAtLeast(0.01f)).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
            if (others > 0f) Box(Modifier.weight(others).fillMaxHeight().background(MaterialTheme.colorScheme.outline))
            val left = 1f - mine - others
            if (left > 0f) Spacer(Modifier.weight(left))
        }
        Text(
            if (files == 0) "Nothing downloaded yet" else "Grab'it uses ${formatBytes(ours)} for $files ${if (files == 1) "file" else "files"}",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, Modifier.padding(top = 28.dp, bottom = 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surface), content = content)
}

@Composable
private fun Words(title: String, detail: String, modifier: Modifier) = Column(modifier) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Line(title: String, detail: String, onClick: (() -> Unit)? = null, end: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = 64.dp).padding(16.dp, 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Words(title, detail, Modifier.weight(1f))
    Spacer(Modifier.width(12.dp))
    end()
}

@Composable
private fun Toggle(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) = Row(
    Modifier.fillMaxWidth().toggleable(on, enabled, Role.Switch, onChange).heightIn(min = 64.dp).padding(16.dp, 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Words(title, detail, Modifier.weight(1f))
    Spacer(Modifier.width(12.dp))
    Switch(on, onCheckedChange = null, enabled = enabled)
}
