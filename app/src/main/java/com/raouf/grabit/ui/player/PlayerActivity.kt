package com.raouf.grabit.ui.player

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
import androidx.compose.material.icons.rounded.AudioFile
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
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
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
import com.raouf.grabit.ui.theme.GrabitTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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

        fun play(context: Context, download: Download) = launch(context, download, online = false)

        /** Plays from the site, without waiting for the download. */
        fun watchOnline(context: Context, download: Download) = launch(context, download, online = true)

        fun watchOnline(context: Context, url: String, title: String, thumbnail: String?) = watchOnline(
            context,
            Download(
                id = -1, url = url, title = title, thumbnail = thumbnail, source = VideoSource.fromUrl(url),
                status = DownloadStatus.QUEUED,
            ),
        )

        private fun launch(context: Context, download: Download, online: Boolean) {
            context.startActivity(
                Intent(context, PlayerActivity::class.java)
                    .putExtra("downloadId", download.id)
                    .putExtra("filePath", download.filePath.orEmpty())
                    .putExtra("title", download.title)
                    .putExtra("streaming", online)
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
        enableEdgeToEdge()

        val filePath = intent.getStringExtra("filePath") ?: run { finish(); return }
        val title = intent.getStringExtra("title") ?: "Video"
        val streaming = intent.getBooleanExtra("streaming", false)
        val videoUrl = intent.getStringExtra("videoUrl")
        val isAudioOnly = intent.getBooleanExtra("isAudioOnly", false)
        val thumbnail = intent.getStringExtra("thumbnail")

        // Register PiP action receiver
        val filter = IntentFilter().apply {
            addAction(ACTION_PIP_PLAY)
            addAction(ACTION_PIP_PAUSE)
            addAction(ACTION_PIP_FORWARD)
            addAction(ACTION_PIP_REWIND)
        }
        ContextCompat.registerReceiver(this, pipReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        // Create player (no error listener here, added per-mode below)
        val player = ExoPlayer.Builder(this, DefaultRenderersFactory(this).setEnableDecoderFallback(true))
            // Other apps' sound stops while this plays, and this stops for a call or when headphones are pulled out
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                    .setContentType(if (isAudioOnly) C.AUDIO_CONTENT_TYPE_MUSIC else C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(if (streaming) C.WAKE_MODE_NETWORK else C.WAKE_MODE_LOCAL)
            .build().apply {
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    this@PlayerActivity.isPlaying = playing
                    if (!playing) savePosition()
                    if (!isAudioOnly) updatePipParams()
                }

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
        source = if (streaming || filePath.isEmpty()) videoUrl.orEmpty() else filePath
        val startAt = positions.get(source)
        lifecycleScope.launch {
            while (true) {
                delay(5_000)
                if (player.isPlaying) savePosition()
            }
        }

        // MediaSession: enables system media notification (play/pause/seek in notification bar)
        mediaSession = MediaSession.Builder(this, player).setId(UUID.randomUUID().toString()).build()

        if (streaming && videoUrl != null) {
            // Streaming mode: CDN only (local temp file lacks audio during download)
            player.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    Log.e(TAG, "Stream playback error: ${error.message}")
                    playbackError = "The site stopped sending the video. Retry in a moment."
                }
            })
            isLoading = true
            scope.launch {
                try {
                    val streamUrl = extractor.getStreamUrl(videoUrl)
                    Log.d(TAG, "Streaming from CDN")
                    val metadata = MediaMetadata.Builder()
                        .setTitle(title)
                        .apply { if (thumbnail != null) setArtworkUri(Uri.parse(thumbnail)) }
                        .build()
                    player.setMediaItem(
                        MediaItem.Builder().setUri(Uri.parse(streamUrl)).setMediaMetadata(metadata).build(),
                        startAt,
                    )
                    player.prepare()
                    player.playWhenReady = true
                    isLoading = false
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Stream URL extraction failed: ${e.message}")
                    isLoading = false
                    playbackError = errorMessage(e)
                }
            }
        } else {
            player.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    Log.e(TAG, "Local playback failed", error)
                    playbackError = if (files.exists(filePath)) "This phone can't play this file."
                    else "This file was moved or deleted."
                }
            })
            val uri = buildFileUri(filePath)
            Log.d(TAG, "Playing local file: $filePath -> $uri")
            val metadata = MediaMetadata.Builder()
                .setTitle(title)
                .apply { if (thumbnail != null) setArtworkUri(Uri.parse(thumbnail)) }
                .build()
            player.setMediaItem(
                MediaItem.Builder().setUri(uri).setMediaMetadata(metadata).build(),
                startAt,
            )
            player.prepare()
            player.playWhenReady = true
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
                val fullscreen = !isAudioOnly && !isLoading && playbackError == null
                LaunchedEffect(fullscreen) { if (!fullscreen) showSystemBars(true) }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        .then(if (fullscreen || isInPip) Modifier else Modifier.statusBarsPadding()),
                ) {
                    // TopAppBar: hidden in PiP
                    if (!isInPip && !fullscreen) {
                        TopAppBar(
                            title = {
                                Text(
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
                                        contentDescription = "Back",
                                        tint = Color.White,
                                    )
                                }
                            },
                            actions = {
                                if (!isAudioOnly && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    IconButton(onClick = { enterPip() }) {
                                        androidx.compose.material3.Icon(
                                            Icons.Rounded.PictureInPictureAlt,
                                            contentDescription = "Picture in Picture",
                                            tint = Color.White,
                                        )
                                    }
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = Color.Black,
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
                            isLoading -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(32.dp),
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    Text(
                                        "Loading stream...",
                                        color = Color.White.copy(alpha = 0.7f),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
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
                                    if (streaming) {
                                        PlayerAction("Retry") { recreate() }
                                    } else {
                                        PlayerAction("Watch online") {
                                            intent.putExtra("streaming", true)
                                            recreate()
                                        }
                                        PlayerAction("Download again") { downloadAgain() }
                                    }
                                    PlayerAction("Go back") { finish() }
                                }
                            }
                            isAudioOnly -> {
                                // Audio player: artwork on top, controls fill remaining space
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Spacer(Modifier.height(48.dp))
                                    // Thumbnail or music icon
                                    Box(
                                        modifier = Modifier
                                            .size(200.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(Color.White.copy(alpha = 0.1f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (thumbnail != null) {
                                            coil.compose.AsyncImage(
                                                model = thumbnail,
                                                contentDescription = null,
                                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                                modifier = Modifier
                                                    .matchParentSize()
                                                    .clip(RoundedCornerShape(16.dp)),
                                            )
                                        } else {
                                            androidx.compose.material3.Icon(
                                                imageVector = Icons.Rounded.AudioFile,
                                                contentDescription = null,
                                                tint = Color.White.copy(alpha = 0.5f),
                                                modifier = Modifier.size(80.dp),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(24.dp))
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = Color.White,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 32.dp),
                                    )
                                    Spacer(Modifier.weight(1f))
                                    AudioControls(player)
                                    Spacer(Modifier.height(32.dp))
                                }
                            }
                            else -> {
                                AndroidView(
                                    factory = { ctx ->
                                        PlayerView(ctx).apply {
                                            this.player = player
                                            useController = false
                                            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                            setBackgroundColor(Color.Black.toArgb())
                                            setShutterBackgroundColor(Color.Black.toArgb())
                                        }
                                    },
                                    update = { view ->
                                        view.keepScreenOn = isPlaying
                                        view.resizeMode = if (filled && !isInPip) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                        else AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )
                                if (!isInPip) {
                                    VideoControls(
                                        activity = this@PlayerActivity, player = player, title = title, filled = filled,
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
            params.setAutoEnterEnabled(true)
        }
        setPictureInPictureParams(params.build())
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildPipActions(): List<RemoteAction> {
        val isPlaying = exoPlayer?.isPlaying == true

        val rewindAction = RemoteAction(
            Icon.createWithResource(this, R.drawable.ic_pip_rewind),
            "Rewind", "Rewind 10 seconds",
            PendingIntent.getBroadcast(this, 0, Intent(ACTION_PIP_REWIND), PendingIntent.FLAG_IMMUTABLE),
        )

        val playPauseAction = if (isPlaying) {
            RemoteAction(
                Icon.createWithResource(this, R.drawable.ic_pip_pause),
                "Pause", "Pause playback",
                PendingIntent.getBroadcast(this, 1, Intent(ACTION_PIP_PAUSE), PendingIntent.FLAG_IMMUTABLE),
            )
        } else {
            RemoteAction(
                Icon.createWithResource(this, R.drawable.ic_pip_play),
                "Play", "Resume playback",
                PendingIntent.getBroadcast(this, 2, Intent(ACTION_PIP_PLAY), PendingIntent.FLAG_IMMUTABLE),
            )
        }

        val forwardAction = RemoteAction(
            Icon.createWithResource(this, R.drawable.ic_pip_forward),
            "Forward", "Forward 10 seconds",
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
        if (isInPip) {
            exoPlayer?.pause()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        mediaSession?.release()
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
