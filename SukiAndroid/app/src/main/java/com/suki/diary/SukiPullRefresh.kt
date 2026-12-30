package com.suki.diary

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.expm1
import kotlin.math.roundToInt

private const val RefreshThresholdDp = 140f
private const val FollowFingerDp = 24f
private const val SakuraPetalCount = 8
private enum class RefreshPhase { Drag, Refresh, Complete, Reset }

private fun pullGapDp(distanceDp: Float): Float = if (distanceDp <= FollowFingerDp) distanceDp else {
    FollowFingerDp - 80f * expm1(-(distanceDp - FollowFingerDp) / 90f)
}

private fun smoothFraction(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

@Composable
internal fun SukiPullRefresh(
    contentKey: Any, subject: String, enabled: Boolean, refresh: suspend () -> Boolean,
    content: @Composable BoxScope.() -> Unit,
) {
    var dragPx by remember(contentKey) { mutableFloatStateOf(0f) }
    var releasedGapDp by remember(contentKey) { mutableFloatStateOf(0f) }
    var phase by remember(contentKey) { mutableStateOf(RefreshPhase.Drag) }
    val canPull by rememberUpdatedState(enabled)
    val fetch by rememberUpdatedState(refresh)
    val density by rememberUpdatedState(LocalDensity.current.density)
    fun gapDp() = if (phase == RefreshPhase.Drag) pullGapDp(dragPx / density) else releasedGapDp
    val showFlower by remember(contentKey) { derivedStateOf { gapDp() > 0f } }
    val staticContentScroll = rememberScrollableState { 0f }
    val connection = remember(contentKey) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (phase != RefreshPhase.Drag || source != NestedScrollSource.UserInput || available.y >= 0f) {
                    return Offset.Zero
                }
                val change = available.y.coerceAtLeast(-dragPx)
                dragPx += change
                return Offset(0f, change)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!canPull || phase != RefreshPhase.Drag || source != NestedScrollSource.UserInput || available.y <= 0f) {
                    return Offset.Zero
                }
                dragPx += available.y
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (phase != RefreshPhase.Drag || dragPx <= 0f) return Velocity.Zero
                val dragDp = dragPx / density
                releasedGapDp = pullGapDp(dragDp)
                phase = if (canPull && dragDp >= RefreshThresholdDp) RefreshPhase.Refresh else RefreshPhase.Reset
                return Velocity(0f, available.y)
            }
        }
    }

    LaunchedEffect(contentKey, phase) {
        when (phase) {
            RefreshPhase.Drag -> Unit
            RefreshPhase.Refresh -> phase = if (fetch()) RefreshPhase.Complete else RefreshPhase.Reset
            RefreshPhase.Complete, RefreshPhase.Reset -> {
                val complete = phase == RefreshPhase.Complete
                if (complete) delay(300)
                val duration = if (complete) 260 else 210
                animate(releasedGapDp, 0f, animationSpec = tween(duration)) { value, _ -> releasedGapDp = value }
                dragPx = 0f
                phase = RefreshPhase.Drag
            }
        }
    }

    Box(Modifier.fillMaxSize().clipToBounds().nestedScroll(connection).semantics {
        if (canPull && phase == RefreshPhase.Drag) {
            customActions = listOf(CustomAccessibilityAction("刷新$subject") {
                releasedGapDp = pullGapDp(RefreshThresholdDp)
                phase = RefreshPhase.Refresh
                true
            })
        }
    }) {
        Box(Modifier.matchParentSize().scrollable(staticContentScroll, Orientation.Vertical, enabled = enabled)
            .offset { IntOffset(0, gapDp().dp.toPx().roundToInt()) }, content = content)
        if (showFlower) RefreshFlower(contentKey, subject, phase, ::gapDp)
    }
}

@Composable
private fun BoxScope.RefreshFlower(contentKey: Any, subject: String, phase: RefreshPhase, gapDp: () -> Float) {
    val rotation = remember(contentKey) { Animatable(0f) }
    LaunchedEffect(contentKey, phase) {
        when (phase) {
            RefreshPhase.Drag, RefreshPhase.Reset -> rotation.snapTo(0f)
            RefreshPhase.Refresh -> while (true) {
                rotation.animateTo(rotation.value + 360f, tween(750, easing = LinearEasing))
                rotation.snapTo(rotation.value % 360f)
            }
            RefreshPhase.Complete -> rotation.animateTo(rotation.value + 150f, tween(300, easing = LinearEasing))
        }
    }
    val completion by animateFloatAsState(
        if (phase == RefreshPhase.Complete) 1f else 0f, tween(300), label = "flower check",
    )
    Canvas(Modifier.matchParentSize().semantics {
        if (phase == RefreshPhase.Refresh) {
            liveRegion = LiveRegionMode.Polite
            contentDescription = "正在刷新$subject"
        }
    }) {
        val distance = gapDp()
        val gap = distance.dp.toPx().coerceIn(0f, size.height)
        val bloom = ((distance - 12f) / 65f).coerceIn(0f, 1f)
        val center = Offset(size.width / 2f, 42.dp.toPx())
        clipRect(bottom = gap) {
            val petalAlpha = smoothFraction(bloom * 2.2f) * (1f - completion)
            repeat(SakuraPetalCount) { index ->
                val opening = smoothFraction((bloom - (index % 4) * .055f) / .77f) * (1f - completion)
                val angle = rotation.value + 22.5f + index * 45f - 5f * (1f - opening)
                rotate(angle, center) {
                    translate(center.x, center.y) {
                        drawSakuraPetal(opening, petalAlpha)
                    }
                }
            }
            rotate(rotation.value, center) {
                drawSakuraCenter(center, smoothFraction(distance / 28f) * (1f - completion))
            }
            if (completion > 0f) {
                val check = Path().apply {
                    moveTo(center.x - 7.dp.toPx(), center.y)
                    lineTo(center.x - 2.dp.toPx(), center.y + 5.dp.toPx())
                    lineTo(center.x + 8.dp.toPx(), center.y - 6.dp.toPx())
                }
                drawPath(check, Color(0xFF507754), alpha = smoothFraction((completion - .44f) / .56f),
                    style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
            }
        }
    }
}

private fun DrawScope.drawSakuraPetal(opening: Float, alpha: Float) {
    if (alpha <= 0f) return
    val unit = .35.dp.toPx()
    val stretch = .42f + .58f * opening
    fun x(value: Int) = value * unit * .83f * stretch
    // The inner tip stays away from the flower center even as the petals fold.
    fun y(value: Int) = -(25 + (value - 25) * stretch) * unit
    val shape = Path().apply {
        moveTo(0f, y(25))
        cubicTo(x(-5), y(36), x(-20), y(56), x(-20), y(72))
        cubicTo(x(-20), y(85), x(-12), y(94), x(-6), y(92))
        cubicTo(x(-3), y(91), 0f, y(85), 0f, y(84))
        cubicTo(x(1), y(85), x(5), y(91), x(8), y(92))
        cubicTo(x(15), y(92), x(22), y(83), x(21), y(70))
        cubicTo(x(21), y(54), x(7), y(34), 0f, y(25))
        close()
    }
    drawPath(shape, Brush.verticalGradient(
        0f to Color(0xFFFFFBFE), .5f to Color(0xFFFFE0EB), 1f to Color(0xFFF5A4C1),
        startY = y(92), endY = y(25),
    ), alpha = alpha)
    drawPath(shape, Color(0xFFC36B91), alpha = alpha * .82f,
        style = Stroke(.55.dp.toPx()))
    val veins = Path().apply {
        moveTo(0f, y(35))
        quadraticTo(x(-3), y(53), x(-1), y(72))
        moveTo(0f, y(36))
        quadraticTo(x(-3), y(52), x(-11), y(61))
        moveTo(0f, y(36))
        quadraticTo(x(4), y(51), x(10), y(60))
    }
    drawPath(veins, Color(0xFFD6839E), alpha = alpha * opening * .76f,
        style = Stroke(.45.dp.toPx(), cap = StrokeCap.Round))
}

private fun DrawScope.drawSakuraCenter(center: Offset, alpha: Float) {
    if (alpha <= 0f) return
    val radius = 4.65.dp.toPx()
    drawCircle(Color(0xFFFAE8F1), radius, center, alpha = alpha)
    drawCircle(Color(0xFFD891AD), radius, center, alpha = alpha, style = Stroke(.48.dp.toPx()))
    repeat(8) { index ->
        rotate(index * 45f, center) {
            val tip = center - Offset(0f, (if (index % 2 == 0) 3.2.dp else 2.55.dp).toPx())
            drawLine(Color(0xFFC36B91), center, tip, .40.dp.toPx(), StrokeCap.Round, alpha = alpha)
            drawCircle(Color(0xFFCF85A1), .64.dp.toPx(), tip, alpha = alpha)
        }
    }
    drawCircle(Color(0xFFD27E9E), 1.15.dp.toPx(), center, alpha = alpha)
}
