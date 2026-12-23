package com.nexoracloud.app.ui.components

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.VideoView
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem as PlayerMediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.formatDurationMs
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.delay

@Stable
class NexoraPlayerState(
    val engineLabel: String = "ExoPlayer",
    private val onTogglePlayPause: () -> Unit,
    private val onToggleMute: (Boolean) -> Unit,
    private val onSeekTo: (Long) -> Unit,
) {
    var isPlaying by mutableStateOf(false)
    var isBuffering by mutableStateOf(false)
    var muted by mutableStateOf(false)
    var durationMs by mutableLongStateOf(0L)
    var positionMs by mutableLongStateOf(0L)
    var errorMessage by mutableStateOf<String?>(null)

    fun togglePlayPause() = onTogglePlayPause()

    fun toggleMute() {
        muted = !muted
        onToggleMute(muted)
    }

    fun seekTo(ms: Long) = onSeekTo(ms.coerceAtLeast(0L))
}

@Composable
fun NexoraPlayerControlBar(
    state: NexoraPlayerState,
    fullscreenExpanded: Boolean = false,
    onToggleFullscreen: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val t = Nx.tokens
    var dragging by remember(state) { mutableStateOf(false) }
    var dragFraction by remember(state) { mutableFloatStateOf(0f) }

    val durationMs = state.durationMs
    val positionMs = state.positionMs
    val shownPos = if (dragging && durationMs > 0L) (dragFraction * durationMs).toLong() else positionMs
    val sliderValue = if (dragging) dragFraction else if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    GlassSurface(
        modifier = modifier.fillMaxWidth().testTag("player_control_bar"),
        shape = RoundedCornerShape(20.dp),
        strong = true,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = formatDurationMs(shownPos).ifEmpty { "00:00" },
                    color = t.palette.text,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                )
                Slider(
                    value = sliderValue,
                    onValueChange = {
                        dragging = true
                        dragFraction = it
                    },
                    onValueChangeFinished = {
                        if (durationMs > 0L) {
                            state.seekTo((dragFraction * durationMs).toLong())
                        }
                        dragging = false
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = t.accent,
                        activeTrackColor = t.accent,
                        inactiveTrackColor = t.palette.muted.copy(alpha = 0.28f),
                    ),
                    modifier = Modifier.weight(1f).height(32.dp).testTag("video_seekbar"),
                )
                Text(
                    text = formatDurationMs(durationMs).ifEmpty { "--:--" },
                    color = t.palette.muted,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .pressable(onClick = state::toggleMute)
                        .testTag("video_mute_toggle"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (state.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = if (state.muted) "Bunyikan" else "Bisukan",
                        tint = t.palette.text,
                        modifier = Modifier.size(20.dp),
                    )
                }
                if (onToggleFullscreen != null) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .pressable(onClick = onToggleFullscreen)
                            .testTag("video_fullscreen_toggle"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (fullscreenExpanded) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                            contentDescription = if (fullscreenExpanded) "Keluar layar penuh" else "Layar penuh",
                            tint = t.palette.text,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Pemutar media terpadu Nexora:
 * - Memakai **VideoView / MediaPlayer bawaan Android** bila sakelar `playerUseNativeAndroid` aktif.
 * - Menyediakan **cadangan ExoPlayer** satu-ketuk (atau otomatis saat pengguna mematikan mode native)
 *   serta tombol "Buka dengan aplikasi lain" bila format/stream gagal diputar.
 */
@Composable
fun NexoraVideoPlayer(
    mediaUri: Uri,
    httpHeaders: Map<String, String> = emptyMap(),
    isActivePage: Boolean,
    isAudio: Boolean = false,
    showCenterPlayButton: Boolean = true,
    fullscreenExpanded: Boolean = false,
    onToggleControls: () -> Unit,
    onPlayerStateReady: ((NexoraPlayerState) -> Unit)? = null,
    onPlayerStateRemoved: ((NexoraPlayerState) -> Unit)? = null,
    modifier: Modifier = Modifier,
    useNativeAndroid: Boolean? = null,
    allowExoFallback: Boolean? = null,
    onOpenExternal: (() -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val flags = remember(ctx) { runCatching { SettingsStore.getCached(ctx).appFlags }.getOrNull() }
    val wantNative = useNativeAndroid ?: (flags?.playerUseNativeAndroid ?: false)
    val canFallbackExo = allowExoFallback ?: (flags?.playerFallbackExoAllowed ?: true)
    var forceExoFallback by remember(mediaUri) { mutableStateOf(false) }

    val openExternal = onOpenExternal ?: {
        launchExternalViewer(ctx, mediaUri, if (isAudio) "audio/*" else "video/*")
    }

    if (wantNative && !forceExoFallback) {
        NativeAndroidPlayer(
            mediaUri = mediaUri,
            httpHeaders = httpHeaders,
            isActivePage = isActivePage,
            isAudio = isAudio,
            showCenterPlayButton = showCenterPlayButton,
            fullscreenExpanded = fullscreenExpanded,
            allowExoFallback = canFallbackExo,
            onFallbackToExo = { forceExoFallback = true },
            onOpenExternal = openExternal,
            onToggleControls = onToggleControls,
            onPlayerStateReady = onPlayerStateReady,
            onPlayerStateRemoved = onPlayerStateRemoved,
            modifier = modifier,
        )
    } else {
        ExoBackedPlayer(
            mediaUri = mediaUri,
            httpHeaders = httpHeaders,
            isActivePage = isActivePage,
            isAudio = isAudio,
            showCenterPlayButton = showCenterPlayButton,
            fullscreenExpanded = fullscreenExpanded,
            onOpenExternal = openExternal,
            onToggleControls = onToggleControls,
            onPlayerStateReady = onPlayerStateReady,
            onPlayerStateRemoved = onPlayerStateRemoved,
            modifier = modifier,
        )
    }
}

@Composable
private fun NativeAndroidPlayer(
    mediaUri: Uri,
    httpHeaders: Map<String, String>,
    isActivePage: Boolean,
    isAudio: Boolean,
    showCenterPlayButton: Boolean,
    fullscreenExpanded: Boolean,
    allowExoFallback: Boolean,
    onFallbackToExo: () -> Unit,
    onOpenExternal: () -> Unit,
    onToggleControls: () -> Unit,
    onPlayerStateReady: ((NexoraPlayerState) -> Unit)?,
    onPlayerStateRemoved: ((NexoraPlayerState) -> Unit)?,
    modifier: Modifier,
) {
    val ctx = LocalContext.current
    val t = Nx.tokens
    var activeMediaPlayer by remember(mediaUri) { mutableStateOf<MediaPlayer?>(null) }
    var videoViewRef by remember(mediaUri) { mutableStateOf<VideoView?>(null) }
    var errorMsg by remember(mediaUri) { mutableStateOf<String?>(null) }

    val playerState = remember(mediaUri, isAudio) {
        NexoraPlayerState(
            engineLabel = if (isAudio) "MediaPlayer" else "VideoView",
            onTogglePlayPause = {
                if (isAudio) {
                    val mp = activeMediaPlayer ?: return@NexoraPlayerState
                    runCatching { if (mp.isPlaying) mp.pause() else mp.start() }
                } else {
                    val vv = videoViewRef ?: return@NexoraPlayerState
                    runCatching { if (vv.isPlaying) vv.pause() else vv.start() }
                }
            },
            onToggleMute = { mute ->
                val vol = if (mute) 0f else 1f
                runCatching { activeMediaPlayer?.setVolume(vol, vol) }
            },
            onSeekTo = { ms ->
                if (isAudio) runCatching { activeMediaPlayer?.seekTo(ms.toInt()) }
                else runCatching { videoViewRef?.seekTo(ms.toInt()) }
            },
        )
    }

    if (isAudio) {
        DisposableEffect(mediaUri, httpHeaders) {
            playerState.isBuffering = true
            val mp = MediaPlayer()
            activeMediaPlayer = mp
            runCatching {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                mp.setDataSource(ctx, mediaUri, httpHeaders)
                mp.isLooping = true
                mp.setOnPreparedListener { prepared ->
                    playerState.isBuffering = false
                    playerState.durationMs = prepared.duration.coerceAtLeast(0).toLong()
                    val vol = if (playerState.muted) 0f else 1f
                    prepared.setVolume(vol, vol)
                    if (isActivePage) {
                        prepared.start()
                        playerState.isPlaying = true
                    }
                }
                mp.setOnErrorListener { _, what, extra ->
                    playerState.isBuffering = false
                    playerState.isPlaying = false
                    errorMsg = "MediaPlayer tidak mendukung format/stream ini ($what/$extra)."
                    playerState.errorMessage = errorMsg
                    true
                }
                mp.prepareAsync()
            }.onFailure {
                playerState.isBuffering = false
                errorMsg = it.message ?: "Gagal membuka audio."
                playerState.errorMessage = errorMsg
            }
            onDispose {
                onPlayerStateRemoved?.invoke(playerState)
                runCatching { mp.stop() }
                runCatching { mp.release() }
                activeMediaPlayer = null
            }
        }
    } else {
        DisposableEffect(Unit) {
            onDispose {
                onPlayerStateRemoved?.invoke(playerState)
                runCatching { videoViewRef?.stopPlayback() }
                activeMediaPlayer = null
                videoViewRef = null
            }
        }
    }

    LaunchedEffect(isActivePage, playerState) {
        if (!isActivePage) {
            if (isAudio) runCatching { activeMediaPlayer?.pause() }
            else runCatching { videoViewRef?.pause() }
            playerState.isPlaying = false
            onPlayerStateRemoved?.invoke(playerState)
        } else {
            onPlayerStateReady?.invoke(playerState)
        }
    }

    LaunchedEffect(playerState, isActivePage, errorMsg) {
        while (isActivePage && errorMsg == null) {
            if (isAudio) {
                activeMediaPlayer?.let { mp ->
                    runCatching {
                        playerState.isPlaying = mp.isPlaying
                        playerState.positionMs = mp.currentPosition.coerceAtLeast(0).toLong()
                        val d = mp.duration
                        if (d > 0) playerState.durationMs = d.toLong()
                    }
                }
            } else {
                videoViewRef?.let { vv ->
                    runCatching {
                        playerState.isPlaying = vv.isPlaying
                        playerState.positionMs = vv.currentPosition.coerceAtLeast(0).toLong()
                        val d = vv.duration
                        if (d > 0) playerState.durationMs = d.toLong()
                    }
                }
            }
            delay(250L)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onTap = { onToggleControls() }) },
        contentAlignment = Alignment.Center,
    ) {
        if (errorMsg != null) {
            PlayerErrorCard(
                message = errorMsg.orEmpty(),
                engineLabel = playerState.engineLabel,
                showFallbackExo = allowExoFallback,
                onFallbackToExo = onFallbackToExo,
                onOpenExternal = onOpenExternal,
            )
        } else if (isAudio) {
            AudioCenterContent(playerState = playerState)
        } else {
            AndroidView(
                factory = { context ->
                    val wrapper = FrameLayout(context).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                    }
                    val vv = VideoView(context).apply {
                        layoutParams = FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            Gravity.CENTER,
                        )
                        setOnPreparedListener { mp ->
                            activeMediaPlayer = mp
                            mp.isLooping = true
                            val vol = if (playerState.muted) 0f else 1f
                            mp.setVolume(vol, vol)
                            playerState.isBuffering = false
                            playerState.durationMs = mp.duration.coerceAtLeast(0).toLong()
                            if (isActivePage) {
                                start()
                                playerState.isPlaying = true
                            }
                        }
                        setOnErrorListener { _, what, extra ->
                            playerState.isBuffering = false
                            playerState.isPlaying = false
                            errorMsg = "VideoView tidak bisa memutar berkas ini ($what/$extra)."
                            playerState.errorMessage = errorMsg
                            true
                        }
                        setOnInfoListener { _, what, _ ->
                            if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) playerState.isBuffering = true
                            if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) playerState.isBuffering = false
                            false
                        }
                        playerState.isBuffering = true
                        setVideoURI(mediaUri, httpHeaders)
                    }
                    videoViewRef = vv
                    wrapper.addView(vv)
                    wrapper
                },
                update = { wrapper ->
                    val vv = wrapper.getChildAt(0) as? VideoView ?: return@AndroidView
                    val lp = vv.layoutParams as? FrameLayout.LayoutParams ?: return@AndroidView
                    val target = if (fullscreenExpanded) FrameLayout.LayoutParams.MATCH_PARENT else FrameLayout.LayoutParams.WRAP_CONTENT
                    if (lp.width != FrameLayout.LayoutParams.MATCH_PARENT || lp.height != target) {
                        lp.width = FrameLayout.LayoutParams.MATCH_PARENT
                        lp.height = target
                        lp.gravity = Gravity.CENTER
                        vv.layoutParams = lp
                    }
                },
                modifier = Modifier.fillMaxSize().testTag("native_video_surface"),
            )

            AnimatedVisibility(
                visible = showCenterPlayButton || !playerState.isPlaying,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                PlayPauseGlassButton(isPlaying = playerState.isPlaying, onClick = playerState::togglePlayPause)
            }
        }

        if (playerState.isBuffering && errorMsg == null) {
            CircularProgressIndicator(color = t.accent, strokeWidth = 3.dp, modifier = Modifier.size(44.dp))
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ExoBackedPlayer(
    mediaUri: Uri,
    httpHeaders: Map<String, String>,
    isActivePage: Boolean,
    isAudio: Boolean,
    showCenterPlayButton: Boolean,
    fullscreenExpanded: Boolean,
    onOpenExternal: () -> Unit,
    onToggleControls: () -> Unit,
    onPlayerStateReady: ((NexoraPlayerState) -> Unit)?,
    onPlayerStateRemoved: ((NexoraPlayerState) -> Unit)?,
    modifier: Modifier,
) {
    val ctx = LocalContext.current
    val t = Nx.tokens
    var errorMsg by remember(mediaUri) { mutableStateOf<String?>(null) }

    val player = remember(mediaUri, httpHeaders) {
        val httpFactory = DefaultHttpDataSource.Factory().apply {
            if (httpHeaders.isNotEmpty()) setDefaultRequestProperties(httpHeaders)
        }
        val dataSourceFactory = DefaultDataSource.Factory(ctx, httpFactory)
        ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                setMediaItem(PlayerMediaItem.fromUri(mediaUri))
                repeatMode = Player.REPEAT_MODE_ONE
                prepare()
                playWhenReady = isActivePage
            }
    }
    val playerState = remember(player) {
        NexoraPlayerState(
            engineLabel = "ExoPlayer",
            onTogglePlayPause = { if (player.isPlaying) player.pause() else player.play() },
            onToggleMute = { mute -> player.volume = if (mute) 0f else 1f },
            onSeekTo = { ms -> player.seekTo(ms.coerceAtLeast(0L)) },
        )
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                playerState.isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                playerState.isBuffering = playbackState == Player.STATE_BUFFERING
                val d = player.duration
                if (d > 0L) playerState.durationMs = d
            }

            override fun onPlayerError(error: PlaybackException) {
                playerState.isBuffering = false
                playerState.isPlaying = false
                errorMsg = error.localizedMessage ?: "ExoPlayer gagal memutar berkas ini."
                playerState.errorMessage = errorMsg
            }
        }
        player.addListener(listener)
        onDispose {
            onPlayerStateRemoved?.invoke(playerState)
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(isActivePage, playerState) {
        if (!isActivePage) {
            player.pause()
            onPlayerStateRemoved?.invoke(playerState)
        } else {
            player.playWhenReady = true
            onPlayerStateReady?.invoke(playerState)
        }
    }

    LaunchedEffect(player, isActivePage) {
        while (isActivePage) {
            playerState.positionMs = player.currentPosition.coerceAtLeast(0L)
            val d = player.duration
            if (d > 0L) playerState.durationMs = d
            delay(250L)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onTap = { onToggleControls() }) },
        contentAlignment = Alignment.Center,
    ) {
        if (errorMsg != null) {
            PlayerErrorCard(
                message = errorMsg.orEmpty(),
                engineLabel = "ExoPlayer",
                showFallbackExo = false,
                onFallbackToExo = {},
                onOpenExternal = onOpenExternal,
            )
        } else if (isAudio) {
            AudioCenterContent(playerState = playerState)
        } else {
            AndroidView(
                factory = { context ->
                    PlayerView(context).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        useController = false
                        this.player = player
                    }
                },
                update = { view ->
                    view.player = player
                    view.resizeMode = if (fullscreenExpanded) {
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                modifier = Modifier.fillMaxSize().testTag("native_video_surface"),
            )

            AnimatedVisibility(
                visible = showCenterPlayButton || !playerState.isPlaying,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                PlayPauseGlassButton(isPlaying = playerState.isPlaying, onClick = playerState::togglePlayPause)
            }
        }

        if (playerState.isBuffering && errorMsg == null) {
            CircularProgressIndicator(color = t.accent, strokeWidth = 3.dp, modifier = Modifier.size(44.dp))
        }
    }
}

@Composable
private fun AudioCenterContent(playerState: NexoraPlayerState) {
    val t = Nx.tokens
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        GlassSurface(modifier = Modifier.size(116.dp), shape = CircleShape, strong = true) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MusicNote, "Audio", tint = t.accent, modifier = Modifier.size(54.dp))
            }
        }
        PlayPauseGlassButton(isPlaying = playerState.isPlaying, onClick = playerState::togglePlayPause)
    }
}

@Composable
private fun PlayPauseGlassButton(isPlaying: Boolean, onClick: () -> Unit) {
    val t = Nx.tokens
    GlassSurface(
        modifier = Modifier.size(64.dp).testTag("video_play_pause"),
        shape = CircleShape,
        strong = true,
        onClick = onClick,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Jeda" else "Putar",
                tint = t.palette.text,
                modifier = Modifier.size(34.dp),
            )
        }
    }
}

@Composable
private fun PlayerErrorCard(
    message: String,
    engineLabel: String,
    showFallbackExo: Boolean,
    onFallbackToExo: () -> Unit,
    onOpenExternal: () -> Unit,
) {
    val t = Nx.tokens
    GlassSurface(
        Modifier.padding(24.dp).fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        strong = true,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(Color(0xFFEF4444).copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.ErrorOutline, null, tint = Color(0xFFEF4444), modifier = Modifier.size(28.dp))
            }
            Text("Gagal memutar dengan $engineLabel", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, textAlign = TextAlign.Center)
            Text(message, color = t.palette.muted, fontSize = 12.sp, textAlign = TextAlign.Center)
            if (showFallbackExo) {
                Button(onClick = onFallbackToExo, modifier = Modifier.fillMaxWidth().testTag("player_fallback_exo_btn")) {
                    Text("Coba dengan ExoPlayer", fontWeight = FontWeight.Bold)
                }
            }
            OutlinedButton(onClick = onOpenExternal, modifier = Modifier.fillMaxWidth().testTag("player_open_external_btn")) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp))
                Text("  Buka dengan aplikasi lain", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
