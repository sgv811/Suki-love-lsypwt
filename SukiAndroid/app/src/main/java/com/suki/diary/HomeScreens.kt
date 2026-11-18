package com.suki.diary

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
fun HomeScreen(
    showCamera: Boolean, onLog: () -> Unit, onCamera: () -> Unit,
    onSpace: () -> Unit, onChat: () -> Unit, onSettings: () -> Unit,
    mediaConnection: MediaConnection = MediaConnection(),
    bindingRequired: Boolean = false,
    serviceOnline: Boolean = false,
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Paper)) {
        val seam = maxHeight * .566f
        Canvas(Modifier.fillMaxSize()) {
            val floor = seam.toPx()
            val room = Path().apply {
                moveTo(0f, size.height * .185f)
                lineTo(size.width * .298f, size.height * .148f)
                lineTo(size.width, size.height * .238f)
                lineTo(size.width, floor); lineTo(0f, floor); close()
            }
            drawRect(HouseFloor, topLeft = Offset(0f, floor), size = androidx.compose.ui.geometry.Size(size.width, size.height - floor))
            drawPath(room, HouseWall)
            drawPath(room, Ink, style = Stroke(1.6.dp.toPx()))
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
                Row(Modifier.weight(1f).padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    ServiceStatusBadge(serviceOnline, mediaConnection.baseUrl.isNotBlank())
                }
                Column(
                    Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).press(onSettings)
                        .semantics { contentDescription = "打开设置" },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Sticker(R.drawable.sk_settings, Modifier.size(25.dp), "设置")
                }
                Column(
                    Modifier.clip(RoundedCornerShape(16.dp)).press(onSpace)
                        .semantics { contentDescription = if (bindingRequired) "绑定情侣" else "打开情侣空间" },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy((-2).dp)) {
                        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                            Avatar("我", Color(0xFFFFD796))
                        }
                        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                            Avatar("Ta", Color(0xFFFFC0CC))
                        }
                    }
                    if (bindingRequired) Text("去绑定", color = Ink, fontSize = 11.sp)
                }
        }
        if (showCamera) {
            Box(
                Modifier.align(Alignment.TopEnd).offset(y = seam - 48.dp).padding(end = 8.dp)
                    .size(45.dp).clip(CircleShape).background(ColorWhite.copy(alpha = .65f)).press(onCamera),
                contentAlignment = Alignment.Center,
            ) { Sticker(R.drawable.sk_camera, Modifier.size(29.dp), "快速拍摄") }
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(88.dp)) {
            Canvas(Modifier.matchParentSize()) {
                val panel = Path().apply {
                    moveTo(0f, size.height * .45f)
                    cubicTo(size.width * .25f, -size.height * .16f, size.width * .75f, -size.height * .16f, size.width, size.height * .45f)
                    lineTo(size.width, size.height); lineTo(0f, size.height); close()
                }
                drawPath(panel, ColorWhite)
            }
            Row(
                Modifier.fillMaxSize().padding(horizontal = 15.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HomeAction(R.drawable.sk_heart, "情侣空间", onSpace)
                HomeAction(R.drawable.sk_camera, "SukiLog", onLog)
                HomeAction(R.drawable.sk_chat, "日历", onChat)
            }
        }
    }
}

@Composable
private fun ServiceStatusBadge(online: Boolean, configured: Boolean) {
    val color = if (online) Color(0xFF287347) else Color(0xFFAA3D32)
    val background = if (online) Color(0xFFEAF4E8) else Color(0xFFFBEAE6)
    val label = if (online) "在线" else if (configured) "不可用" else "未连接"
    Row(
        Modifier.clip(CircleShape).background(background).padding(horizontal = 7.dp, vertical = 4.dp)
            .semantics { contentDescription = "后端服务：$label" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Text(label, color = color, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun HomeAction(id: Int, label: String, click: () -> Unit) {
    Column(
        Modifier.width(92.dp).heightIn(min = 70.dp).clip(RoundedCornerShape(18.dp)).press(click),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Sticker(id, Modifier.size(42.dp, 38.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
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
fun SpaceScreen(back: () -> Unit, log: () -> Unit, calendar: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().background(ColorWhite)) {
        val bannerHeight = (maxHeight * .30f).coerceAtMost(245.dp)
        val compact = maxHeight < 610.dp
        val closeInset = if (compact) 22.dp else 32.dp
        val tileWidth = (maxWidth - 40.dp) / 2
        val tileHeight = minOf(tileWidth * .59f, 108.dp, (maxHeight - bannerHeight - 176.dp) / 2)
            .coerceAtLeast(44.dp)
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(bannerHeight).background(Color(0xFFFFE9BC)).paperTexture(grid = true)) {
                Canvas(Modifier.align(Alignment.Center).fillMaxHeight(.82f).fillMaxWidth(.76f)) {
                    val heart = Path().apply {
                        moveTo(size.width * .5f, size.height * .93f)
                        cubicTo(-size.width * .35f, size.height * .33f, size.width * .19f, -size.height * .27f, size.width * .5f, size.height * .21f)
                        cubicTo(size.width * .81f, -size.height * .27f, size.width * 1.35f, size.height * .33f, size.width * .5f, size.height * .93f)
                        close()
                    }
                    drawPath(heart, Color(0xFFFFD6D6))
                }
                Text("定位报备", color = Muted, fontSize = 12.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp))
            }
            Column(
                Modifier.fillMaxWidth().weight(1f).background(ColorWhite).padding(horizontal = 15.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Sticker(R.drawable.sk_heart, Modifier.size(if (compact) 21.dp else 27.dp))
                    Text("情侣空间", color = Ink, fontWeight = FontWeight.SemiBold, fontSize = if (compact) 16.sp else 19.sp)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    SpaceShortcut("心情日记", R.drawable.mood_calm, Modifier.weight(1f), compact, calendar)
                    SpaceShortcut("恋爱相册", R.drawable.sk_camera, Modifier.weight(1f), compact)
                    SpaceShortcut("纪念日", R.drawable.sk_heart, Modifier.weight(1f), compact)
                    SpaceShortcut("经期记录", R.drawable.sk_check, Modifier.weight(1f), compact)
                }
                Row(Modifier.fillMaxWidth().height(tileHeight), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SpaceTile("恋爱挑战", "0/4", R.drawable.sk_flag, Modifier.weight(1f))
                    SpaceTile("默契挑战", "默契值：0%", R.drawable.sk_mail, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth().height(tileHeight), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SpaceTile("SukiLog", "分享日常记录", R.drawable.sk_camera, Modifier.weight(1f), log)
                    SpaceTile("恋爱惊喜", "礼物/约会", R.drawable.sk_gift, Modifier.weight(1f))
                }
            }
        }
        Box(
            Modifier.align(Alignment.BottomCenter).padding(bottom = closeInset).size(48.dp)
                .clip(CircleShape).background(ColorWhite).border(1.6.dp, Ink, CircleShape).press(back)
                .semantics { contentDescription = "关闭情侣空间" },
            contentAlignment = Alignment.Center,
        ) {
            Text("×", color = Ink, fontSize = 25.sp)
        }
    }
}

@Composable
private fun SpaceShortcut(title: String, icon: Int, modifier: Modifier, compact: Boolean, click: (() -> Unit)? = null) {
    val shape = modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
    Column(if (click == null) shape else shape.press(click), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(if (compact) 30.dp else 43.dp).border(1.5.dp, Ink, CircleShape), contentAlignment = Alignment.Center) {
            Sticker(icon, Modifier.size(if (compact) 18.dp else 25.dp))
        }
        Spacer(Modifier.height(3.dp))
        Text(title, color = Ink, fontSize = 11.sp)
    }
}

@Composable
private fun SpaceTile(title: String, description: String, icon: Int, modifier: Modifier = Modifier, click: (() -> Unit)? = null) {
    val box = modifier.fillMaxHeight().clip(RoundedCornerShape(12.dp)).border(1.5.dp, Ink, RoundedCornerShape(12.dp))
    Row(
        (if (click == null) box else box.press(click)).padding(horizontal = 9.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Text(description, color = Muted, fontSize = 11.sp, maxLines = 1)
        }
        Sticker(icon, Modifier.size(31.dp))
    }
}

@Composable
@OptIn(FlowPreview::class)
fun ChatScreen(
    back: () -> Unit,
    profile: AppProfile?,
    days: Map<LocalDate, Day>,
    selectedDate: LocalDate,
    onDate: (LocalDate) -> Unit,
    onMonth: (YearMonth) -> Unit,
    onScrollState: (Boolean) -> Unit,
    logout: () -> Unit,
) {
    var confirmLogout by remember { mutableStateOf(false) }
    val anchorMonth = remember(profile?.userId, profile?.coupleId) { YearMonth.from(selectedDate) }
    val monthRequests = remember(profile?.userId, profile?.coupleId) { mutableSetOf<YearMonth>() }
    val monthListState = rememberLazyListState(initialFirstVisibleItemIndex = 1200)
    val loadMonth by rememberUpdatedState(onMonth)
    LaunchedEffect(anchorMonth) { monthListState.scrollToItem(1200) }
    LaunchedEffect(monthListState, anchorMonth) {
        snapshotFlow { monthListState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Int }.distinct() }
            .distinctUntilChanged()
            .debounce(250)
            .collect { indices ->
                indices.forEach { index ->
                    val month = anchorMonth.minusMonths(1200L - index)
                    if (monthRequests.add(month)) loadMonth(month)
                }
            }
    }
    LaunchedEffect(monthListState) {
        snapshotFlow { monthListState.isScrollInProgress }
            .distinctUntilChanged()
            .collect(onScrollState)
    }
    Column(Modifier.fillMaxSize().background(Paper)) {
        Row(
            Modifier.fillMaxWidth().height(59.dp).background(Paper).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackButton(back)
            Text("日历", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Column(
                Modifier.clip(RoundedCornerShape(18.dp)).background(ColorWhite).press({ confirmLogout = true })
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalAlignment = Alignment.End,
            ) {
                Text(profile?.nickname.orEmpty(), color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text("退出当前用户", color = Muted, fontSize = 10.sp)
            }
        }
        val record = days[selectedDate] ?: Day()
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(14.dp)).background(ColorWhite).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("${selectedDate.year}年${selectedDate.monthValue}月${selectedDate.dayOfMonth}日", color = Ink,
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("向上或向下滑动浏览月份", color = Muted, fontSize = 11.sp)
            }
            listOf(record.me, record.partner).forEachIndexed { index, entry ->
                if (index > 0) Spacer(Modifier.width(8.dp))
                if (entry != null) Sticker(entry.mood.stickerId(), Modifier.size(25.dp), "${if (index == 0) "我" else "对方"} ${entry.mood.title}")
                else Text("—", color = Muted, fontSize = 13.sp)
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            state = monthListState,
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(count = 2401, key = { it }) { index ->
                val month = anchorMonth.minusMonths(1200L - index)
                MoodMonthCard(month, selectedDate, days, onDate)
            }
        }
    }
    if (confirmLogout) SukiDialog(
        title = "要暂时离开吗？",
        dismiss = { confirmLogout = false },
        button = "退出登录",
        confirm = { confirmLogout = false; logout() },
        cancelLabel = "我再看看",
        cancel = { confirmLogout = false },
    ) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(Color(0xFFFFF2E8)).padding(13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Sticker(R.drawable.mood_love, Modifier.size(42.dp), "爱心")
            Text("退出后要重新登录，\n你们的心情日历会在下次回来时等你。", color = Ink, fontSize = 13.sp, lineHeight = 19.sp)
        }
    }
}

@Composable
private fun MoodMonthCard(month: YearMonth, selectedDate: LocalDate, days: Map<LocalDate, Day>, onDate: (LocalDate) -> Unit) {
    val startOffset = month.atDay(1).dayOfWeek.value - 1
    val weeks = (startOffset + month.lengthOfMonth() + 6) / 7
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).background(ColorWhite).padding(10.dp)) {
        Text("${month.year}年${month.monthValue}月", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 5.dp, top = 3.dp, bottom = 5.dp))
        Row(Modifier.fillMaxWidth()) {
            "一二三四五六日".forEach { day ->
                Text(day.toString(), Modifier.weight(1f).height(28.dp), color = Muted, textAlign = TextAlign.Center, fontSize = 11.sp)
            }
        }
        repeat(weeks) { week ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { weekday ->
                    val number = week * 7 + weekday - startOffset + 1
                    if (number !in 1..month.lengthOfMonth()) {
                        Spacer(Modifier.weight(1f).height(45.dp))
                    } else {
                        val date = month.atDay(number)
                        val value = days[date]
                        Column(
                            Modifier.weight(1f).height(45.dp).padding(1.dp).clip(RoundedCornerShape(9.dp))
                                .background(if (date == selectedDate) Color(0xFFFFE8B9) else Paper)
                                .clickable(indication = null, interactionSource = null) { onDate(date) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(number.toString(), color = Ink, fontSize = 12.sp,
                                fontWeight = if (date == selectedDate) FontWeight.Bold else FontWeight.Normal)
                            val meMood = value?.me?.mood
                            val partnerMood = value?.partner?.mood
                            if (meMood != null || partnerMood != null) Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                                if (meMood != null) Sticker(meMood.stickerId(), Modifier.size(9.dp), meMood.title)
                                if (partnerMood != null) Sticker(partnerMood.stickerId(), Modifier.size(9.dp), partnerMood.title)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Preview(name = "小屋", widthDp = 360, heightDp = 780)
@Composable
private fun HomePreview() = SukiTheme {
    HomeScreen(false, onLog = {}, onCamera = {}, onSpace = {}, onChat = {}, onSettings = {})
}

@Preview(name = "情侣空间", widthDp = 360, heightDp = 780)
@Preview(name = "情侣空间 · 短屏", widthDp = 360, heightDp = 580)
@Composable
private fun SpacePreview() = SukiTheme { SpaceScreen(back = {}, log = {}, calendar = {}) }

@Preview(name = "日历", widthDp = 360, heightDp = 780)
@Composable
private fun ChatPreview() = SukiTheme {
    ChatScreen(back = {}, profile = null, days = emptyMap(), selectedDate = LocalDate.now(), onDate = {}, onMonth = {}, onScrollState = {}, logout = {})
}
