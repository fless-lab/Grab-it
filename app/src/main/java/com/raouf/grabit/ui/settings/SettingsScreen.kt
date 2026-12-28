package com.raouf.grabit.ui.settings

import java.util.Calendar
import com.raouf.grabit.ui.roundSize
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.TimePicker
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.AlertDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.annotation.StringRes
import android.text.format.DateFormat
import java.util.Locale
import com.raouf.grabit.Words
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.rounded.Check
import android.app.Activity
import com.raouf.grabit.plural
import com.raouf.grabit.str
import com.raouf.grabit.R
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
        Text(str(R.string.settings), Modifier.padding(top = 14.dp, bottom = 16.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLarge)

        Storage(viewModel)

        Group(str(R.string.downloads)) {
            Line(str(R.string.folder), folder?.let { Uri.parse(it).lastPathSegment?.substringAfter(':') } ?: "Download/Grabit", { pickFolder.launch(null) }) {
                Text(str(R.string.change), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
            Toggle(str(R.string.a_folder_for_each_site), str(R.string.youtube_facebook_and_the_others_apart), viewModel.autoSubfolder.collectAsStateWithLifecycle().value, viewModel::setAutoSubfolder)
            Toggle(str(R.string.wi_fi_only), str(R.string.mobile_data_is_never_used_downloads), viewModel.wifiOnly.collectAsStateWithLifecycle().value, viewModel::setWifiOnly)
            Toggle(str(R.string.charging_only), str(R.string.charging_only_note), viewModel.chargingOnly.collectAsStateWithLifecycle().value, viewModel::setChargingOnly)
            val hoursOn by viewModel.hoursOn.collectAsStateWithLifecycle()
            Toggle(str(R.string.at_certain_hours), str(R.string.at_certain_hours_note), hoursOn, viewModel::setHoursOn)
            AnimatedVisibility(hoursOn) {
                val hours by viewModel.hours.collectAsStateWithLifecycle()
                Row(Modifier.fillMaxWidth().padding(16.dp, 0.dp, 16.dp, 12.dp), Arrangement.spacedBy(10.dp)) {
                    TimeButton(R.string.from_hour, hours.from, Modifier.weight(1f)) { viewModel.setHours(hours.copy(from = it)) }
                    TimeButton(R.string.until_hour, hours.until, Modifier.weight(1f)) { viewModel.setHours(hours.copy(until = it)) }
                }
            }
            Choice(
                str(R.string.speed_limit), str(R.string.speed_limit_note), viewModel.speedLimits, viewModel.speedLimit.collectAsStateWithLifecycle().value,
                { if (it == 0L) str(R.string.no_limit) else str(R.string.per_second, roundSize(it)) }, viewModel::setSpeedLimit,
            )
            Choice(
                str(R.string.torrent_upload), str(R.string.torrent_upload_note), viewModel.torrentUploads, viewModel.torrentUpload.collectAsStateWithLifecycle().value,
                { if (it == 0L) str(R.string.no_limit) else str(R.string.per_second, roundSize(it)) }, viewModel::setTorrentUpload,
            )
            val together by viewModel.maxConcurrent.collectAsStateWithLifecycle()
            Line(str(R.string.at_the_same_time), str(R.string.the_others_wait_for_their_turn)) {
                IconButton({ viewModel.setMaxConcurrent(together - 1) }, enabled = together > 1) { Icon(Icons.Rounded.Remove, str(R.string.fewer)) }
                Text("$together", style = MaterialTheme.typography.titleLarge)
                IconButton({ viewModel.setMaxConcurrent(together + 1) }, enabled = together < 5) { Icon(Icons.Rounded.Add, str(R.string.more)) }
            }
        }

        Group(str(R.string.quality)) {
            Toggle(str(R.string.skip_the_choice), str(R.string.a_shared_link_downloads_at_once), viewModel.quickMode.collectAsStateWithLifecycle().value, viewModel::setQuickMode)
            Toggle(str(R.string.newest_video_formats), str(R.string.sharper_for_the_same_size_but), viewModel.maxQuality.collectAsStateWithLifecycle().value, viewModel::setMaxQuality)
        }

        Group(str(R.string.player_and_browser)) {
            Toggle(str(R.string.keep_videos_playing), str(R.string.the_sound_goes_on_when_the), viewModel.background.collectAsStateWithLifecycle().value, viewModel::setBackground)
            Toggle(str(R.string.reopen_my_tabs), str(R.string.open_pages_come_back_until_closed), viewModel.reopenTabs.collectAsStateWithLifecycle().value, viewModel::setReopenTabs)
            Toggle(str(R.string.stay_signed_in_to_sites), str(R.string.history_is_never_kept_whatever_you), viewModel.staySignedIn.collectAsStateWithLifecycle().value, viewModel::setStaySignedIn)
            Toggle(str(R.string.notice_copied_links), str(R.string.offers_to_download_the_video_link), viewModel.clipboardMonitor.collectAsStateWithLifecycle().value, viewModel::setClipboardMonitor)
        }

        Group(str(R.string.look)) {
            val mode by viewModel.themeMode.collectAsStateWithLifecycle()
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(16.dp)) {
                ThemeMode.entries.forEachIndexed { index, it ->
                    SegmentedButton(
                        it == mode, { viewModel.setThemeMode(it) }, SegmentedButtonDefaults.itemShape(index, ThemeMode.entries.size), icon = {},
                    ) { Text(str(it.label), style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                }
            }
            LanguageLine()
        }

        Group(str(R.string.privacy)) {
            // Without a lock on the phone nothing could be asked: never look protected when it isn't
            var lockable by remember { mutableStateOf(BiometricHelper.isAvailable(context)) }
            LifecycleResumeEffect(Unit) {
                lockable = BiometricHelper.isAvailable(context)
                onPauseOrDispose { }
            }
            Toggle(
                str(R.string.lock_grabit), if (lockable) str(R.string.asks_for_your_fingerprint_or_your) else str(R.string.set_a_code_or_a_fingerprint),
                lockable && viewModel.appLock.collectAsStateWithLifecycle().value, viewModel::setAppLock, enabled = lockable,
            )
            Toggle(
                str(R.string.keep_out_of_the_gallery), if (folder != null) str(R.string.gallery_apps_dont_see_your_downloads) else str(R.string.choose_your_own_folder_first_under),
                viewModel.hideFromGallery.collectAsStateWithLifecycle().value, viewModel::setHideFromGallery, enabled = folder != null,
            )
        }

        Group(str(R.string.about)) {
            val engine by viewModel.engineVersion.collectAsStateWithLifecycle()
            val update by viewModel.engineUpdate.collectAsStateWithLifecycle()
            Line(str(R.string.site_support), update ?: engine?.let { str(R.string.version_x_kept_up_to_date, it) } ?: str(R.string.not_ready), viewModel::updateEngine) {
                Text(str(R.string.update), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
            Toggle(str(R.string.update_grabit_by_itself), str(R.string.version_x, BuildConfig.VERSION_NAME), viewModel.autoUpdate.collectAsStateWithLifecycle().value, viewModel::setAutoUpdate)
            Line(str(R.string.buy_me_a_coffee), str(R.string.grabit_is_free_without_ads_or), { context.open("https://ko-fi.com/abdouraoufatarmla") })
            Line(str(R.string.star_it_on_github), str(R.string.helps_others_find_it), { context.open("https://github.com/fless-lab/Grab-it") })
        }
        Spacer(Modifier.height(24.dp))
    }
}

private fun Context.open(url: String) = startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

/** How the phone's storage is shared: Grab'it's files, everything else, and what is left. */
@Composable
private fun LanguageLine() {
    val activity = LocalContext.current as? Activity
    Choice(str(R.string.language), str(R.string.language_note), Words.languages, Words.language, ::languageName) { tag -> activity?.let { Words.speak(it, tag) } }
}

/** One value among a few, in a menu. */
@Composable
private fun <T> Choice(title: String, detail: String, values: List<T>, current: T, name: (T) -> String, onPick: (T) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    Line(title, detail, { choosing = true }) {
        Box {
            Text(name(current), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            DropdownMenu(choosing, { choosing = false }) {
                values.forEach { value ->
                    DropdownMenuItem(
                        { Text(name(value)) }, { choosing = false; if (value != current) onPick(value) },
                        trailingIcon = { if (value == current) Icon(Icons.Rounded.Check, str(R.string.current_choice), tint = MaterialTheme.colorScheme.primary) },
                    )
                }
            }
        }
    }
}

/** An hour of the day, in the way the phone writes it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeButton(@StringRes label: Int, minute: Int, modifier: Modifier, onPick: (Int) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val shown = remember(minute) { DateFormat.getTimeFormat(context).format(Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, minute / 60); set(Calendar.MINUTE, minute % 60) }.time) }
    FilledTonalButton({ choosing = true }, modifier, shape = RoundedCornerShape(12.dp)) { Text(str(label, shown), maxLines = 1) }
    if (choosing) {
        val time = rememberTimePickerState(minute / 60, minute % 60, DateFormat.is24HourFormat(context))
        AlertDialog(
            { choosing = false },
            confirmButton = { TextButton({ choosing = false; onPick(time.hour * 60 + time.minute) }) { Text(str(R.string.ok)) } },
            dismissButton = { TextButton({ choosing = false }) { Text(str(R.string.cancel)) } },
            text = { TimePicker(time) },
        )
    }
}

/** Each language in its own words, so that everyone finds theirs. */
private fun languageName(tag: String): String =
    if (tag.isEmpty()) str(R.string.same_as_phone) else Locale.forLanguageTag(tag).let { it.getDisplayName(it).replaceFirstChar(Char::titlecase) }

@Composable
private fun Storage(viewModel: SettingsViewModel) {
    val ours by viewModel.totalBytes.collectAsStateWithLifecycle()
    val files by viewModel.totalDownloads.collectAsStateWithLifecycle()
    val space by produceState<Pair<Long, Long>?>(null) {
        value = withContext(Dispatchers.IO) { runCatching { StatFs(Environment.getExternalStorageDirectory().path).run { totalBytes to availableBytes } }.getOrNull() }
    }
    val (total, free) = space ?: return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(str(R.string.x_free, formatBytes(free)), style = MaterialTheme.typography.headlineSmall)
        Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            val mine = (ours.toFloat() / total).coerceIn(0f, 1f)
            val others = ((total - free - ours).toFloat() / total).coerceIn(0f, 1f - mine)
            if (mine > 0f) Box(Modifier.weight(mine.coerceAtLeast(0.01f)).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
            if (others > 0f) Box(Modifier.weight(others).fillMaxHeight().background(MaterialTheme.colorScheme.outline))
            val left = 1f - mine - others
            if (left > 0f) Spacer(Modifier.weight(left))
        }
        Text(
            if (files == 0) str(R.string.nothing_downloaded_yet) else str(R.string.grabit_uses, formatBytes(ours), plural(R.plurals.files, files)),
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
private fun Explained(title: String, detail: String, modifier: Modifier) = Column(modifier) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Line(title: String, detail: String, onClick: (() -> Unit)? = null, end: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = 64.dp).padding(16.dp, 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Explained(title, detail, Modifier.weight(1f))
    Spacer(Modifier.width(12.dp))
    end()
}

@Composable
private fun Toggle(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) = Row(
    Modifier.fillMaxWidth().toggleable(on, enabled, Role.Switch, onChange).heightIn(min = 64.dp).padding(16.dp, 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Explained(title, detail, Modifier.weight(1f))
    Spacer(Modifier.width(12.dp))
    Switch(on, onCheckedChange = null, enabled = enabled)
}
