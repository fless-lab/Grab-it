package com.raouf.grabit.ui.player

import android.media.AudioManager
import com.raouf.grabit.str
import java.io.InputStream
import java.io.ByteArrayOutputStream
import android.graphics.Typeface
import android.view.accessibility.CaptioningManager
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import androidx.media3.common.Tracks
import androidx.media3.common.TrackSelectionOverride
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.activity.result.contract.ActivityResultContracts
import android.view.SurfaceView
import android.provider.OpenableColumns
import java.lang.ref.WeakReference
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import com.raouf.grabit.ui.lock.AppLock
import com.raouf.grabit.data.security.BiometricHelper
import com.raouf.grabit.data.prefs.UserPreferences
import com.raouf.grabit.MainActivity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.session.MediaSession
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.raouf.grabit.R
import com.raouf.grabit.data.DownloadRepository
import com.raouf.grabit.data.downloader.VideoExtractor
import com.raouf.grabit.domain.model.Download
import com.raouf.grabit.domain.model.DownloadStatus
import com.raouf.grabit.domain.model.VideoSource
import com.raouf.grabit.engine.FileAccess
import com.raouf.grabit.engine.errorMessage
import com.raouf.grabit.engine.DownloadEngine
import com.raouf.grabit.watch.DownloadWatch
import com.raouf.grabit.watch.PlayingFrom
import com.raouf.grabit.watch.WatchSources
import com.raouf.grabit.watch.WatchedPlayer
import com.raouf.grabit.ui.theme.GrabitTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

@AndroidEntryPoint
class PlayerActivity : ComponentActivity() {

    companion object {
        private const val TAG = "PlayerActivity"
        private const val ACTION_PIP_PLAY = "com.raouf.grabit.PIP_PLAY"
        private const val ACTION_PIP_PAUSE = "com.raouf.grabit.PIP_PAUSE"
        private const val ACTION_PIP_FORWARD = "com.raouf.grabit.PIP_FORWARD"
        private const val ACTION_PIP_REWIND = "com.raouf.grabit.PIP_REWIND"
        private const val SKIP_MS = 10_000L
        private const val NEAR_US = 1_000_000L
        /** White with a black edge: readable on any picture without a box hiding it. */
        private val OUTLINED = CaptionStyleCompat(
            android.graphics.Color.WHITE, android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, Typeface.DEFAULT_BOLD,
        )
        private const val MAX_SUBTITLE_BYTES = 5_000_000

        private const val ACTION_SHOW = "com.raouf.grabit.SHOW_PLAYER"

        /** [listId]: the user's list it is played from, if any. */
        fun play(context: Context, download: Download, listId: Long? = null, shuffle: Boolean = false) =
            launch(context, download, online = false, listId, shuffle)

        /** Plays a download without waiting for its end. */
        fun watchNow(context: Context, download: Download) = launch(context, download, online = true)

        fun watchOnline(context: Context, url: String, title: String, thumbnail: String?) = launch(
            context,
            Download(
                id = -1, url = url, title = title, thumbnail = thumbnail, source = VideoSource.fromUrl(url),
                status = DownloadStatus.QUEUED,
            ),
            online = true,
        )

        /** A file handed over by another app, readable for as long as the player is open. */
        fun open(context: Context, file: Uri, title: String, isAudioOnly: Boolean) {
            closePrevious()
            context.startActivity(
                Intent(context, PlayerActivity::class.java).setData(file).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .putExtra("filePath", file.toString()).putExtra("title", title)
                    .putExtra("isAudioOnly", isAudioOnly).putExtra("external", true),
            )
        }

        private var opened: WeakReference<PlayerActivity>? = null

        /** One player at a time: what was just chosen takes the place of what played, in the corner or behind another app. */
        private fun closePrevious() {
            opened?.get()?.finish()
            opened = null
        }

        private fun launch(context: Context, download: Download, online: Boolean, listId: Long? = null, shuffle: Boolean = false) {
            closePrevious()
            context.startActivity(
                Intent(context, PlayerActivity::class.java)
                    .putExtra("downloadId", download.id)
                    .putExtra("filePath", download.filePath.orEmpty())
                    .putExtra("title", download.title)
                    .putExtra("streaming", online)
                    .putExtra("hidden", download.isHidden)
                    .putExtra("shuffle", shuffle)
                    .apply { listId?.let { putExtra("listId", it) } }
                    .putExtra("isAudioOnly", download.isAudioOnly)
                    .putExtra("videoUrl", download.url)
                    .putExtra("thumbnail", download.thumbnail),
            )
        }
    }

    @Inject lateinit var appLock: AppLock
    @Inject lateinit var prefs: UserPreferences
    @Inject lateinit var extractor: VideoExtractor
    @Inject lateinit var files: FileAccess
    @Inject lateinit var repository: DownloadRepository
    @Inject lateinit var positions: PlaybackPositions
    @Inject lateinit var choices: PlayerChoices

    private lateinit var sources: WatchSources
    private var watch by mutableStateOf<DownloadWatch?>(null)
    private lateinit var boost: SoundBoost
    private lateinit var equalizer: SoundEqualizer
    private var loopStart by mutableStateOf<Long?>(null)
    private var loopEnd by mutableStateOf<Long?>(null)
    private var added by mutableStateOf<AddedSubtitles?>(null)
    private var subtitleSize by mutableFloatStateOf(1f)
    private var subtitleDelay by mutableLongStateOf(0L)
    private var subtitleJob: Job? = null
    private var playerView: PlayerView? = null
    private val pickSubtitles = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (resumeAfterPick) exoPlayer?.play()
        resumeAfterPick = false
        uri?.let(::openSubtitles)
    }

    /** Nobody watches while choosing a file, even when the video may go on in the background. */
    private var resumeAfterPick = false
    private var queue by mutableStateOf<List<QueueItem>>(emptyList())
    private var queueIndex by mutableIntStateOf(0)
    private var title by mutableStateOf("")
    private var thumbnail by mutableStateOf<String?>(null)
    private var autoNext by mutableStateOf(false)
    private var shuffle by mutableStateOf(false)
    private var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF)
    private var sleepMinutes by mutableIntStateOf(0)
    private var isAudioOnly by mutableStateOf(false)
    private var background by mutableStateOf(false)
    private var hidden = false
    private var sleepJob: Job? = null
    private var knownDuration = 0L

    private var exoPlayer: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private var isInPip by mutableStateOf(false)
    private var isPlaying by mutableStateOf(false)
    private var filled by mutableStateOf(false)
    private var source = ""
    private var playbackError by mutableStateOf<String?>(null)
    private var isLoading by mutableStateOf(false)
    private var videoAspectRatio = Rational(16, 9)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_PIP_PLAY -> exoPlayer?.play()
                ACTION_PIP_PAUSE -> exoPlayer?.pause()
                ACTION_PIP_FORWARD -> exoPlayer?.let {
                    it.seekTo((it.currentPosition + SKIP_MS).coerceAtMost(it.duration))
                }
                ACTION_PIP_REWIND -> exoPlayer?.let {
                    it.seekTo((it.currentPosition - SKIP_MS).coerceAtLeast(0))
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                updatePipParams()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // The main screen asks for the unlock
        if (!appLock.unlocked && BiometricHelper.isAvailable(this) && runBlocking { prefs.appLock.first() }) {
            exoPlayer?.pause()
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }
    }

    @kotlin.OptIn(ExperimentalMaterial3Api::class)
    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        opened = WeakReference(this)
        enableEdgeToEdge()

        val filePath = intent.getStringExtra("filePath") ?: run { finish(); return }
        title = intent.getStringExtra("title") ?: str(R.string.video)
        val streaming = intent.getBooleanExtra("streaming", false)
        val videoUrl = intent.getStringExtra("videoUrl")
        isAudioOnly = intent.getBooleanExtra("isAudioOnly", false)
        hidden = intent.getBooleanExtra("hidden", false)
        background = choices.background
        thumbnail = intent.getStringExtra("thumbnail")
        val external = intent.getBooleanExtra("external", false)

        // Register PiP action receiver
        val filter = IntentFilter().apply {
            addAction(ACTION_PIP_PLAY)
            addAction(ACTION_PIP_PAUSE)
            addAction(ACTION_PIP_FORWARD)
            addAction(ACTION_PIP_REWIND)
        }
        ContextCompat.registerReceiver(this, pipReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        // Create player (no error listener here, added per-mode below)
        val sources = WatchSources(this)
        this.sources = sources
        val sound = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(if (isAudioOnly) C.AUDIO_CONTENT_TYPE_MUSIC else C.AUDIO_CONTENT_TYPE_MOVIE).build()
        val player = ExoPlayer.Builder(this, DefaultRenderersFactory(this).setEnableDecoderFallback(true), sources)
            // After catching up with a download, wait for a good while of video rather than stopping every few seconds
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(50_000, 50_000, 1_500, if (streaming) 10_000 else 3_000).build())
            // Other apps' sound stops while this plays, and this stops for a call or when headphones are pulled out
            .setAudioAttributes(sound, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(if (streaming) C.WAKE_MODE_NETWORK else C.WAKE_MODE_LOCAL)
            .build().apply {
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    this@PlayerActivity.isPlaying = playing
                    knownDuration = this@apply.duration.coerceAtLeast(0)
                    if (!playing) savePosition()
                    updatePipParams()
                }

                override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                    val left = old.mediaItem?.mediaId?.takeIf { it.isNotEmpty() && it != new.mediaItem?.mediaId } ?: return
                    if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) positions.forget(left)
                    else positions.save(left, old.positionMs, knownDuration)
                }

                override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                    // A passage and a subtitle file belong to one video
                    if (item?.mediaId != subtitledItem) added = null
                    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) clearLoop()
                    showItem(item, reason)
                }

                override fun onTracksChanged(tracks: Tracks) = selectAddedSubtitles(tracks)

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        videoAspectRatio = Rational(videoSize.width, videoSize.height)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            updatePipParams()
                        }
                    }
                }
            })
        }
        exoPlayer = player
        player.addListener(SoundHold(player, sound, getSystemService(AudioManager::class.java)))
        // Buttons, gestures and the notification can't go further than what has arrived
        val shown = WatchedPlayer(player) { watch?.view?.availableMs }
        boost = SoundBoost(player)
        equalizer = SoundEqualizer(player, choices)
        subtitleSize = choices.subtitleSize
        lifecycleScope.launch {
            while (true) {
                delay(100)
                val from = loopStart ?: continue
                val to = loopEnd ?: continue
                if (player.isPlaying && player.currentPosition >= to) player.seekTo(from)
            }
        }
        choices.applyTo(player)
        jumpPrecisely(false)
        source = if (streaming || filePath.isEmpty()) videoUrl.orEmpty() else filePath
        val startAt = positions.get(source).takeIf { it > 0 } ?: videoUrl?.let { positions.get(it) } ?: 0L
        lifecycleScope.launch {
            while (true) {
                delay(5_000)
                if (player.isPlaying) savePosition()
            }
        }

        // MediaSession: enables system media notification (play/pause/seek in notification bar)
        mediaSession = MediaSession.Builder(this, shown).setId(UUID.randomUUID().toString()).setSessionActivity(
            PendingIntent.getActivity(
                this, 10, Intent(this, PlayerActivity::class.java).setAction(ACTION_SHOW).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        ).build()
        // Nothing from the Safe Zone may show up in a notification
        if (!hidden) mediaSession?.let { PlaybackService.attach(this, it) }

        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (watch != null) return // It tries something else
                Log.e(TAG, "Playback failed", error)
                playbackError = when {
                    intent.getBooleanExtra("streaming", false) -> str(R.string.site_stopped)
                    external || files.exists(source) -> str(R.string.this_phone_cant_play_this_file)
                    else -> str(R.string.this_file_was_moved_or_deleted)
                }
            }
        })
        val downloadId = intent.getLongExtra("downloadId", -1)
        if (streaming && downloadId >= 0) {
            watchDownload(player, downloadId, startAt)
        } else if (streaming && videoUrl != null) {
            isLoading = true
            lifecycleScope.launch {
                try {
                    sources.site = extractor.stream(videoUrl, isAudioOnly)
                    player.setMediaItem(entry(WatchSources.SITE, videoUrl, title), startAt)
                    player.prepare()
                    player.playWhenReady = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "The site gave no stream: ${e.message}")
                    playbackError = errorMessage(e)
                }
                isLoading = false
            }
        } else {
            player.setMediaItem(entry(buildFileUri(filePath), filePath, title), startAt)
            player.prepare()
            player.playWhenReady = true
            if (!external && !hidden) loadQueue(player)
        }

        // Auto-enter PiP on Android 12+ (video only)
        if (!isAudioOnly && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setPictureInPictureParams(
                PictureInPictureParams.Builder()
                    .setAspectRatio(videoAspectRatio)
                    .setAutoEnterEnabled(true)
                    .setActions(buildPipActions())
                    .build()
            )
        }

        setContent {
            GrabitTheme(darkTheme = true) {
                val watching = watch?.view
                val starting = isLoading || watching?.from == PlayingFrom.NOTHING
                val fullscreen = !isAudioOnly && !starting && playbackError == null
                LaunchedEffect(fullscreen) { if (!fullscreen) showSystemBars(true) }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(if (isAudioOnly) MaterialTheme.colorScheme.background else Color.Black)
                        .then(if (fullscreen || isInPip) Modifier else Modifier.statusBarsPadding()),
                ) {
                    // TopAppBar: hidden in PiP
                    if (!isInPip && !fullscreen) {
                        TopAppBar(
                            title = {
                                // The music screen already shows it in large
                                if (!isAudioOnly || starting || playbackError != null) Text(
                                    title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            navigationIcon = {
                                IconButton(onClick = { finish() }) {
                                    androidx.compose.material3.Icon(
                                        Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = str(R.string.back),
                                        tint = Color.White,
                                    )
                                }
                            },
                            actions = {
                                if (!isAudioOnly && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    IconButton(onClick = { enterPip() }) {
                                        androidx.compose.material3.Icon(
                                            Icons.Rounded.PictureInPictureAlt,
                                            contentDescription = str(R.string.picture_in_picture),
                                            tint = Color.White,
                                        )
                                    }
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = Color.Transparent,
                            ),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            playbackError == null && starting -> if (!isInPip) Starting(watching, ::resumeDownload) { finish() }
                            playbackError != null && !isInPip -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                    modifier = Modifier.padding(32.dp),
                                ) {
                                    androidx.compose.material3.Icon(
                                        Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.6f),
                                        modifier = Modifier.size(48.dp),
                                    )
                                    Spacer(Modifier.height(16.dp))
                                    Text(
                                        text = playbackError ?: "",
                                        color = Color.White.copy(alpha = 0.8f),
                                        style = MaterialTheme.typography.bodyMedium,
                                        textAlign = TextAlign.Center,
                                    )
                                    Spacer(Modifier.height(16.dp))
                                    if (queue.size > 1) PlayerAction(str(R.string.play_the_next_one)) { move { it.seekToNextMediaItem() } }
                                    if (streaming) {
                                        PlayerAction(str(R.string.retry)) { recreate() }
                                    } else if (!external) {
                                        PlayerAction(str(R.string.watch_online)) {
                                            // The file is gone: only the site is left
                                            intent.putExtra("streaming", true).putExtra("downloadId", -1L)
                                            recreate()
                                        }
                                        PlayerAction(str(R.string.download_again)) { downloadAgain() }
                                    }
                                    PlayerAction(str(R.string.go_back)) { finish() }
                                }
                            }
                            isAudioOnly -> {
                                Column(Modifier.fillMaxSize()) {
                                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                        Box(
                                            Modifier.size(minOf(maxWidth, maxHeight, 420.dp)).clip(RoundedCornerShape(24.dp))
                                                .background(MaterialTheme.colorScheme.surface),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            androidx.compose.material3.Icon(
                                                Icons.Rounded.MusicNote, null, Modifier.fillMaxSize(0.36f), tint = MaterialTheme.colorScheme.outline,
                                            )
                                            thumbnail?.let {
                                                coil.compose.AsyncImage(it, null, Modifier.matchParentSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                                            }
                                        }
                                    }
                                    Text(
                                        title, Modifier.fillMaxWidth().padding(horizontal = 24.dp), color = Color.White,
                                        style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(16.dp))
                                    AudioControls(shown, extras())
                                    Spacer(Modifier.height(32.dp))
                                }
                            }
                            else -> {
                                AndroidView(
                                    factory = { ctx ->
                                        PlayerView(ctx).apply {
                                            this.player = player
                                            playerView = this
                                            useController = false
                                            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                            setBackgroundColor(Color.Black.toArgb())
                                            setShutterBackgroundColor(Color.Black.toArgb())
                                            // Going from the site to the file must not flash black
                                            setKeepContentOnPlayerReset(true)
                                            // Whoever set up captions in Android's own settings keeps their look
                                            if (ctx.getSystemService(CaptioningManager::class.java)?.isEnabled != true) subtitleView?.setStyle(OUTLINED)
                                        }
                                    },
                                    update = { view ->
                                        view.keepScreenOn = isPlaying
                                        view.subtitleView?.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * subtitleSize)
                                        view.resizeMode = if (filled && !isInPip) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                        else AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )
                                if (!isInPip) {
                                    VideoControls(
                                        activity = this@PlayerActivity, player = shown, title = title, extras = extras(), filled = filled,
                                        onBack = { finish() }, onPip = { enterPip() }, onToggleFill = { filled = !filled },
                                        onRotate = { rotate() }, onVisibility = { showSystemBars(it) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun entry(uri: Uri, id: String, title: String) = MediaItem.Builder().setMediaId(id).setUri(uri).setMediaMetadata(
        MediaMetadata.Builder().setTitle(if (hidden) "Grab'it" else title)
            .apply { thumbnail?.let { setArtworkUri(Uri.parse(it)) } }.build(),
    ).build()

    /** Plays a download before its end; the finished file takes over by itself. */
    private fun watchDownload(player: ExoPlayer, id: Long, startAt: Long) = lifecycleScope.launch {
        val now = DownloadWatch(
            player, sources, File(DownloadEngine.workRoot(this@PlayerActivity), "$id"),
            download = { repository.getById(id) },
            site = { again -> extractor.stream(intent.getStringExtra("videoUrl").orEmpty(), isAudioOnly, again) },
            item = { uri, download -> entry(uri, download.filePath?.takeIf { download.status == DownloadStatus.COMPLETED } ?: source, download.title) },
        )
        watch = now
        // A subtitle file already added goes with the video from one source to the next
        val finished = now.run(startAt) { item -> if (added != null) { subtitledItem = item.mediaId; choosing = added?.name } }
        watch = null
        val path = finished?.filePath
        if (path == null) {
            player.stop()
            if (isInPip) return@launch finish() // A frozen picture would stay on the screen
            playbackError = str(R.string.this_download_was_deleted)
            return@launch
        }
        positions.forget(source)
        source = path
        title = finished.title
        intent.putExtra("streaming", false).putExtra("filePath", path).putExtra("title", finished.title)
        if (!hidden) loadQueue(player)
    }

    private fun resumeDownload() {
        val id = intent.getLongExtra("downloadId", -1)
        watch?.retrySite()
        lifecycleScope.launch {
            when (repository.getById(id)?.status) {
                DownloadStatus.PAUSED -> repository.resume(id)
                DownloadStatus.FAILED -> repository.retry(id)
                else -> Unit
            }
        }
    }

    /** Adds what comes before and after without disturbing what already plays. */
    private fun loadQueue(player: ExoPlayer) = lifecycleScope.launch {
        val id = intent.getLongExtra("downloadId", -1)
        val listId = intent.getLongExtra("listId", -1).takeIf { it >= 0 }
        val all = if (listId != null) repository.observeList(listId).first() else repository.observeAll().first()
        val items = withContext(Dispatchers.IO) { (if (listId != null) playList(all) else playQueue(all, id)).filter { it.id == id || files.exists(it.path) } }
        val at = items.indexOfFirst { it.id == id }
        if (items.size < 2 || at < 0) return@launch
        // A playlist or music goes on by itself; unrelated videos wait for a tap
        changeAutoNext(listId != null || isAudioOnly || all.any { it.id == id && it.playlistId != null })
        fun media(item: QueueItem) = MediaItem.Builder().setMediaId(item.path).setUri(buildFileUri(item.path)).setMediaMetadata(
            MediaMetadata.Builder().setTitle(item.title).apply { item.thumbnail?.let { setArtworkUri(Uri.parse(it)) } }.build(),
        ).build()
        player.addMediaItems(items.drop(at + 1).map(::media))
        player.addMediaItems(0, items.take(at).map(::media))
        queue = items
        queueIndex = at
        if (intent.getBooleanExtra("shuffle", false)) changeShuffle(true)
    }

    private fun changeShuffle(on: Boolean) {
        shuffle = on
        val player = exoPlayer ?: return
        if (on) player.setShuffleOrder(DefaultShuffleOrder(shuffledFrom(player.currentMediaItemIndex, player.mediaItemCount), System.nanoTime()))
        player.shuffleModeEnabled = on
    }

    private fun showItem(item: MediaItem?, reason: Int) {
        val index = queue.indexOfFirst { it.path == item?.mediaId }
        if (index < 0 || queue[index].path == source) return
        val now = queue[index]
        queueIndex = index
        source = now.path
        title = now.title
        thumbnail = now.thumbnail
        isAudioOnly = now.audio
        knownDuration = 0
        // The error screen's buttons and a restart of this screen concern the file now playing
        intent.putExtra("downloadId", now.id).putExtra("filePath", now.path).putExtra("title", now.title)
            .putExtra("videoUrl", now.url).putExtra("thumbnail", now.thumbnail).putExtra("isAudioOnly", now.audio)
        if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) positions.get(now.path).takeIf { it > 0 }?.let { exoPlayer?.seekTo(it) }
    }

    private fun move(action: (ExoPlayer) -> Unit) {
        val player = exoPlayer ?: return
        playbackError = null
        action(player)
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }

    @OptIn(UnstableApi::class)
    private fun changeAutoNext(on: Boolean) {
        autoNext = on
        exoPlayer?.pauseAtEndOfMediaItems = !on
    }

    private fun sleepAfter(minutes: Int) {
        sleepJob?.cancel()
        sleepMinutes = minutes
        if (minutes > 0) sleepJob = lifecycleScope.launch {
            delay(minutes * 60_000L)
            exoPlayer?.pause()
            sleepMinutes = 0
        }
    }

    private fun extras() = PlayerExtrasState(
        boost, choices, queue, queueIndex, autoNext, shuffle, repeat, sleepMinutes, background,
        onPick = { index -> move { it.seekTo(index, positions.get(queue[index].path)) } },
        onNext = { move { it.seekToNextMediaItem() } },
        onPrevious = { move { it.seekToPrevious() } },
        onAutoNext = ::changeAutoNext,
        onShuffle = ::changeShuffle,
        onRepeat = {
            repeat = it
            exoPlayer?.repeatMode = it
            if (it != Player.REPEAT_MODE_OFF) changeAutoNext(true)
        },
        onSleep = ::sleepAfter,
        onBackground = { background = it; choices.background = it },
        equalizer = equalizer,
        loopStart = loopStart, loopEnd = loopEnd,
        onLoopStart = { jumpPrecisely(true); exoPlayer?.let { loopStart = it.currentPosition; if ((loopEnd ?: Long.MAX_VALUE) <= it.currentPosition) loopEnd = null } },
        onLoopEnd = { jumpPrecisely(true); exoPlayer?.let { if (it.currentPosition > (loopStart ?: 0L)) { loopEnd = it.currentPosition; loopStart = loopStart ?: 0L } } },
        onLoopClear = ::clearLoop,
        subtitleFile = added?.name, subtitleSize = subtitleSize, subtitleDelay = subtitleDelay,
        onPickSubtitles = { resumeAfterPick = exoPlayer?.isPlaying == true; exoPlayer?.pause(); pickSubtitles.launch(arrayOf("*/*")) },
        onSubtitleSize = { subtitleSize = it.coerceIn(0.5f, 2.5f); choices.subtitleSize = subtitleSize },
        onSubtitleDelay = ::moveSubtitles,
        onCapture = ::savePicture.takeIf { !hidden && !isAudioOnly },
        watch = watch?.view, onResumeDownload = ::resumeDownload,
    )

    /** The nearest picture that stands on its own is there at once; the exact one can take seconds to work out. */
    @OptIn(UnstableApi::class)
    private fun jumpPrecisely(on: Boolean) {
        exoPlayer?.setSeekParameters(if (on) SeekParameters.EXACT else SeekParameters(NEAR_US, NEAR_US))
    }

    private fun clearLoop() {
        jumpPrecisely(false)
        loopStart = null
        loopEnd = null
    }

    private var subtitledItem: String? = null

    private fun openSubtitles(uri: Uri) = lifecycleScope.launch {
        val file = withContext(Dispatchers.IO) {
            try {
                val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
                val extension = name.substringAfterLast('.', "").lowercase()
                if (extension !in SUBTITLE_EXTENSIONS) return@withContext null
                val bytes = contentResolver.openInputStream(uri)?.use { it.readNBytesUpTo(MAX_SUBTITLE_BYTES) } ?: return@withContext null
                AddedSubtitles(name, decodeSubtitles(bytes), extension)
            } catch (e: Exception) {
                Log.w(TAG, "Subtitles could not be read", e)
                null
            }
        }
        if (file == null) {
            Toast.makeText(this@PlayerActivity, str(R.string.this_is_not_a_subtitle_file), Toast.LENGTH_LONG).show()
            return@launch
        }
        added = file
        subtitleDelay = 0
        showAdded(file, 0)
    }

    private fun moveSubtitles(ms: Long) {
        val file = added ?: return
        subtitleDelay = ms.coerceIn(-60_000, 60_000)
        // Reloading the video for each tap would make it stutter
        subtitleJob?.cancel()
        subtitleJob = lifecycleScope.launch {
            delay(600)
            showAdded(file, subtitleDelay)
        }
    }

    /** The player reads subtitles with the video: the same video goes on, with the file attached. */
    private suspend fun showAdded(file: AddedSubtitles, delay: Long) {
        val copy = withContext(Dispatchers.IO) {
            val folder = File(cacheDir, "subtitles").apply { mkdirs() }
            folder.listFiles()?.forEach { it.delete() }
            File(folder, "${System.nanoTime()}.${file.extension}").apply { writeText(shiftSubtitles(file.text, delay)) }
        }
        val player = exoPlayer ?: return
        val item = player.currentMediaItem ?: return
        val position = player.currentPosition
        subtitledItem = item.mediaId
        player.replaceMediaItem(
            player.currentMediaItemIndex,
            // Without a new key the player only updates the title and never reads the added file
            item.buildUpon().setCustomCacheKey(copy.name).setSubtitleConfigurations(
                listOf(MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(copy)).setMimeType(file.mimeType).setLabel(file.name).build()),
            ).build(),
        )
        player.seekTo(position)
        choosing = file.name
    }

    /** Set while the added file waits to be chosen: once it is, the user's own choices stand. */
    private var choosing: String? = null

    private fun selectAddedSubtitles(tracks: Tracks) {
        val name = choosing ?: return
        val group = tracks.groups.find { it.type == C.TRACK_TYPE_TEXT && it.getTrackFormat(0).label == name } ?: return
        choosing = null
        val player = exoPlayer ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0)).build()
    }

    private fun savePicture() {
        val player = exoPlayer ?: return
        val surface = playerView?.videoSurfaceView as? SurfaceView ?: return
        val size = player.videoSize
        val at = formatClock(player.currentPosition)
        lifecycleScope.launch {
            val saved = capture(this@PlayerActivity, surface, size.width, size.height, title, at)
            Toast.makeText(this@PlayerActivity, if (saved) str(R.string.saved_in_pictures_grabit) else str(R.string.the_picture_could_not_be_saved), Toast.LENGTH_SHORT).show()
        }
    }

    private fun savePosition() {
        exoPlayer?.let { positions.save(source, it.currentPosition, it.duration) }
    }

    private fun showSystemBars(show: Boolean) {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (show) show(WindowInsetsCompat.Type.systemBars()) else hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun rotate() {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    /** Another video was opened while this one was in front. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_SHOW) return // Back from the notification
        savePosition()
        setIntent(intent)
        recreate()
    }

    private fun buildFileUri(filePath: String): Uri {
        return if (filePath.startsWith("/")) {
            Uri.fromFile(File(filePath))
        } else {
            Uri.parse(filePath)
        }
    }

    private fun downloadAgain() {
        lifecycleScope.launch {
            repository.getById(intent.getLongExtra("downloadId", -1))?.let { repository.redownload(it) }
            finish()
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun enterPip() {
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(videoAspectRatio)
            .setActions(buildPipActions())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setAutoEnterEnabled(true)
        }
        enterPictureInPictureMode(params.build())
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun updatePipParams() {
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(videoAspectRatio)
            .setActions(buildPipActions())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setAutoEnterEnabled(!isAudioOnly)
        }
        setPictureInPictureParams(params.build())
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildPipActions(): List<RemoteAction> {
        val isPlaying = exoPlayer?.isPlaying == true

        val rewindAction = RemoteAction(
            Icon.createWithResource(this, R.drawable.ic_pip_rewind),
            str(R.string.rewind), str(R.string.rewind_10_seconds),
            PendingIntent.getBroadcast(this, 0, Intent(ACTION_PIP_REWIND), PendingIntent.FLAG_IMMUTABLE),
        )

        val playPauseAction = if (isPlaying) {
            RemoteAction(
                Icon.createWithResource(this, R.drawable.ic_pip_pause),
                str(R.string.pause), str(R.string.pause_playback),
                PendingIntent.getBroadcast(this, 1, Intent(ACTION_PIP_PAUSE), PendingIntent.FLAG_IMMUTABLE),
            )
        } else {
            RemoteAction(
                Icon.createWithResource(this, R.drawable.ic_pip_play),
                str(R.string.play), str(R.string.resume_playback),
                PendingIntent.getBroadcast(this, 2, Intent(ACTION_PIP_PLAY), PendingIntent.FLAG_IMMUTABLE),
            )
        }

        val forwardAction = RemoteAction(
            Icon.createWithResource(this, R.drawable.ic_pip_forward),
            str(R.string.forward), str(R.string.forward_10_seconds),
            PendingIntent.getBroadcast(this, 3, Intent(ACTION_PIP_FORWARD), PendingIntent.FLAG_IMMUTABLE),
        )

        return listOf(rewindAction, playPauseAction, forwardAction)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val audioOnly = intent.getBooleanExtra("isAudioOnly", false)
        if (!audioOnly && Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S) {
            if (exoPlayer?.isPlaying == true) {
                enterPip()
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPip = isInPictureInPictureMode
    }

    override fun onStop() {
        super.onStop()
        savePosition()
        // Closing the small window, or leaving a video that wasn't asked to go on. Music always goes on.
        if (isInPip || hidden || (!isAudioOnly && !background)) {
            exoPlayer?.pause()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::boost.isInitialized) boost.release()
        if (::equalizer.isInitialized) equalizer.release()
        playerView = null
        mediaSession?.let { PlaybackService.detach(it); it.release() }
        mediaSession = null
        exoPlayer?.release()
        exoPlayer = null
        scope.cancel()
        try { unregisterReceiver(pipReceiver) } catch (_: Exception) { }
    }
}

@Composable
private fun PlayerAction(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(label, color = Color.White) }
}

/** At most [limit] bytes: the user may have picked a film by mistake. */
private fun InputStream.readNBytesUpTo(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16_384)
    while (out.size() < limit) {
        val read = read(buffer)
        if (read < 0) break
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}
