package com.suki.diary

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
internal fun AppUpdateSetting(backendAddress: String) {
    val model: AppUpdateModel = viewModel()
    val context = LocalContext.current
    var shown by rememberSaveable { mutableStateOf(false) }
    var waitingForPermission by rememberSaveable { mutableStateOf(false) }
    var pendingDownload by remember { mutableStateOf<AppUpdateState.Offer?>(null) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pendingDownload?.let { offer -> model.download(offer, backendAddress) }
        pendingDownload = null
    }

    fun download(offer: AppUpdateState.Offer, background: Boolean = false) {
        if (background) shown = false
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownload = offer
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            model.download(offer, backendAddress)
        }
    }
    val installer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    fun install() {
        model.prepareInstall { uri ->
            val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.clipData = ClipData.newRawUri("Suki APK", uri)
            try {
                installer.launch(intent)
            } catch (_: ActivityNotFoundException) {
                model.installError("设备没有可用的安装器。")
            } catch (_: SecurityException) {
                model.installError("系统未允许安装，请检查 Suki 的安装权限。")
            }
        }
    }

    val authorization = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val requested = waitingForPermission
        waitingForPermission = false
        if (requested && context.packageManager.canRequestPackageInstalls()) install()
        else if (requested) model.installError("尚未允许 Suki 安装应用。下载的安装包已保留。")
    }

    fun requestInstall() {
        if (context.packageManager.canRequestPackageInstalls()) {
            install()
        } else {
            waitingForPermission = true
            try {
                authorization.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
            } catch (_: ActivityNotFoundException) {
                waitingForPermission = false
                model.installError("无法打开安装授权页，请在系统设置中允许 Suki 安装应用。")
            } catch (_: SecurityException) {
                waitingForPermission = false
                model.installError("设备限制了安装授权，请检查系统设置。")
            }
        }
    }

    val busy = model.state == AppUpdateState.Checking || model.state is AppUpdateState.Downloading || model.state is AppUpdateState.Verifying
    val paused = model.state is AppUpdateState.Paused
    val downloaded = model.downloaded?.takeUnless { busy || paused }
    SettingChoice(
        when {
            model.state is AppUpdateState.Downloading -> "查看下载进度"
            paused -> "继续下载更新"
            downloaded != null -> "安装已下载更新"
            else -> "检查更新"
        },
        SettingsIcon.Update,
        downloaded?.release?.versionName ?: model.installedVersion,
    ) {
        shown = true
        if (!paused) {
            if (downloaded == null) model.check(backendAddress) else model.openDownload()
        }
    }
    if (!shown) return
    AppUpdateDialog(
        model.state, model.installedVersion, { shown = false }, { model.check(backendAddress) },
        ::download, model::pauseDownload, ::requestInstall, waitingForPermission,
    )
}

@Composable
internal fun AppUpdateDialog(
    state: AppUpdateState, installedVersion: String, dismiss: () -> Unit, check: () -> Unit,
    download: (AppUpdateState.Offer, Boolean) -> Unit, pause: () -> Unit, install: () -> Unit,
    waitingForPermission: Boolean = false,
) {
    val close = { if (state !is AppUpdateState.Verifying) dismiss() }
    SukiDialogWindow(close) {
        val closeCurrent by rememberUpdatedState(close)
        var cardBounds by remember { mutableStateOf<Rect?>(null) }
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures { tap ->
                    if (cardBounds?.contains(tap) == false) closeCurrent()
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            val transition = updateTransition(state, label = "更新弹窗")
            transition.AnimatedContent(
                modifier = Modifier.onGloballyPositioned { cardBounds = it.boundsInParent() }
                    .promptSurface(RoundedCornerShape(27.dp)),
                contentAlignment = Alignment.Center,
                contentKey = { if (it == AppUpdateState.Idle) AppUpdateState.Checking::class else it::class },
                transitionSpec = {
                    (EnterTransition.None togetherWith fadeOut(tween(170, easing = FastOutSlowInEasing)))
                        .using(SizeTransform(clip = true) { initialSize, targetSize ->
                            if (initialSize.width == targetSize.width || initialSize.height == targetSize.height) {
                                tween(280, easing = FastOutSlowInEasing)
                            } else {
                                keyframes {
                                    durationMillis = 460
                                    initialSize at 0 using FastOutSlowInEasing
                                    IntSize(targetSize.width, initialSize.height) at 185 using FastOutSlowInEasing
                                    targetSize at durationMillis
                                }
                            }
                        })
                },
            ) { displayed ->
                val modifier = if (displayed == AppUpdateState.Idle || displayed == AppUpdateState.Checking) {
                    Modifier.widthIn(max = 272.dp).fillMaxWidth()
                } else Modifier.fillMaxWidth()
                val previousFrame = displayed::class == transition.currentState::class
                val settled = displayed::class == state::class && previousFrame
                val leaving = displayed::class != state::class && previousFrame
                AppUpdateDialogFrame(displayed, installedVersion, close, check, download, pause, install,
                    waitingForPermission, modifier, settled, leaving)
            }
        }
    }
}

@Composable
private fun AppUpdateDialogFrame(
    state: AppUpdateState, installedVersion: String, dismiss: () -> Unit, check: () -> Unit,
    download: (AppUpdateState.Offer, Boolean) -> Unit, pause: () -> Unit, install: () -> Unit,
    waitingForPermission: Boolean, modifier: Modifier, settled: Boolean, leaving: Boolean,
) {
    var revealStage by remember { mutableIntStateOf(if (settled) 2 else 0) }
    LaunchedEffect(settled, leaving) {
        if (!settled && !leaving) revealStage = 0
        if (settled && revealStage == 0) {
            // Let the final card bounds reach layout before revealing its measured contents.
            withFrameNanos {}
            withFrameNanos {}
            revealStage = 1
            delay(180)
            revealStage = 2
        }
    }
    val controlsVisible = (settled || leaving) && revealStage >= 1
    val controlsModifier = updateRevealModifier(controlsVisible, "更新标题和按钮")
    val bodyModifier = updateRevealModifier((settled || leaving) && revealStage >= 2, "更新正文")

    @Composable
    fun Card(
        title: String, button: String? = null, confirm: () -> Unit = dismiss,
        cancelLabel: String? = null, cancel: () -> Unit = dismiss,
        enabled: Boolean = true, cancelEnabled: Boolean = true, content: @Composable ColumnScope.() -> Unit,
    ) {
        SukiDialogBody(title, { if (settled && controlsVisible) dismiss() }, button, confirm, cancelLabel, cancel,
            enabled = enabled && settled && controlsVisible, cancelEnabled = cancelEnabled && settled && controlsVisible,
            modifier = modifier, drawSurface = false, headerModifier = controlsModifier,
            contentModifier = bodyModifier, actionsModifier = controlsModifier, content = content)
    }

    when (state) {
        AppUpdateState.Idle, AppUpdateState.Checking -> Card("检查更新") {
            Text("正在检查…", color = Muted)
        }
        AppUpdateState.Current -> Card("已是最新版本", button = "确定") {
            Text("当前版本 $installedVersion", color = Muted)
        }
        is AppUpdateState.Unavailable -> Card("检查更新", button = "重试", confirm = check) {
            Text(state.message, color = MaterialTheme.colorScheme.error)
        }
        is AppUpdateState.Offer -> Card("发现新版本 ${state.release.versionName}",
            button = if (state.error == null) "下载更新" else "重试下载",
            confirm = { download(state, false) },
            cancelLabel = "后台下载", cancel = { download(state, true) }) {
            UpdateDetails(state.release)
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
        }
        is AppUpdateState.Downloading -> Card("正在下载更新",
            button = "暂停", confirm = pause, cancelLabel = "后台下载") {
            TransferProgress("Suki ${state.offer.release.versionName}", state.percent)
        }
        is AppUpdateState.Paused -> Card("更新下载已暂停",
            button = "继续下载", confirm = { download(state.offer, false) },
            cancelLabel = "后台下载", cancel = { download(state.offer, true) }) {
            TransferProgress("Suki ${state.offer.release.versionName}", state.percent)
            state.offer.error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
        }
        is AppUpdateState.Ready -> Card("更新已下载", button = "安装更新",
            confirm = install, cancelLabel = "检查更新", cancel = { if (!waitingForPermission) check() },
            enabled = !waitingForPermission, cancelEnabled = !waitingForPermission) {
            UpdateDetails(state.release)
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
        }
        is AppUpdateState.Verifying -> Card("正在验证安装包") {
            Text("验证完成后会打开系统安装器。", color = Muted)
        }
    }
}

@Composable
private fun updateRevealModifier(visible: Boolean, label: String): Modifier {
    val revealAlpha by animateFloatAsState(
        if (visible) 1f else 0f, if (visible) tween(180, easing = FastOutSlowInEasing) else snap(), label = label,
    )
    return Modifier.graphicsLayer { alpha = revealAlpha }
        .then(if (visible) Modifier else Modifier.clearAndSetSemantics {})
}

@Composable
private fun UpdateDetails(release: AppUpdateRelease) {
    Text("${release.versionName} · ${String.format(Locale.ROOT, "%.2f MiB", release.sizeBytes / 1048576.0)}",
        color = Muted, fontSize = 13.sp)
    Text(release.notes, color = Ink)
}
