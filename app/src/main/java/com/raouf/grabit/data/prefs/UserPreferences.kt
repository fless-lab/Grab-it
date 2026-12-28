package com.raouf.grabit.data.prefs

import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.raouf.grabit.engine.model.DownloadHours
import com.raouf.grabit.ui.theme.ThemeMode
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "grabit_prefs")

@Singleton
class UserPreferences @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val DOWNLOAD_DIR_URI = stringPreferencesKey("download_dir_uri")
        val QUICK_MODE = booleanPreferencesKey("quick_mode")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val AUTO_SUBFOLDER = booleanPreferencesKey("auto_subfolder")
        val CLIPBOARD_MONITOR = booleanPreferencesKey("clipboard_monitor")
        val DEFAULT_QUALITY = stringPreferencesKey("default_quality")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val APP_LOCK = booleanPreferencesKey("app_lock")
        val HIDE_FROM_GALLERY = booleanPreferencesKey("hide_from_gallery")
        val STAY_SIGNED_IN = booleanPreferencesKey("stay_signed_in")
        val REOPEN_TABS = booleanPreferencesKey("reopen_tabs")
        val FAVORITES = stringPreferencesKey("favorites")
        val ADS_ALLOWED = stringSetPreferencesKey("ads_allowed_sites")
        val SKIPPED_VERSION_TAG = stringPreferencesKey("skipped_version_tag")
        val UPDATE_LATER_VERSION = stringPreferencesKey("update_later_version")
        val UPDATE_LATER_UNTIL = longPreferencesKey("update_later_until")
        val AUTO_UPDATE = booleanPreferencesKey("auto_update")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val MAX_CONCURRENT = intPreferencesKey("max_concurrent")
        val CHARGING_ONLY = booleanPreferencesKey("charging_only")
        val HOURS_ON = booleanPreferencesKey("hours_on")
        val HOURS_FROM = intPreferencesKey("hours_from")
        val HOURS_UNTIL = intPreferencesKey("hours_until")
        val SPEED_LIMIT = longPreferencesKey("speed_limit")
        val TORRENT_UPLOAD = longPreferencesKey("torrent_upload")
        val MAX_QUALITY = booleanPreferencesKey("max_quality")
        val YTDLP_CHANNEL = stringPreferencesKey("ytdlp_channel")
        val LAST_ENGINE_UPDATE = longPreferencesKey("last_engine_update")
        val PENDING_UPDATE_DOWNLOAD_ID = longPreferencesKey("pending_update_download_id")
        val PENDING_UPDATE_VERSION = stringPreferencesKey("pending_update_version")
    }

    val downloadDirUri: Flow<String?> = context.dataStore.data.map { it[Keys.DOWNLOAD_DIR_URI] }
    val quickMode: Flow<Boolean> = context.dataStore.data.map { it[Keys.QUICK_MODE] ?: false }
    /** People who had chosen light or dark before "same as phone" existed keep their choice. */
    val themeMode: Flow<ThemeMode> = context.dataStore.data.map { stored ->
        ThemeMode.entries.find { it.name == stored[Keys.THEME_MODE] }
            ?: when (stored[Keys.DARK_THEME]) { null -> ThemeMode.PHONE; true -> ThemeMode.DARK; false -> ThemeMode.LIGHT }
    }
    val autoSubfolder: Flow<Boolean> = context.dataStore.data.map { it[Keys.AUTO_SUBFOLDER] ?: true }
    val clipboardMonitor: Flow<Boolean> = context.dataStore.data.map { it[Keys.CLIPBOARD_MONITOR] ?: true }
    val defaultQuality: Flow<String> = context.dataStore.data.map { it[Keys.DEFAULT_QUALITY] ?: "best" }
    val onboardingDone: Flow<Boolean> = context.dataStore.data.map { it[Keys.ONBOARDING_DONE] ?: false }
    val appLock: Flow<Boolean> = context.dataStore.data.map { it[Keys.APP_LOCK] ?: false }
    val hideFromGallery: Flow<Boolean> = context.dataStore.data.map { it[Keys.HIDE_FROM_GALLERY] ?: true }
    val skippedVersionTag: Flow<String> = context.dataStore.data.map { it[Keys.SKIPPED_VERSION_TAG] ?: "" }
    val autoUpdate: Flow<Boolean> = context.dataStore.data.map { it[Keys.AUTO_UPDATE] ?: true }
    val wifiOnly: Flow<Boolean> = context.dataStore.data.map { it[Keys.WIFI_ONLY] ?: false }

    val chargingOnly: Flow<Boolean> = context.dataStore.data.map { it[Keys.CHARGING_ONLY] ?: false }
    val hoursOn: Flow<Boolean> = context.dataStore.data.map { it[Keys.HOURS_ON] ?: false }
    /** Kept while [hoursOn] is off. */
    val hours: Flow<DownloadHours> = context.dataStore.data.map { DownloadHours(it[Keys.HOURS_FROM] ?: (23 * 60), it[Keys.HOURS_UNTIL] ?: (7 * 60)) }
    /** Bytes per second, 0 for no limit. */
    /** What torrents may send to others, in bytes per second; 0 for no limit. */
    val torrentUpload: Flow<Long> = context.dataStore.data.map { it[Keys.TORRENT_UPLOAD] ?: (500L shl 10) }
    val speedLimit: Flow<Long> = context.dataStore.data.map { it[Keys.SPEED_LIMIT] ?: 0L }

    suspend fun setChargingOnly(enabled: Boolean) {
        context.dataStore.edit { it[Keys.CHARGING_ONLY] = enabled }
    }

    suspend fun setHoursOn(enabled: Boolean) {
        context.dataStore.edit { it[Keys.HOURS_ON] = enabled }
    }

    suspend fun setHours(hours: DownloadHours) {
        context.dataStore.edit { it[Keys.HOURS_FROM] = hours.from; it[Keys.HOURS_UNTIL] = hours.until }
    }

    suspend fun setTorrentUpload(bytesPerSecond: Long) {
        context.dataStore.edit { it[Keys.TORRENT_UPLOAD] = bytesPerSecond }
    }

    suspend fun setSpeedLimit(bytesPerSecond: Long) {
        context.dataStore.edit { it[Keys.SPEED_LIMIT] = bytesPerSecond }
    }

    val maxConcurrent: Flow<Int> = context.dataStore.data.map { (it[Keys.MAX_CONCURRENT] ?: 3).coerceIn(1, 5) }
    val maxQuality: Flow<Boolean> = context.dataStore.data.map { it[Keys.MAX_QUALITY] ?: false }
    val ytdlpChannel: Flow<String> = context.dataStore.data.map { it[Keys.YTDLP_CHANNEL] ?: "stable" }
    val lastEngineUpdate: Flow<Long> = context.dataStore.data.map { it[Keys.LAST_ENGINE_UPDATE] ?: 0L }

    suspend fun setMaxConcurrent(count: Int) {
        context.dataStore.edit { it[Keys.MAX_CONCURRENT] = count.coerceIn(1, 5) }
    }

    suspend fun setMaxQuality(enabled: Boolean) {
        context.dataStore.edit { it[Keys.MAX_QUALITY] = enabled }
    }

    suspend fun setYtdlpChannel(channel: String) {
        context.dataStore.edit { it[Keys.YTDLP_CHANNEL] = channel }
    }

    suspend fun setLastEngineUpdate(at: Long) {
        context.dataStore.edit { it[Keys.LAST_ENGINE_UPDATE] = at }
    }

    suspend fun setDownloadDir(uri: String) {
        context.dataStore.edit { it[Keys.DOWNLOAD_DIR_URI] = uri }
    }

    suspend fun setQuickMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.QUICK_MODE] = enabled }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAutoSubfolder(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SUBFOLDER] = enabled }
    }

    suspend fun setClipboardMonitor(enabled: Boolean) {
        context.dataStore.edit { it[Keys.CLIPBOARD_MONITOR] = enabled }
    }

    suspend fun setDefaultQuality(quality: String) {
        context.dataStore.edit { it[Keys.DEFAULT_QUALITY] = quality }
    }

    suspend fun setOnboardingDone() {
        context.dataStore.edit { it[Keys.ONBOARDING_DONE] = true }
    }

    suspend fun setAppLock(enabled: Boolean) {
        context.dataStore.edit { it[Keys.APP_LOCK] = enabled }
    }

    suspend fun setHideFromGallery(enabled: Boolean) {
        context.dataStore.edit { it[Keys.HIDE_FROM_GALLERY] = enabled }
    }

    suspend fun setSkippedVersionTag(tag: String) {
        context.dataStore.edit { it[Keys.SKIPPED_VERSION_TAG] = tag }
    }

    suspend fun setAutoUpdate(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_UPDATE] = enabled }
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        context.dataStore.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    val pendingUpdateDownloadId: Flow<Long> = context.dataStore.data.map { it[Keys.PENDING_UPDATE_DOWNLOAD_ID] ?: -1L }
    val pendingUpdateVersion: Flow<String> = context.dataStore.data.map { it[Keys.PENDING_UPDATE_VERSION] ?: "" }

    suspend fun setPendingUpdate(downloadId: Long, version: String) {
        context.dataStore.edit {
            it[Keys.PENDING_UPDATE_DOWNLOAD_ID] = downloadId
            it[Keys.PENDING_UPDATE_VERSION] = version
        }
    }

    /** The version put off with "Later", and until when. */
    val updateLater: Flow<Pair<String, Long>> = context.dataStore.data.map { (it[Keys.UPDATE_LATER_VERSION] ?: "") to (it[Keys.UPDATE_LATER_UNTIL] ?: 0L) }

    suspend fun setUpdateLater(version: String, until: Long) {
        context.dataStore.edit {
            it[Keys.UPDATE_LATER_VERSION] = version
            it[Keys.UPDATE_LATER_UNTIL] = until
        }
    }

    suspend fun clearPendingUpdate() {
        context.dataStore.edit {
            it.remove(Keys.PENDING_UPDATE_DOWNLOAD_ID)
            it.remove(Keys.PENDING_UPDATE_VERSION)
        }
    }

    /** Sites kept by the user, as text; chosen on purpose, so they outlive the visit. */
    val favorites: Flow<String> = context.dataStore.data.map { it[Keys.FAVORITES] ?: "" }

    suspend fun editFavorites(change: (String) -> String) {
        context.dataStore.edit { it[Keys.FAVORITES] = change(it[Keys.FAVORITES] ?: "") }
    }

    /** Sites where the user turned ad blocking off. */
    val adsAllowed: Flow<Set<String>> = context.dataStore.data.map { it[Keys.ADS_ALLOWED].orEmpty() }

    suspend fun setAdsAllowed(site: String, allowed: Boolean) {
        context.dataStore.edit { it[Keys.ADS_ALLOWED] = it[Keys.ADS_ALLOWED].orEmpty().let { all -> if (allowed) all + site else all - site } }
    }

    /** Browser sign-ins outlive the visit. Off: nothing of a visit is kept. */
    val reopenTabs: Flow<Boolean> = context.dataStore.data.map { it[Keys.REOPEN_TABS] ?: true }
    suspend fun setReopenTabs(v: Boolean) { context.dataStore.edit { it[Keys.REOPEN_TABS] = v } }
    val staySignedIn: Flow<Boolean> = context.dataStore.data.map { it[Keys.STAY_SIGNED_IN] ?: false }
    suspend fun setStaySignedIn(v: Boolean) { context.dataStore.edit { it[Keys.STAY_SIGNED_IN] = v } }
}
