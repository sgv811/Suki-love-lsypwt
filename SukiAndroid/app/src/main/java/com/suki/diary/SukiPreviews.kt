package com.suki.diary

import android.net.Uri
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Composable
internal fun SukiPreviewOwners(content: @Composable () -> Unit) {
    val previewLifecycle = LocalLifecycleOwner.current.lifecycle
    val owner = remember(previewLifecycle) {
        object : ActivityResultRegistryOwner, OnBackPressedDispatcherOwner {
            override val lifecycle = previewLifecycle
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?,
                ) = Unit
            }
        }
    }
    CompositionLocalProvider(
        LocalActivityResultRegistryOwner provides owner,
        LocalOnBackPressedDispatcherOwner provides owner,
        content = content,
    )
}

private val sampleDate = LocalDate.of(2026, 12, 29)
private val sampleTime = Instant.parse("2026-12-29T04:00:00Z")
private val sampleZone = ZoneId.of("Asia/Shanghai")

@Composable
private fun PreviewPage(overlay: Boolean = false, content: @Composable () -> Unit) = SukiTheme {
    Box(Modifier.fillMaxSize().background(if (overlay) Paper.copy(alpha = .55f) else Paper)) { content() }
}

@Preview(name = "启动画面", group = "页面", widthDp = 360, heightDp = 780)
@Composable
private fun LaunchPreview() = PreviewPage { SukiLaunchAnimation {} }

@Preview(name = "积分明细", group = "页面", widthDp = 360, heightDp = 780)
@Composable
private fun PointsPreview() = PreviewPage {
    ProfilePointsScreen(
        30, sampleZone, back = {}, load = { PointsPage(30, emptyList(), null) },
        initialPage = PointsPage(30, listOf(PointsEntry("preview", "CHECK_IN", 10, "完成视频打卡", sampleTime)), null),
    )
}

@Preview(name = "拍摄时间线设置", group = "页面", widthDp = 360, heightDp = 780)
@Composable
private fun TimelineSettingsPreview() = PreviewPage {
    TimelineSettingsScreen(
        TimelineSettings(sampleZone, TimelineMode.PERIODS, TimelineMode.HOURLY, sampleTime.plusSeconds(86400), 2),
        sampleTime, busy = false, back = {}, loading = false, choose = {},
    )
}

@Preview(name = "打卡时间线", group = "页面", widthDp = 360, heightDp = 780)
@Composable
private fun TimelineBrowserPreview() = PreviewPage {
    val mode = TimelineMode.PERIODS
    val slots = mode.startHours().mapIndexed { index, hour -> TimelineSlot(24 + index, "%02d:00".format(hour), "") }
    TimelineBrowser(
        date = sampleDate, data = TimelineDay(sampleDate, mode, slots, emptyList(), 2),
        current = TimelineKey(sampleDate, 26), selected = 26, insertion = null, userId = 1L,
        draftRecords = emptyMap(), legacyCount = 0, playbackAllowed = true, myName = "Suki",
        all = false, switchView = {}, capture = {}, edit = {}, delete = {}, showLegacy = {},
        file = { null }, cachedCover = { null }, loadCover = { _, _ -> null }, loadVideo = { "" },
        downloadVideo = { it }, networkAvailable = true, loading = false, failed = {}, retry = {},
    )
}

@Preview(name = "视频下载 · 已合成", group = "页面", widthDp = 360, heightDp = 780)
@Composable
private fun VideoDownloadReadyPreview() = VideoDownloadPreview(sample = true)

@Preview(name = "视频下载 · 加载中", group = "页面", widthDp = 360, heightDp = 780)
@Composable
private fun VideoDownloadLoadingPreview() = VideoDownloadPreview(sample = false)

@Composable
private fun VideoDownloadPreview(sample: Boolean) = PreviewPage {
    VideoDownloadScreen(sampleDate, active = false, back = {}, loadClips = { DailyVideoClips(emptyList(), false) },
        prepareClip = { File("preview.mp4") }, notify = {}, showSample = sample)
}

@Preview(name = "每日通知 · 自定义", group = "弹窗", widthDp = 360, heightDp = 670)
@Composable
private fun CustomReminderPreview() = ReminderPreview(false)

@Preview(name = "每日通知 · 按打卡时间", group = "弹窗", widthDp = 360, heightDp = 670)
@Composable
private fun CheckInReminderPreview() = ReminderPreview(true)

@Composable
private fun ReminderPreview(checkIn: Boolean) = PreviewPage(overlay = true) {
    ReminderTimePicker(21, 30, checkIn, TimelineMode.PERIODS, dismiss = {}, confirm = { _, _, _ -> })
}

@Preview(name = "更换背景", group = "弹窗", widthDp = 360, heightDp = 670)
@Composable
private fun BackgroundOptionsPreview() = PreviewPage(overlay = true) {
    BackgroundOptionsDialog("统一背景", hasCustomBackground = true, dismiss = {}, choose = {}, restoreDefault = {})
}

@Preview(name = "裁剪背景", group = "弹窗", widthDp = 360, heightDp = 670)
@Composable
private fun BackgroundCropPreview() = CropPreview(avatar = false)

@Preview(name = "裁剪头像", group = "弹窗", widthDp = 360, heightDp = 670)
@Composable
private fun AvatarCropPreview() = CropPreview(avatar = true)

@Composable
private fun CropPreview(avatar: Boolean) = PreviewPage(overlay = true) {
    BackgroundCropDialog(Uri.EMPTY, if (avatar) IntSize(400, 400) else IntSize(720, 480), dismiss = {},
        title = if (avatar) "裁剪头像" else "裁剪背景", save = {})
}

@Preview(name = "头像预览", group = "弹窗", widthDp = 360, heightDp = 670)
@Composable
private fun AvatarDialogPreview() = PreviewPage {
    ProfileScreen("Suki", {}, {}, {}, saveAvatar = {}, saveAvatarImage = {}, initialAvatarPreview = true)
}

@Preview(name = "相册 · 新建", group = "弹窗", widthDp = 360, heightDp = 670)
@Composable
private fun AlbumCreatePreview() = PreviewPage(overlay = true) {
    AlbumNameDialog(false, "", false, "", {}, {}, {})
}

@Preview(name = "相册 · 改名", group = "弹窗", widthDp = 360, heightDp = 670)
@Composable
private fun AlbumRenamePreview() = PreviewPage(overlay = true) {
    AlbumNameDialog(true, "周末散步", false, "", {}, {}, {})
}

@Preview(name = "相册 · 照片预览", group = "弹窗", widthDp = 360, heightDp = 670)
@Composable
private fun AlbumPhotoPreview() = PreviewPage(overlay = true) {
    AlbumPhotoDialog(sampleDate, dismiss = {}) { modifier ->
        Image(painterResource(R.drawable.sk_pet_photo), "示例相册照片", modifier, contentScale = ContentScale.Fit)
    }
}

@Preview(name = "相册 · 添加照片菜单", group = "组件", widthDp = 240, heightDp = 200)
@Composable
private fun AlbumSourcesPreview() = PreviewPage {
    Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.TopEnd) {
        AlbumAddPhotoMenu(true, {}, {}, initiallyExpanded = true)
    }
}

@Preview(name = "相册 · 删除确认", group = "弹窗", widthDp = 360, heightDp = 670)
@Composable
private fun AlbumDeletePreview() = PreviewPage(overlay = true) {
    SukiDialog("删除选中的照片？", dismiss = {}, button = "删除", cancelLabel = "取消")
}

@Preview(name = "退出登录确认", group = "弹窗", widthDp = 360, heightDp = 670)
@Composable
private fun LogoutPreview() = PreviewPage(overlay = true) {
    LogoutDialog("Suki", {}, {})
}

@Preview(name = "重新拍摄确认", group = "弹窗", widthDp = 360, heightDp = 670)
@Composable
private fun RetakePreview() = PreviewPage(overlay = true) {
    RetakeVideoDialog({}, {})
}

@Preview(name = "删除打卡视频确认", group = "弹窗", widthDp = 360, heightDp = 670)
@Composable
private fun DeleteVideoPreview() = PreviewPage(overlay = true) {
    DeleteVideoDialog(false, {}, {})
}

@Preview(name = "替换打卡节点确认", group = "弹窗", widthDp = 360, heightDp = 670)
@Composable
private fun ReplaceDraftPreview() = PreviewPage(overlay = true) {
    ReplaceVideoDialog(null, {}, {})
}

@Preview(name = "打卡时间筛选菜单", group = "组件", widthDp = 200, heightDp = 280)
@Composable
private fun TimelineMenuPreview() = PreviewPage {
    FloatingOptionMenu(true, listOf("全部", "06:00", "09:00", "12:00"), {}, {}, rowHeight = 34.dp, alignEnd = true) {
        DropdownTrigger("时间点", true, {}, Modifier.fillMaxWidth())
    }
}

@Preview(name = "最近登录账号菜单", group = "组件", widthDp = 320, heightDp = 230)
@Composable
private fun AccountMenuPreview() = PreviewPage {
    FloatingOptionMenu(true, listOf("Suki", "周末散步"), {}, {}, rowHeight = 32.dp) {
        Primary("选择账号", {}, quiet = true)
    }
}

@Preview(name = "打卡视频操作", group = "弹窗", widthDp = 360, heightDp = 670)
@Composable
private fun VideoOptionsPreview() = PreviewPage(overlay = true) {
    LogVideoOptions(dismiss = {}) {
        LogVideoOption("保存到相册") {}
        LogVideoOption("编辑心情") {}
        LogVideoOption("重新拍摄") {}
        LogVideoOption("删除视频", destructive = true) {}
    }
}

@Preview(name = "操作反馈", group = "组件", widthDp = 360, heightDp = 120)
@Composable
private fun NoticePreview() = PreviewPage {
    Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
        SukiNotice("上传成功，日记已发布", success = true)
    }
}

internal class AppUpdatePreviewStates : PreviewParameterProvider<AppUpdateState> {
    override val values: Sequence<AppUpdateState>
        get() {
            val release = AppUpdateRelease(18, "0.3.1", "com.suki.diary", 26, 18_340_000,
                "0".repeat(64), "新增后台下载、下载进度与断点续传。", "/api/v1/app-updates/preview/apk")
            val offer = AppUpdateState.Offer(release, "https://example.com")
            val ready = AppUpdateState.Ready(release, File("preview.apk"))
            return sequenceOf(AppUpdateState.Checking, AppUpdateState.Current,
                AppUpdateState.Unavailable("无法检查更新，请稍后重试。"), offer,
                AppUpdateState.Downloading(offer, 42), AppUpdateState.Paused(offer, 42), ready,
                AppUpdateState.Verifying(ready))
        }
}

@Preview(name = "应用更新", group = "弹窗", widthDp = 360, heightDp = 670)
@Composable
private fun UpdateDialogPreview(@PreviewParameter(AppUpdatePreviewStates::class) state: AppUpdateState) =
    PreviewPage(overlay = true) {
        AppUpdateDialog(state, "0.2.9", dismiss = {}, check = {}, download = { _, _ -> }, pause = {}, install = {})
    }
