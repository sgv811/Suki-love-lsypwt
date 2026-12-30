package com.suki.diary

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred

internal class BackgroundFrame(val bitmap: Bitmap?)

internal class BackgroundSwap(val frame: BackgroundFrame) {
    val reveal = Animatable(.08f)
    val firstFrame = CompletableDeferred<Unit>()
}

internal class BackgroundTransition(initial: BackgroundFrame?) {
    var base by mutableStateOf(initial)
        private set
    var swap by mutableStateOf<BackgroundSwap?>(null)
        private set
    private var desired: BackgroundFrame? = null

    fun show(bitmap: Bitmap?) {
        desired = BackgroundFrame(bitmap)
        if (base == null) base = desired
        if (swap?.firstFrame?.isCompleted != true) queueDesired()
    }

    fun firstFrameDrawn(frame: BackgroundSwap) {
        if (swap === frame && !frame.firstFrame.isCompleted) frame.firstFrame.complete(Unit)
    }

    suspend fun finish(frame: BackgroundSwap) {
        frame.firstFrame.await()
        withFrameNanos { }
        frame.reveal.animateTo(1f, animationSpec = tween(700, easing = LinearOutSlowInEasing))
        base = frame.frame
        queueDesired()
    }

    private fun queueDesired() {
        val frame = desired ?: return
        val pending = swap
        if (base?.bitmap === frame.bitmap) swap = null
        else if (pending == null || pending.frame.bitmap !== frame.bitmap) swap = BackgroundSwap(frame)
    }
}

@Composable
internal fun rememberBackgroundTransition(owner: Any?, bitmap: Bitmap?, ready: Boolean): BackgroundTransition {
    val transition = remember(owner) { BackgroundTransition(if (ready) BackgroundFrame(bitmap) else null) }
    LaunchedEffect(transition, bitmap, ready) {
        if (ready) transition.show(bitmap)
    }
    val swap = transition.swap
    LaunchedEffect(transition, swap) {
        if (swap != null) transition.finish(swap)
    }
    return transition
}

@Composable
internal fun BoxScope.WipingBackground(
    transition: BackgroundTransition, visible: Boolean, default: @Composable BoxScope.() -> Unit,
) {
    transition.base?.let { base ->
        Box(Modifier.matchParentSize()) { BackgroundFrameImage(base, default) }
    }
    transition.swap?.let { swap ->
        Box(Modifier.matchParentSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val progress = swap.reveal.value
                if (size.height > 0f && size.width > 0f) {
                    if (progress < 1f) {
                        val feather = minOf(12.dp.toPx(), size.height * .10f)
                        val edge = (size.height + feather) * progress
                        drawRect(
                            brush = Brush.verticalGradient(
                                listOf(Color.Black, Color.Transparent),
                                startY = (edge - feather).coerceAtLeast(0f),
                                endY = edge,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                    if (visible) transition.firstFrameDrawn(swap)
                }
            },
        ) {
            BackgroundFrameImage(swap.frame, default)
        }
    }
}

@Composable
private fun BoxScope.BackgroundFrameImage(frame: BackgroundFrame, default: @Composable BoxScope.() -> Unit) {
    val bitmap = frame.bitmap
    if (bitmap == null) default()
    else Image(remember(bitmap) { bitmap.asImageBitmap() }, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
}
