package com.suki.diary

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

import android.graphics.Bitmap
import android.net.Uri
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import kotlinx.coroutines.withContext
import java.io.File

const val VideoFrameRatio = 16f / 9
private val FrameBlack = Color(0xFF211C1A)

@Composable
internal fun BoxScope.VideoCover(file: File?) {
    val bitmap by produceState<Bitmap?>(null, file?.absolutePath) {
        value = file?.let { withContext(Dispatchers.IO) { landscapeFrame(it) } }
    }
    Box(Modifier.matchParentSize().background(FrameBlack)) {
        bitmap?.let { Image(it.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop) }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color(0x66000000), Color.Transparent, Color(0x66000000)))))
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
    coverContent: @Composable BoxScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val currentFailure by rememberUpdatedState(failed)
    var opened by remember(file) { mutableStateOf(startPlaying) }
    var playRequested by remember(file) { mutableStateOf(startPlaying) }
    var loading by remember(file) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val player = remember(file, opened) {
        if (file != null && opened) ExoPlayer.Builder(context).build() else null
    }
    val lifecycle = if (player != null) LocalLifecycleOwner.current.lifecycle else null
    var aspect by remember(player) { mutableFloatStateOf(VideoFrameRatio) }
    var rendered by remember(player) { mutableStateOf(false) }

    DisposableEffect(player, lifecycle) {
        if (player == null || lifecycle == null || file == null) return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                }
            }
            override fun onRenderedFirstFrame() { rendered = true }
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
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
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
    SideEffect { player?.volume = if (muted) 0f else 1f }

    if (player != null) {
        BoxWithConstraints(Modifier.matchParentSize().background(FrameBlack), contentAlignment = Alignment.Center) {
            val turn = rotatePortrait && aspect < 1f
            val landscapeAspect = if (turn) 1f / aspect else aspect
            val width = maxOf(maxWidth, maxHeight * landscapeAspect)
            val height = width / landscapeAspect
            key(player) {
                AndroidView(
                    factory = { TextureView(it).apply { player.setVideoTextureView(this) } },
                    modifier = Modifier.requiredSize(if (turn) height else width, if (turn) width else height)
                        .graphicsLayer { rotationZ = if (turn) PortraitTurnDegrees else 0f },
                )
            }
        }
    }
    // Keep the existing cover over the video surface while the decoder prepares its first frame.
    if (!rendered) {
        VideoCover(file.takeIf { rotatePortrait })
        coverContent()
    }
    fun play() {
        onPlay()
        opened = true
        playRequested = true
    }
    val label = if (active && playRequested) "暂停视频" else "播放视频"
    Box(
        Modifier.matchParentSize().press({
            when {
                loading -> Unit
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
    )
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
