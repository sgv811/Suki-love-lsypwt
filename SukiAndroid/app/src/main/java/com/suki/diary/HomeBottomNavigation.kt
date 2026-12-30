package com.suki.diary

import androidx.compose.animation.animateColor
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

internal enum class HomeTab(val label: String, val icon: Int) {
    Home("首页", R.drawable.log_home),
    Space("情侣空间", R.drawable.log_heart),
    Log("打卡视频", R.drawable.log_camera),
    Profile("主页", R.drawable.log_profile),
}

private const val TabMotionDuration = 400
private val LeadingEdgeSpring = spring<Float>(dampingRatio = .70f, stiffness = 500f, visibilityThreshold = .008f)
private val TrailingEdgeSpring = spring<Float>(dampingRatio = .78f, stiffness = 210f, visibilityThreshold = .008f)

@Composable
internal fun BoxScope.SlidingSelectionIndicator(
    index: Int,
    slots: Int,
    color: Color,
    gradientEnd: Color? = null,
    wide: Boolean = false,
) {
    val motion = updateTransition(index, label = "selection")
    val startEdge by motion.animateFloat(
        transitionSpec = { if (targetState < initialState) LeadingEdgeSpring else TrailingEdgeSpring },
        label = "capsule start",
    ) { it.toFloat() }
    val endEdge by motion.animateFloat(
        transitionSpec = { if (targetState > initialState) LeadingEdgeSpring else TrailingEdgeSpring },
        label = "capsule end",
    ) { it.toFloat() }
    Canvas(Modifier.matchParentSize()) {
        val slotWidth = size.width / slots
        val capsuleWidth = if (wide) slotWidth * .96f else minOf(108.dp.toPx(), slotWidth * .91f)
        val spread = abs(endEdge - startEdge)
        val height = (size.height - 8.dp.toPx()) * (1f - (spread * .42f).coerceAtMost(.18f))
        val start = (minOf(startEdge, endEdge) + .5f) * slotWidth - capsuleWidth / 2f
        val width = capsuleWidth + spread * slotWidth
        val left = if (layoutDirection == LayoutDirection.Ltr) start else size.width - start - width
        val top = (size.height - height) / 2f
        val position = Offset(left, top)
        val bounds = Size(width, height)
        val corner = CornerRadius(if (wide) minOf(22.dp.toPx(), height * .38f) else height / 2f)
        if (gradientEnd == null) {
            drawRoundRect(color, position, bounds, corner)
        } else {
            drawRoundRect(Brush.linearGradient(listOf(color, gradientEnd), position, position + Offset(width, height)),
                position, bounds, corner)
        }
    }
}

internal fun homeTabTransition(direction: Int, distance: Int) =
    (fadeIn(tween(180, easing = LinearOutSlowInEasing), initialAlpha = .82f) +
        slideInHorizontally(tween(210, easing = FastOutSlowInEasing)) { direction * distance })
        .togetherWith(ExitTransition.None)

@Composable
internal fun HomeNavigationLayout(
    selectedTab: HomeTab?,
    onSelect: (HomeTab) -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = Paper,
    content: @Composable BoxScope.(IntSize) -> Unit,
) {
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var bottomBarSize by remember { mutableStateOf(IntSize.Zero) }
    Scaffold(
        modifier = modifier.onSizeChanged { viewport = it },
        containerColor = containerColor,
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            HomeBottomNavigation(
                selectedTab ?: HomeTab.Home,
                onSelect,
                Modifier.layout { measurable, constraints ->
                    val bar = measurable.measure(constraints)
                    // Keep the home viewport measurable while a page hides the tab bar.
                    layout(bar.width, if (selectedTab != null) bar.height else 0) {
                        if (selectedTab != null) bar.placeRelative(0, 0)
                    }
                }.onSizeChanged { bottomBarSize = it },
            )
        },
    ) { padding ->
        val homeSize = if (bottomBarSize.height > 0) {
            IntSize(viewport.width, (viewport.height - bottomBarSize.height).coerceAtLeast(0))
        } else IntSize.Zero
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) { content(homeSize) }
    }
}

@Composable
private fun HomeBottomNavigation(selectedTab: HomeTab, onSelect: (HomeTab) -> Unit, modifier: Modifier) {
    val motion = updateTransition(selectedTab, label = "home tabs")

    Box(modifier.fillMaxWidth().padding(start = 11.dp, end = 11.dp, bottom = 14.dp),
        contentAlignment = Alignment.Center) {
        Box(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().logPanel(22.dp, 9.dp)
                .padding(horizontal = 6.dp, vertical = 3.dp),
        ) {
            SlidingSelectionIndicator(selectedTab.ordinal, HomeTab.entries.size, Color(0xFFF9D6BC))
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup()) {
                HomeTab.entries.forEach { tab ->
                    val labelColor by motion.animateColor(
                        transitionSpec = { tween(durationMillis = 240, delayMillis = if (targetState == tab) 45 else 0) },
                        label = "${tab.label} color",
                    ) { if (it == tab) LogOrange else LogControlInk }
                    val iconScale by motion.animateFloat(
                        transitionSpec = {
                            if (targetState == tab) {
                                keyframes {
                                    durationMillis = TabMotionDuration
                                    .94f at 0 using FastOutSlowInEasing
                                    .82f at 75 using LinearOutSlowInEasing
                                    1.09f at 180 using FastOutSlowInEasing
                                    .98f at 275 using FastOutSlowInEasing
                                }
                            } else {
                                spring(dampingRatio = .85f, stiffness = 500f)
                            }
                        },
                        label = "${tab.label} icon scale",
                    ) { if (it == tab) 1f else .94f }

                    Column(
                        Modifier.weight(1f).heightIn(min = 64.dp).fillMaxHeight().clip(CircleShape)
                            .selectable(
                                selected = selectedTab == tab, role = Role.Tab,
                                interactionSource = null, indication = null, onClick = { onSelect(tab) },
                            )
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        LogIcon(tab.icon, labelColor, Modifier.size(27.dp).graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        })
                        Spacer(Modifier.height(3.dp))
                        Text(tab.label, color = labelColor, maxLines = 1, fontSize = 13.sp,
                            lineHeight = 16.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}
