package com.suki.diary

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.abs

private val ReminderWheelFontSize = 30.sp

@Composable
internal fun ReminderTimePicker(
    hour: Int, minute: Int, remindAtCheckIn: Boolean, timelineMode: TimelineMode?,
    dismiss: () -> Unit, confirm: (Int, Int, Boolean) -> Unit,
) {
    var atCheckIn by rememberSaveable { mutableStateOf(remindAtCheckIn) }
    val hours = rememberLazyListState(initialFirstVisibleItemIndex = 24 * 1_000 + hour.coerceIn(0, 23))
    val minutes = rememberLazyListState(initialFirstVisibleItemIndex = 60 * 1_000 + minute.coerceIn(0, 59))
    val rowHeight = with(LocalDensity.current) { ReminderWheelFontSize.toDp() + 16.dp }
    SukiDialog(
        title = "每日通知时间",
        dismiss = dismiss,
        button = "确定",
        cancelLabel = "取消",
        confirm = {
            if (atCheckIn) confirm(hour, minute, true)
            else confirm(hours.centeredIndex() % 24, minutes.centeredIndex() % 60, false)
        },
    ) {
        Column(Modifier.selectableGroup()) {
            listOf(false to "自定义时间", true to "按打卡时间").forEach { (choice, label) ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(
                            selected = atCheckIn == choice,
                            interactionSource = null,
                            indication = null,
                            role = Role.RadioButton,
                            onClick = { atCheckIn = choice },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = atCheckIn == choice, onClick = null)
                    Text(label, Modifier.padding(start = 10.dp), color = LogInk)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(rowHeight * 3), contentAlignment = Alignment.Center) {
            if (atCheckIn) {
                val detail = when (timelineMode) {
                    TimelineMode.HOURLY -> "每天每个整点提醒一次，包括夜间。"
                    TimelineMode.PERIODS -> timelineMode.startHours().joinToString("、") { "%02d:00".format(it) } +
                        "，每个打卡时段开始时提醒一次。"
                    null -> "同步打卡设置后，会在每个打卡时段开始时提醒一次。"
                }
                Text(
                    detail,
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                    color = LogMuted,
                    fontSize = 13.sp,
                )
            } else {
                Box(Modifier.fillMaxWidth().height(rowHeight).clip(RoundedCornerShape(12.dp)).background(LogPeach))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    TimeWheel(hours, 24, "小时", rowHeight, Modifier.weight(1f))
                    Text(":", color = LogInk, fontSize = ReminderWheelFontSize, fontWeight = FontWeight.Bold)
                    TimeWheel(minutes, 60, "分钟", rowHeight, Modifier.weight(1f))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TimeWheel(state: LazyListState, count: Int, label: String, rowHeight: Dp, modifier: Modifier) {
    val selectedValue by remember(state) { derivedStateOf { state.centeredIndex() } }
    val scope = rememberCoroutineScope()
    val snapBehavior = rememberSnapFlingBehavior(state)
    val nearest = remember(snapBehavior) {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
                val scroll = this
                return with(snapBehavior) { scroll.performFling(0f) }
            }
        }
    }
    LazyColumn(
        modifier.height(rowHeight * 3).semantics { contentDescription = label },
        state = state,
        contentPadding = PaddingValues(vertical = rowHeight),
        flingBehavior = nearest,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(count * 2_001) { index ->
            val active = index == selectedValue
            Box(
                Modifier.fillMaxWidth().height(rowHeight)
                    .clickable(interactionSource = null, indication = null) { scope.launch { state.animateScrollToItem(index) } }
                    .semantics { selected = active },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    (index % count).toString().padStart(2, '0'),
                    color = if (active) LogInk else LogMuted.copy(alpha = .72f),
                    fontSize = ReminderWheelFontSize,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

private fun LazyListState.centeredIndex(): Int {
    val layout = layoutInfo
    val center = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
    return layout.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - center) }?.index
        ?: firstVisibleItemIndex
}
