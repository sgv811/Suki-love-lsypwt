package com.suki.diary

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val ProfileInk = Color(0xFF593B29)
private val ProfileMuted = Color(0xFF896E60)
private val ProfileOrange = Color(0xFFCE742F)
private val ProfileCoral = Color(0xFFDB786D)
private val ProfileOutline = Color(0xFFFFFAF6)
private val ProfileShadow = Color(0xFFA56A4E)
private val CalendarTint = Brush.linearGradient(listOf(Color(0xFFFFF0E6), Color(0xFFFCE8D9)))
private val PointsTint = Brush.linearGradient(listOf(Color(0xFFFFEEEA), Color(0xFFFBE1DA)))
private val TodayTint = Brush.linearGradient(listOf(Color(0xFFFFF8F4), Color(0xFFFAF0E9)))

// Render only the artwork regions. The labels and actions are Compose controls.
private enum class ProfileArtwork(val origin: IntOffset, val size: IntSize) {
    Avatar(IntOffset(12, 45), IntSize(132, 133)),
    Calendar(IntOffset(27, 239), IntSize(193, 151)),
    Points(IntOffset(260, 239), IntSize(198, 151)),
}

@Composable
internal fun ProfileScreen(
    nickname: String, onSettings: () -> Unit, onCalendar: () -> Unit, onPoints: () -> Unit,
    avatar: Bitmap? = null, avatarOwner: String? = null, avatarUploading: Boolean = false,
    saveAvatar: ((Bitmap) -> Unit)? = null, signInForAvatar: () -> Unit = {},
    saveAvatarImage: ((Bitmap) -> Unit)? = null,
    stats: CheckInStats? = null, mineToday: Boolean? = null, partnerToday: Boolean? = null,
    points: Long? = stats?.points,
    refreshCheckIns: (suspend () -> Boolean)? = null,
    initialAvatarPreview: Boolean = false,
) {
    val artwork = ImageBitmap.imageResource(R.drawable.profile_artwork_sheet)
    var previewAvatar by rememberSaveable(avatarOwner, initialAvatarPreview) { mutableStateOf(initialAvatarPreview) }
    var crop by rememberSaveable(avatarOwner) { mutableStateOf<Uri?>(null) }
    var pickerOwner by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && pickerOwner == avatarOwner && saveAvatar != null) crop = uri
        pickerOwner = null
    }
    if (previewAvatar) {
        val dismiss = { previewAvatar = false }
        SukiDialogWindow(dismiss, fullWidth = true) {
            CompositionLocalProvider(LocalPeachControls provides true) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                        if (avatar == null) ProfileImage(artwork, ProfileArtwork.Avatar, Modifier.matchParentSize())
                        else Image(remember(avatar) { avatar.asImageBitmap() }, "裁剪后的头像",
                            Modifier.matchParentSize(), contentScale = ContentScale.Fit)
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        Primary("保存图片", {
                            saveAvatarImage?.let { save ->
                                val region = ProfileArtwork.Avatar
                                val image = avatar ?: Bitmap.createBitmap(artwork.asAndroidBitmap(),
                                    region.origin.x, region.origin.y, region.size.width, region.size.height)
                                save(image)
                            }
                        }, Modifier.weight(1f), enabled = saveAvatarImage != null, quiet = true)
                        Primary("更换头像", {
                            dismiss()
                            if (saveAvatar == null) signInForAvatar()
                            else {
                                pickerOwner = avatarOwner
                                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        }, Modifier.weight(1f), enabled = !avatarUploading)
                    }
                }
            }
        }
    }
    val editing = crop
    if (editing != null && saveAvatar != null) {
        BackgroundCropDialog(editing, IntSize(ProfileAvatarSize, ProfileAvatarSize), { crop = null },
            title = "裁剪头像", save = saveAvatar)
    }
    SukiPullRefresh(
        contentKey = avatarOwner ?: Unit,
        subject = "打卡统计",
        enabled = refreshCheckIns != null && editing == null && !previewAvatar,
        refresh = { refreshCheckIns?.invoke() ?: false },
    ) {
        Column(
            Modifier.align(Alignment.TopCenter).widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 8.dp).padding(top = 8.dp, bottom = 24.dp),
        ) {
            ProfileIdentity(nickname, artwork, onSettings, avatar, avatarUploading, stats, points) {
                previewAvatar = true
            }
            Spacer(Modifier.height(23.dp))
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ProfileAction(artwork, ProfileArtwork.Calendar, CalendarTint, "查看打卡日历", "记录每一天", onCalendar,
                    Modifier.weight(1f).fillMaxHeight())
                ProfileAction(artwork, ProfileArtwork.Points, PointsTint, "积分明细", "查看积分记录", onPoints,
                    Modifier.weight(1f).fillMaxHeight())
            }
            Spacer(Modifier.height(21.dp))
            ProfileToday(mineToday, partnerToday)
        }
    }
}

@Composable
private fun ProfileIdentity(
    nickname: String, artwork: ImageBitmap, onSettings: () -> Unit,
    avatar: Bitmap?, avatarUploading: Boolean, stats: CheckInStats?, points: Long?, onAvatar: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
        val fontScale = LocalDensity.current.fontScale
        val pillsBelow = maxWidth < 335.dp || fontScale > 1.15f
        Column(Modifier.fillMaxWidth().padding(top = 22.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Box(
                    Modifier.size(if (pillsBelow) 82.dp else 96.dp)
                        .shadow(6.dp, CircleShape, ambientColor = ProfileShadow, spotColor = ProfileShadow)
                        .clip(CircleShape).press(onAvatar, showIndication = false)
                        .semantics { contentDescription = "查看头像" },
                    contentAlignment = Alignment.Center,
                ) {
                    if (avatar == null) ProfileImage(artwork, ProfileArtwork.Avatar, Modifier.matchParentSize())
                    else Image(remember(avatar) { avatar.asImageBitmap() }, null, Modifier.matchParentSize(),
                        contentScale = ContentScale.Crop)
                    if (avatarUploading) CircularProgressIndicator(Modifier.size(23.dp), color = ProfileOrange, strokeWidth = 2.dp)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(nickname, Modifier.fillMaxWidth().padding(end = 43.dp), color = ProfileInk, fontSize = 25.sp,
                        lineHeight = 29.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("我的打卡 ${stats?.mine ?: "—"} 条 · Ta 的打卡 ${stats?.partner ?: "—"} 条",
                        color = ProfileMuted, fontSize = 12.sp, lineHeight = 18.sp)
                    if (!pillsBelow) {
                        Spacer(Modifier.height(3.dp))
                        ProfileMetrics(points, stats?.sharedDays)
                    }
                }
            }
            if (pillsBelow) ProfileMetrics(points, stats?.sharedDays)
        }
        Box(Modifier.align(Alignment.TopEnd).size(46.dp).clip(CircleShape).press(onSettings),
            contentAlignment = Alignment.Center) {
            Box(Modifier.size(34.dp).profileSurface(CircleShape, TodayTint, shadow = 3.dp), contentAlignment = Alignment.Center) {
                LogIcon(R.drawable.log_settings, ProfileInk, Modifier.size(22.dp), label = "设置")
            }
        }
    }
}

@Composable
private fun ProfileMetrics(points: Long?, sharedDays: Long?) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        ProfileMetric("我的积分", points?.toString() ?: "—", CalendarTint, Modifier.weight(1f).fillMaxHeight()) {
            Image(painterResource(R.drawable.profile_star), null, Modifier.size(24.dp))
        }
        ProfileMetric("共同打卡", "${sharedDays ?: "—"} 天", PointsTint, Modifier.weight(1.08f).fillMaxHeight()) {
            LogIcon(R.drawable.log_heart, ProfileCoral, Modifier.size(22.dp))
        }
    }
}

@Composable
private fun ProfileMetric(label: String, value: String, tint: Brush, modifier: Modifier, icon: @Composable () -> Unit) {
    Row(modifier.heightIn(min = 47.dp).profileSurface(RoundedCornerShape(16.dp), tint, shadow = 4.dp)
        .padding(horizontal = 7.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        icon()
        Column {
            Text(label, color = ProfileInk, fontSize = 11.sp, lineHeight = 15.sp)
            Text(value, color = ProfileInk, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ProfileAction(artwork: ImageBitmap, region: ProfileArtwork, tint: Brush, title: String,
                          subtitle: String, onClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(21.dp)
    Column(modifier.profileSurface(shape, tint).press(onClick).padding(top = 10.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        ProfileImage(artwork, region, Modifier.fillMaxWidth().padding(horizontal = 10.dp)
            .aspectRatio(region.size.width.toFloat() / region.size.height).blendArtworkEdge())
        Row(Modifier.fillMaxWidth().padding(start = 15.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = ProfileInk, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
                Text(subtitle, color = ProfileMuted, fontSize = 13.sp, lineHeight = 17.sp)
            }
            Box(Modifier.size(24.dp).profileSurface(CircleShape, tint, shadow = 3.dp), contentAlignment = Alignment.Center) {
                LogIcon(R.drawable.log_chevron, ProfileMuted, Modifier.size(15.dp).graphicsLayer { rotationZ = -90f })
            }
        }
    }
}

@Composable
private fun ProfileToday(mineToday: Boolean?, partnerToday: Boolean?) {
    Column(Modifier.fillMaxWidth().profileSurface(RoundedCornerShape(21.dp), TodayTint)
        .padding(start = 15.dp, end = 15.dp, top = 11.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.size(34.dp).background(Color(0xFFFCE1D2), RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
                LogIcon(R.drawable.profile_check_calendar, Color(0xFFCA5E20), Modifier.size(21.dp))
            }
            Text("今日打卡", color = ProfileInk, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            CheckInStatus("我", mineToday, R.drawable.log_profile, Modifier.weight(1f).fillMaxHeight())
            Box(Modifier.fillMaxHeight(.8f).width(1.dp).background(Color(0xFFF4DED2)))
            CheckInStatus("Ta", partnerToday, R.drawable.profile_pair, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun CheckInStatus(who: String, done: Boolean?, icon: Int, modifier: Modifier) {
    val tint = if (done == true) Color(0xFF287347) else Color(0xFF686C74)
    val fill = if (done == true) Color(0xFFE7F4EB) else Color(0xFFEEEEF1)
    val label = when (done) {
        true -> "$who 已打卡"
        false -> "$who 待打卡"
        null -> "$who 待同步"
    }
    Row(modifier.heightIn(min = 39.dp).background(fill, CircleShape).padding(horizontal = 7.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
        LogIcon(icon, tint, Modifier.size(21.dp))
        Text(label, color = tint, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun Modifier.profileSurface(shape: Shape, tint: Brush, shadow: Dp = 5.dp) =
    this.shadow(shadow, shape, ambientColor = ProfileShadow, spotColor = ProfileShadow)
        .clip(shape).background(tint).border(1.dp, ProfileOutline.copy(alpha = .88f), shape)

@Composable
private fun ProfileImage(artwork: ImageBitmap, region: ProfileArtwork, modifier: Modifier) {
    val painter = remember(artwork, region) { BitmapPainter(artwork, region.origin, region.size) }
    Image(painter, contentDescription = null, modifier = modifier)
}

private fun Modifier.blendArtworkEdge() = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithCache {
        val horizontal = Brush.horizontalGradient(0f to Color.Transparent, .07f to Color.Black,
            .93f to Color.Black, 1f to Color.Transparent)
        val vertical = Brush.verticalGradient(0f to Color.Transparent, .06f to Color.Black,
            .92f to Color.Black, 1f to Color.Transparent)
        onDrawWithContent {
            drawContent()
            drawRect(horizontal, blendMode = BlendMode.DstIn)
            drawRect(vertical, blendMode = BlendMode.DstIn)
        }
    }

@Composable
internal fun ProfilePointsSummary(points: Long?) {
    Column(
        Modifier.fillMaxWidth().profileSurface(RoundedCornerShape(22.dp), PointsTint).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Text("我的积分", color = ProfileInk, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text("${points ?: "—"} 分", color = ProfileInk, fontSize = 29.sp, fontWeight = FontWeight.Bold)
        HorizontalDivider(color = ProfileOutline)
        Text("新视频🌟打卡+100分",
            color = ProfileMuted, fontSize = 13.sp, lineHeight = 20.sp)
    }
}

@Preview(name = "个人主页", widthDp = 360, heightDp = 780)
@Preview(name = "个人主页 · 窄屏", widthDp = 320, heightDp = 640)
@Composable
private fun ProfilePreview() = SukiTheme {
    HomeNavigationLayout(HomeTab.Profile, {}, Modifier.sukiPageBackground(), containerColor = Color.Transparent) {
        ProfileScreen("lsy", {}, {}, {})
    }
}
