package com.suki.diary

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

@Composable
internal fun HomeScreen(
    onSettings: () -> Unit,
    background: BackgroundTransition = rememberBackgroundTransition(null, null, true),
    backgroundLoading: Boolean = false,
    visible: Boolean = true,
) {
    Box(Modifier.fillMaxSize().clipToBounds().background(Paper)) {
        if (!backgroundLoading) {
            WipingBackground(background, visible) {
                Image(
                    painterResource(R.drawable.suki_home_memories), contentDescription = null,
                    modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop,
                )
            }
        }
        Spacer(Modifier.fillMaxWidth().height(96.dp)
            .background(Brush.verticalGradient(listOf(Paper.copy(alpha = .7f), Color.Transparent))))
        Box(
            Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 16.dp)
                .size(44.dp).press(onSettings).logPanel(15.dp, 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            LogIcon(R.drawable.log_settings, LogControlInk, Modifier.size(25.dp), label = "打开设置")
        }
    }
}

@Composable
fun Avatar(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier.size(32.dp).clip(CircleShape).background(color).border(1.4.dp, Ink, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = 12.sp, color = Ink, fontWeight = FontWeight.SemiBold) }
}

@Composable
internal fun SpaceScreen(
    album: () -> Unit = {},
    background: Bitmap? = null, backgroundUpdating: Boolean = false, changeBackground: ((Bitmap?, Long) -> Unit)? = null,
    connectLabel: String? = null, connect: (() -> Unit)? = null,
    backgroundLoading: Boolean = false,
    celebrateAnniversary: () -> Unit = {},
    backgroundRevision: Long = 0L,
    backgroundOwner: Any? = null,
    backgroundTransition: BackgroundTransition = rememberBackgroundTransition(backgroundOwner, background, !backgroundLoading),
    visible: Boolean = true,
    paired: Boolean = false,
    myAvatar: Bitmap? = null,
    partnerAvatar: Bitmap? = null,
) {
    var cropSource by rememberSaveable(backgroundOwner) { mutableStateOf<Uri?>(null) }
    var showBackgroundOptions by rememberSaveable(backgroundOwner) { mutableStateOf(false) }
    var editRevision by rememberSaveable(backgroundOwner) { mutableStateOf(0L) }
    var bannerSize by remember { mutableStateOf(IntSize.Zero) }
    val picker = if (changeBackground != null) {
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) cropSource = uri
        }
    } else null
    val canEditBackground = picker != null && !backgroundLoading && !backgroundUpdating
    val haptics = LocalHapticFeedback.current
    val openBackgroundOptions = {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        editRevision = backgroundRevision
        showBackgroundOptions = true
    }
    val bannerGesture = if (canEditBackground) {
        Modifier.pointerInput(haptics, backgroundRevision) {
            detectTapGestures(onLongPress = { openBackgroundOptions() })
        }.semantics {
            onLongClick(label = "设置情侣空间背景") { openBackgroundOptions(); true }
        }
    } else Modifier
    if (showBackgroundOptions && picker != null && changeBackground != null) {
        BackgroundOptionsDialog("情侣空间背景", background != null, dismiss = { showBackgroundOptions = false },
            choose = {
                showBackgroundOptions = false
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            restoreDefault = { showBackgroundOptions = false; changeBackground(null, editRevision) },
        )
    }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val bannerHeight = minOf(maxWidth / 1.6f, maxHeight * .55f, 285.dp)
        val source = cropSource
        if (source != null && changeBackground != null && bannerSize.width > 0 && bannerSize.height > 0) {
            BackgroundCropDialog(source, bannerSize, { cropSource = null }) { changeBackground(it, editRevision) }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().height(bannerHeight).clipToBounds().onSizeChanged { bannerSize = it }) {
                Box(Modifier.matchParentSize().then(bannerGesture)) {
                    if (backgroundLoading) {
                        Spacer(Modifier.matchParentSize().loadingFill())
                    } else {
                        WipingBackground(backgroundTransition, visible) {
                            Image(
                                painterResource(R.drawable.suki_space_memories), contentDescription = null,
                                modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop,
                            )
                            val bannerTop = Color(0xFFFFE9DE)
                            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                                0f to bannerTop,
                                .12f to bannerTop.copy(alpha = .08f),
                                .77f to Color.Transparent,
                                1f to Color(0xFFFCF2EE),
                            )))
                        }
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(start = 13.dp, end = 13.dp, top = 9.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Sticker(R.drawable.space_couple_hearts, Modifier.size(38.dp))
                    Text("情侣空间", Modifier.weight(1f), color = LogInk, fontWeight = FontWeight.Bold,
                        fontSize = 25.sp, lineHeight = 31.sp)
                    if (paired) {
                        Spacer(Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy((-5).dp)) {
                            AvatarThumbnail(myAvatar, Modifier.size(30.dp), "我的头像")
                            AvatarThumbnail(partnerAvatar, Modifier.size(30.dp), "对方的头像")
                        }
                    }
                    if (connectLabel != null && connect != null) {
                        Primary(connectLabel, connect, quiet = true)
                    }
                }
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SpaceShortcut(SpaceDestination.Album, Modifier.weight(1f).fillMaxHeight(), album)
                    SpaceShortcut(SpaceDestination.Anniversary, Modifier.weight(1f).fillMaxHeight(), celebrateAnniversary)
                }
            }
        }
        if (backgroundUpdating) Box(Modifier.align(Alignment.Center)) { SukiNotice("正在处理情侣空间背景…") }
    }
}

@Composable
@OptIn(FlowPreview::class)
fun ChatScreen(
    profile: AppProfile?,
    days: Map<LocalDate, Day>,
    selectedDate: LocalDate,
    onDate: (LocalDate) -> Unit,
    onMonth: (YearMonth) -> Unit,
    onScrollState: (Boolean) -> Unit,
    back: () -> Unit,
    recordedDates: Set<LocalDate> = emptySet(),
    openDiary: (() -> Unit)? = null,
    networkAvailable: Boolean = true,
) {
    val anchorMonthKey = rememberSaveable(profile?.userId, profile?.coupleId) { YearMonth.from(selectedDate).toString() }
    val anchorMonth = remember(anchorMonthKey) { YearMonth.parse(anchorMonthKey) }
    val monthListState = rememberLazyListState(initialFirstVisibleItemIndex = 1200)
    val loadMonth by rememberUpdatedState(onMonth)
    LaunchedEffect(monthListState, anchorMonth, networkAvailable) {
        if (!networkAvailable) return@LaunchedEffect
        snapshotFlow {
            if (monthListState.isScrollInProgress) emptyList()
            else monthListState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Int }
        }
            .debounce(250)
            .filter { it.isNotEmpty() }
            .distinctUntilChanged()
            .collect { indices ->
                indices.forEach { index ->
                    val month = anchorMonth.minusMonths(1200L - index)
                    loadMonth(month)
                }
            }
    }
    LaunchedEffect(monthListState) {
        snapshotFlow { monthListState.isScrollInProgress }
            .distinctUntilChanged()
            .collect(onScrollState)
    }
    CalendarScrollSensitivity {
        CalendarContents(monthListState, anchorMonth, selectedDate, days, onDate, recordedDates, openDiary, back)
    }
}

@Composable
internal fun CalendarScrollSensitivity(content: @Composable () -> Unit) {
    val configuration = LocalViewConfiguration.current
    val dragThreshold = with(LocalDensity.current) { 2.dp.toPx() }
    val calendarConfiguration = remember(configuration, dragThreshold) {
        object : ViewConfiguration by configuration {
            override val touchSlop = minOf(configuration.touchSlop, dragThreshold)
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides calendarConfiguration, content = content)
}

@Composable
private fun CalendarContents(
    monthListState: LazyListState,
    anchorMonth: YearMonth, selectedDate: LocalDate, days: Map<LocalDate, Day>, onDate: (LocalDate) -> Unit,
    recordedDates: Set<LocalDate>, openDiary: (() -> Unit)?, back: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth().scrollable(monthListState, Orientation.Vertical, reverseDirection = true),
        ) {
            SukiPageHeader("打卡日历", back, height = 64.dp)
            val record = days[selectedDate] ?: Day()
            Row(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 10.dp)
                    .logPanel(21.dp, 7.dp).padding(horizontal = 11.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Box(Modifier.size(33.dp).background(LogPeach, RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
                    LogIcon(R.drawable.log_calendar, LogOrange, Modifier.size(18.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(calendarDateLabel(selectedDate), color = LogInk, fontSize = 15.sp, lineHeight = 20.sp,
                        fontWeight = FontWeight.SemiBold)
                    Text("向上或向下滑动浏览月份", color = LogMuted, fontSize = 11.sp, lineHeight = 15.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                val showDiary = selectedDate in recordedDates && openDiary != null
                Box(contentAlignment = Alignment.CenterEnd) {
                    CompositionLocalProvider(LocalPeachControls provides true) {
                        Primary(
                            "查看日记", { openDiary?.invoke() },
                            modifier = if (showDiary) Modifier else Modifier.alpha(0f).clearAndSetSemantics { },
                            enabled = showDiary,
                        )
                    }
                    if (!showDiary) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            listOf(record.me, record.partner).forEachIndexed { index, entry ->
                                Box(Modifier.size(24.dp).background(LogPeach.copy(alpha = .65f), CircleShape),
                                    contentAlignment = Alignment.Center) {
                                    if (entry != null) Sticker(entry.mood.stickerId(), Modifier.size(18.dp),
                                        "${if (index == 0) "我" else "对方"} ${entry.mood.title}")
                                    else Text("—", color = LogMuted, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            state = monthListState,
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 5.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(count = 2401, key = { it }) { index ->
                val month = anchorMonth.minusMonths(1200L - index)
                MoodMonthCard(month, selectedDate, days, onDate, recordedDates)
            }
        }
    }
}

@Composable
private fun MoodMonthCard(
    month: YearMonth, selectedDate: LocalDate, days: Map<LocalDate, Day>,
    onDate: (LocalDate) -> Unit, recordedDates: Set<LocalDate>,
) {
    val startOffset = month.atDay(1).dayOfWeek.value - 1
    val weeks = (startOffset + month.lengthOfMonth() + 6) / 7
    Column(Modifier.fillMaxWidth().logPanel(22.dp, 8.dp).padding(horizontal = 9.dp, vertical = 11.dp)) {
        Text("${month.year}年${month.monthValue}月", color = LogInk, fontSize = 17.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 6.dp, bottom = 8.dp))
        Row(Modifier.fillMaxWidth().background(ColorWhite.copy(alpha = .72f), RoundedCornerShape(11.dp))) {
            "一二三四五六日".forEachIndexed { index, day ->
                Text(day.toString(), Modifier.weight(1f).padding(vertical = 5.dp),
                    color = if (index >= 5) LogOrange else LogMuted, textAlign = TextAlign.Center,
                    fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
        Spacer(Modifier.height(4.dp))
        repeat(weeks) { week ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { weekday ->
                    val number = week * 7 + weekday - startOffset + 1
                    if (number !in 1..month.lengthOfMonth()) {
                        Spacer(Modifier.weight(1f).height(45.dp))
                    } else {
                        val date = month.atDay(number)
                        val value = days[date]
                        val active = date == selectedDate
                        val meMood = value?.me?.mood
                        val partnerMood = value?.partner?.mood
                        val recorded = date in recordedDates || meMood != null || partnerMood != null
                        Column(
                            Modifier.weight(1f).heightIn(min = 45.dp).padding(1.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (active) LogPeach else Color.Transparent)
                                .selectable(selected = active, indication = null, interactionSource = null, onClick = { onDate(date) })
                                .semantics { contentDescription = calendarDateLabel(date) + if (recorded) "，已打卡" else "" },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            CalendarDateNumber(number, recorded, active)
                            Row(Modifier.height(11.dp), horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                if (meMood != null) Sticker(meMood.stickerId(), Modifier.size(11.dp), "我 ${meMood.title}")
                                if (partnerMood != null) Sticker(partnerMood.stickerId(), Modifier.size(11.dp), "对方 ${partnerMood.title}")
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun calendarDateLabel(date: LocalDate) = "${date.year}年${date.monthValue}月${date.dayOfMonth}日"

@Preview(name = "小屋", widthDp = 360, heightDp = 780)
@Composable
private fun HomePreview() = SukiTheme {
    HomeNavigationLayout(HomeTab.Home, {}) {
        HomeScreen(onSettings = {})
    }
}

@Preview(name = "情侣空间", widthDp = 360, heightDp = 780)
@Preview(name = "情侣空间 · 短屏", widthDp = 360, heightDp = 580)
@Composable
private fun SpacePreview() = SukiTheme {
    HomeNavigationLayout(HomeTab.Space, {}, Modifier.sukiPageBackground(), containerColor = Color.Transparent) {
        SpaceScreen()
    }
}

@Preview(name = "日历", widthDp = 360, heightDp = 780)
@Composable
private fun ChatPreview() = SukiTheme {
    HomeNavigationLayout(null, {}, Modifier.sukiPageBackground(), containerColor = Color.Transparent) {
        ChatScreen(profile = null, days = emptyMap(), selectedDate = LocalDate.now(),
            onDate = {}, onMonth = {}, onScrollState = {}, back = {})
    }
}
