package com.suki.diary

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

import android.graphics.Bitmap
import android.net.Uri
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

const val VideoFrameRatio = 16f / 9
internal const val PortraitVideoFrameRatio = 9f / 16
private val FrameBlack = Color(0xFF211C1A)

@Composable
internal fun BoxScope.VideoCover(
    file: File?, portrait: Boolean = false, shade: Boolean = true, loadThumbnail: (suspend (File) -> Bitmap?)? = null,
) {
    val thumbnailLoader by rememberUpdatedState(loadThumbnail)
    var bitmap by remember(file, portrait) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(file, portrait, loadThumbnail != null) {
        if (file == null || bitmap != null) return@LaunchedEffect
        val local = withContext(Dispatchers.IO) {
            if (!file.isFile) null else if (portrait) orientedVideoFrame(file) else landscapeFrame(file)
        }
        val loaded = local ?: try {
            val thumbnail = thumbnailLoader?.invoke(file)
            if (portrait) thumbnail else thumbnail?.asLandscapeFrame()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (loaded != null) bitmap = loaded
    }
    val coverImage = remember(bitmap) { bitmap?.asImageBitmap() }
    Box(Modifier.matchParentSize().background(FrameBlack)) {
        coverImage?.let { Image(it, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop) }
        if (shade) Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            listOf(Color(0x66000000), Color.Transparent, Color(0x66000000)),
        )))
    }
}

@Composable
fun BoxScope.VideoPreview(
    file: File?,
    muted: Boolean = false,
    active: Boolean = true,
    onPlay: () -> Unit = {},
    failed: () -> Unit,
    loadMissing: (suspend (File) -> Unit)? = null,
    startPlaying: Boolean = false,
    rotatePortrait: Boolean = true,
    portraitTurnDegrees: Float = PortraitTurnDegrees,
    remoteSource: Uri? = null,
    localPortraitCover: Boolean = false,
    loadThumbnail: (suspend (File) -> Bitmap?)? = null,
    showProgress: Boolean = false,
    showPlayIcon: Boolean = false,
    loop: Boolean = false,
    tapToToggle: Boolean = true,
    shadeCover: Boolean = true,
    coverContent: @Composable BoxScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val currentFailure by rememberUpdatedState(failed)
    var opened by remember(file, remoteSource) { mutableStateOf(startPlaying) }
    var playRequested by remember(file, remoteSource) { mutableStateOf(startPlaying) }
    var loading by remember(file) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val player = remember(file, remoteSource, opened) {
        if ((file != null || remoteSource != null) && opened) ExoPlayer.Builder(context).build() else null
    }
    val lifecycle = if (player != null) LocalLifecycleOwner.current.lifecycle else null
    var aspect by remember(player) { mutableFloatStateOf(VideoFrameRatio) }
    var rendered by remember(player) { mutableStateOf(false) }
    var playing by remember(player) { mutableStateOf(false) }

    DisposableEffect(player, lifecycle) {
        if (player == null || lifecycle == null) return@DisposableEffect onDispose { }
        val source = remoteSource ?: file?.let(Uri::fromFile) ?: return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                }
            }
            override fun onRenderedFirstFrame() { rendered = true }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    playRequested = false
                    player.pause()
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                playRequested = false
                opened = false
                currentFailure()
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                playRequested = false
                player.pause()
            }
        }
        lifecycle.addObserver(observer)
        player.addListener(listener)
        player.setMediaItem(MediaItem.fromUri(source))
        player.prepare()
        onDispose {
            lifecycle.removeObserver(observer)
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(player, active, playRequested) {
        if (player == null) return@LaunchedEffect
        if (active && playRequested) {
            if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
            player.play()
        } else {
            player.pause()
            if (!active) playRequested = false
        }
    }
    LaunchedEffect(active, tapToToggle) {
        if (active && !tapToToggle) playRequested = true
    }
    SideEffect {
        player?.volume = if (muted) 0f else 1f
        player?.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    val progressVisible = showProgress && active && player != null && rendered
    if (player != null) {
        BoxWithConstraints(
            Modifier.matchParentSize().padding(bottom = if (progressVisible) 4.dp else 0.dp)
                .clipToBounds().background(FrameBlack),
            contentAlignment = Alignment.Center,
        ) {
            val turn = rotatePortrait && aspect < 1f
            val landscapeAspect = if (turn) 1f / aspect else aspect
            val width = maxOf(maxWidth, maxHeight * landscapeAspect)
            val height = width / landscapeAspect
            key(player) {
                AndroidView(
                    factory = { TextureView(it).apply { player.setVideoTextureView(this) } },
                    modifier = Modifier.requiredSize(if (turn) height else width, if (turn) width else height)
                        .graphicsLayer { rotationZ = if (turn) portraitTurnDegrees else 0f },
                )
            }
        }
    }
    // Keep the existing cover over the video surface while the decoder prepares its first frame.
    if (!rendered) {
        VideoCover(
            file.takeIf { rotatePortrait || localPortraitCover },
            portrait = localPortraitCover, loadThumbnail = loadThumbnail, shade = shadeCover,
        )
        coverContent()
    }
    fun play() {
        onPlay()
        opened = true
        playRequested = true
    }
    val label = if (active && playRequested) "暂停视频" else "播放视频"
    if (tapToToggle) Box(
        Modifier.matchParentSize().press({
            when {
                loading -> Unit
                remoteSource != null -> if (active && playRequested) playRequested = false else play()
                file == null || !file.isFile || file.length() < 16 -> {
                    if (file == null || loadMissing == null) failed()
                    else scope.launch {
                        loading = true
                        try {
                            loadMissing(file)
                            play()
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            currentFailure()
                        } finally {
                            loading = false
                        }
                    }
                }
                active && playRequested -> playRequested = false
                else -> play()
            }
        }).semantics { onClick(label, action = null) },
        contentAlignment = Alignment.Center,
    ) {
        if (showPlayIcon && !playRequested) VideoPlayTriangle()
    }
    if (progressVisible && player != null) {
        val progress by produceState(0f, player, playing) {
            do {
                val duration = player.duration
                value = if (duration > 0) (player.currentPosition.toFloat() / duration).coerceIn(0f, 1f) else 0f
                if (playing) delay(100)
            } while (playing)
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
            color = Color(0xFF409B62), trackColor = Color(0xFF294032),
            strokeCap = StrokeCap.Butt, gapSize = 0.dp, drawStopIndicator = {},
        )
    }
}

@Composable
internal fun VideoPlayTriangle() {
    Canvas(Modifier.size(26.dp)) {
        val triangle = Path().apply {
            moveTo(size.width * .24f, size.height * .10f)
            quadraticTo(size.width * .24f, size.height * .01f, size.width * .33f, size.height * .06f)
            lineTo(size.width * .89f, size.height * .43f)
            quadraticTo(size.width, size.height * .5f, size.width * .89f, size.height * .57f)
            lineTo(size.width * .33f, size.height * .94f)
            quadraticTo(size.width * .24f, size.height * .99f, size.width * .24f, size.height * .90f)
            close()
        }
        drawPath(triangle, ColorWhite)
    }
}

@Composable
fun VideoControl(label: String, symbol: String, modifier: Modifier = Modifier, diameter: Dp = 44.dp, click: () -> Unit) {
    Box(
        modifier.size(44.dp).clip(CircleShape).press(click).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(diameter).clip(CircleShape).background(Color(0xEEFFF4E2)).border(1.dp, Color(0xFF8B6650), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(symbol, color = Ink, fontSize = if (symbol.length == 1) 15.sp else 10.sp, fontWeight = FontWeight.Medium)
        }
    }
}
