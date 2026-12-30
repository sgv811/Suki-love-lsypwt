package com.suki.diary

import android.graphics.Rect
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt

private val MenuShape = RoundedCornerShape(18.dp)
private val MenuFill = Color(0xFFFFFAF6)
private val MenuTriggerFill = Color(0xFFFFF6EF)
private val MenuOutline = Color(0xFFFFFCF9)
private val MenuDivider = Color(0xFFF1D8CC)
private val MenuInk = Color(0xFF4D392F)
private val MenuShadow = Color(0xFFAA6247).copy(alpha = .48f)
private val MenuMaxHeight = 240.dp

@Composable
internal fun FloatingOptionMenu(
    expanded: Boolean,
    options: List<String>,
    dismiss: () -> Unit,
    choose: (Int) -> Unit,
    focusable: Boolean = false,
    modifier: Modifier = Modifier.fillMaxWidth(),
    minMenuWidth: Dp = 156.dp,
    rowHeight: Dp = 46.dp,
    alignEnd: Boolean = false,
    leadingIcon: (@Composable (Int) -> Unit)? = null,
    anchor: @Composable () -> Unit,
) {
    if (LocalInspectionMode.current) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
            anchor()
            if (expanded && options.isNotEmpty()) OptionMenuSurface(
                options, choose, true, if (alignEnd) Modifier.width(minMenuWidth) else Modifier.fillMaxWidth(),
                MenuMaxHeight, rowHeight, leadingIcon,
            )
        }
        return
    }
    val visibility = remember { MutableTransitionState(false) }
    visibility.targetState = expanded && options.isNotEmpty()
    var anchorWidth by remember { mutableIntStateOf(0) }
    var roomBelow by remember { mutableIntStateOf(0) }
    var roomAbove by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val hostView = LocalView.current
    val visibleFrame = remember { Rect() }
    val gap = with(density) { 8.dp.roundToPx() }
    val desiredHeight = with(density) {
        minOf(MenuMaxHeight, rowHeight * options.size + 12.dp + 1.dp * (options.size - 1).coerceAtLeast(0)).roundToPx()
    }
    val opensAbove = roomBelow < desiredHeight && roomAbove > roomBelow
    val position = remember(gap, opensAbove, alignEnd) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val alignRight = alignEnd == (layoutDirection == LayoutDirection.Ltr)
                val x = if (alignRight) anchorBounds.right - popupContentSize.width else anchorBounds.left
                val y = if (opensAbove) anchorBounds.top - gap - popupContentSize.height else anchorBounds.bottom + gap
                return IntOffset(x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)), y)
            }
        }
    }
    Box(modifier.onGloballyPositioned { coordinates ->
        anchorWidth = coordinates.size.width
        hostView.getWindowVisibleDisplayFrame(visibleFrame)
        val top = coordinates.positionOnScreen().y
        if (top.isFinite()) {
            roomBelow = visibleFrame.bottom - top.roundToInt() - coordinates.size.height - gap
            roomAbove = top.roundToInt() - visibleFrame.top - gap
        }
    }) {
        anchor()
        if (anchorWidth > 0 && (visibility.currentState || visibility.targetState || !visibility.isIdle)) {
            Popup(position, onDismissRequest = dismiss,
                properties = PopupProperties(focusable = focusable)) {
                val edge = if (opensAbove) Alignment.Bottom else Alignment.Top
                AnimatedVisibility(
                    visibleState = visibility,
                    enter = expandVertically(tween(270, easing = FastOutSlowInEasing), expandFrom = edge) +
                        fadeIn(tween(200, easing = FastOutSlowInEasing)),
                    exit = shrinkVertically(tween(220, easing = FastOutSlowInEasing), shrinkTowards = edge) +
                        fadeOut(tween(180, easing = FastOutSlowInEasing)),
                ) {
                    val availableHeight = if (opensAbove) roomAbove else roomBelow
                    OptionMenuSurface(
                        options, choose, expanded,
                        Modifier.width(with(density) { maxOf(anchorWidth.toDp(), minMenuWidth) }),
                        with(density) { availableHeight.toDp().coerceIn(rowHeight, MenuMaxHeight) }, rowHeight, leadingIcon,
                    )
                }
            }
        }
    }
}

@Composable
private fun OptionMenuSurface(
    options: List<String>, choose: (Int) -> Unit, enabled: Boolean, modifier: Modifier, height: Dp, rowHeight: Dp,
    leadingIcon: (@Composable (Int) -> Unit)?,
) {
    Column(modifier.shadow(8.dp, MenuShape, clip = false, ambientColor = MenuShadow, spotColor = MenuShadow)
        .clip(MenuShape).background(MenuFill).border(1.dp, MenuOutline, MenuShape)
        .heightIn(max = height).verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
        options.forEachIndexed { index, label ->
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 2.dp), color = MenuDivider)
            Row(
                Modifier.fillMaxWidth().press({ choose(index) }, enabled = enabled, showIndication = false)
                    .heightIn(min = rowHeight).padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                leadingIcon?.invoke(index)
                Text(label, color = MenuInk, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun DropdownTrigger(
    label: String, expanded: Boolean, click: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
) {
    Row(
        modifier.heightIn(min = 44.dp)
            .shadow(5.dp, MenuShape, clip = false, ambientColor = MenuShadow, spotColor = MenuShadow)
            .clip(MenuShape).background(MenuTriggerFill).border(1.dp, MenuOutline, MenuShape)
            .press(click, enabled = enabled, showIndication = false).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(label, Modifier.weight(1f), color = MenuInk, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        LogIcon(R.drawable.log_chevron, MenuInk, Modifier.size(12.dp)
            .graphicsLayer { rotationZ = if (expanded) 180f else 0f })
    }
}
