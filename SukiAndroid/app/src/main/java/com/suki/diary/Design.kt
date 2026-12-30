package com.suki.diary

import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.zIndex

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.random.Random

val Ink = Color(0xFF414142)
val Paper = Color(0xFFFAF8F5)
val Gold = Color(0xFFFFC77D)
val PaleGold = Color(0xFFFFE9C8)
val Muted = Color(0xFF746E67)
val HouseWall = Color(0xFFF8F1E8)
val HouseFloor = Color(0xFFF1EADC)
val ColorWhite = Color.White
private val WarmLine = Color(0xFF8B6650)
private val CreamCard = Color(0xFFFFFCF5)
internal val PromptSurface = Color(0xFFFFF1E6)
internal val PromptOutline = Color(0xFFECC5AA)
internal val PromptAction = Color(0xFFFFA467)
internal val PromptFieldFill = Color(0xFFFFF8F2)
internal val PromptFieldOutline = Color(0xFFD2C3BA)
internal val LocalPeachControls = staticCompositionLocalOf { false }

internal fun Modifier.promptSurface(shape: RoundedCornerShape) = shadow(10.dp, shape)
    .clip(shape).background(Brush.verticalGradient(listOf(Color(0xFFFFF5ED), PromptSurface)))
    .border(1.dp, PromptOutline, shape)

internal fun pageTransition(direction: Int, distance: Int) =
    (fadeIn(tween(120), initialAlpha = .88f) +
        slideInHorizontally(tween(155, easing = FastOutSlowInEasing)) { direction * minOf(distance, it / 8) })
        .togetherWith(ExitTransition.None)

internal fun stackPageTransition(direction: Int) =
    slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { direction * it }
        .togetherWith(slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { -direction * it })

@Composable
fun SukiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(primary = Gold, onPrimary = Ink, surface = Paper, onSurface = Ink),
    ) {
        if (LocalInspectionMode.current) SukiPreviewOwners(content) else content()
    }
}

@Composable
fun Modifier.press(onClick: () -> Unit, enabled: Boolean = true, showIndication: Boolean = true): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(
        if (pressed && enabled) .97f else 1f,
        spring(dampingRatio = .82f, stiffness = 820f),
        label = "button press",
    )
    return clickable(source, indication = if (showIndication) LocalIndication.current else null,
        enabled = enabled, role = Role.Button, onClick = onClick)
        .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

fun Modifier.paperTexture(grid: Boolean = false) = drawWithCache {
    val random = Random(174)
    val marks = List((size.width * size.height / 1180).toInt().coerceIn(40, 900)) {
        Offset(random.nextFloat() * size.width, random.nextFloat() * size.height)
    }
    onDrawBehind {
        if (grid) {
            val step = 28.dp.toPx()
            var x = 0f
            while (x < size.width) {
                drawLine(Color(0x0E957746), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                x += step
            }
            var y = 0f
            while (y < size.height) {
                drawLine(Color(0x0E957746), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                y += step
            }
        } else {
            marks.forEach { drawCircle(Color(0x15695743), .38.dp.toPx(), it) }
        }
    }
}

@Composable
fun Sticker(id: Int, modifier: Modifier = Modifier, label: String? = null) {
    Image(painterResource(id), contentDescription = label, modifier, contentScale = ContentScale.Fit)
}

fun Mood.stickerId(): Int = when (this) {
    Mood.Love -> R.drawable.mood_love
    Mood.Happy -> R.drawable.mood_happy
    Mood.Sad -> R.drawable.mood_sad
    Mood.Calm -> R.drawable.mood_calm
    Mood.Irritated -> R.drawable.mood_irritated
    Mood.Tired -> R.drawable.mood_tired
    Mood.Angry -> R.drawable.mood_angry
    Mood.Excited -> R.drawable.mood_excited
}

@Composable
internal fun SukiAppIcon(modifier: Modifier = Modifier) {
    Sticker(R.drawable.ic_suki_artwork, modifier.clip(RoundedCornerShape(22)))
}

@Composable
fun BackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.size(48.dp).clip(CircleShape).press(onClick).semantics { contentDescription = "返回" }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(16.dp, 22.dp)) {
            val middle = size.height / 2
            drawLine(Ink, Offset(size.width * .72f, 0f), Offset(size.width * .22f, middle), 3.dp.toPx(), StrokeCap.Round)
            drawLine(Ink, Offset(size.width * .22f, middle), Offset(size.width * .72f, size.height), 3.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
fun Primary(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, quiet: Boolean = false) {
    if (LocalPeachControls.current) {
        PeachButton(label, onClick, modifier, enabled, quiet)
        return
    }
    val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 24.dp)
    val fill by animateColorAsState(if (!enabled) Color(0xFFECE6DF) else if (quiet) CreamCard else Gold,
        tween(140), label = "button fill")
    Box(
        modifier.heightIn(min = 48.dp).shadow(if (!enabled || quiet) 0.dp else 2.dp, shape)
            .clip(shape).press(onClick, enabled).background(fill).paperTexture().border(1.dp, if (enabled) WarmLine else Color(0xFFD9CEC3), shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (enabled) Ink else Muted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun PeachButton(label: String, onClick: () -> Unit, modifier: Modifier, enabled: Boolean, quiet: Boolean) {
    val fill by animateColorAsState(
        when {
            !enabled -> Color(0xFFF0E1D8)
            quiet -> PromptFieldFill.copy(alpha = .58f)
            else -> PromptAction
        }, tween(140), label = "peach action fill",
    )
    val outline = if (quiet) Modifier.border(1.25.dp, PromptOutline, CircleShape) else Modifier
    Box(
        modifier.heightIn(min = 48.dp).clip(CircleShape).press(onClick, enabled)
            .background(fill).then(outline).padding(horizontal = 12.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = when {
            !enabled -> Muted
            quiet -> Color(0xFF594333)
            else -> ColorWhite
        }, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center)
    }
}

@Composable
internal fun SukiDialogWindow(
    dismiss: () -> Unit, fixedWithKeyboard: Boolean = false, fullWidth: Boolean = false,
    content: @Composable () -> Unit,
) {
    if (LocalInspectionMode.current) {
        Box(Modifier.fillMaxSize().zIndex(1f), contentAlignment = Alignment.Center) {
            if (fullWidth) content()
            else Box(Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(12.dp)) { content() }
        }
        return
    }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = !fullWidth)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window, fixedWithKeyboard) {
            window?.setGravity(Gravity.CENTER)
            window?.setDimAmount(.60f)
            window?.setWindowAnimations(android.R.style.Animation_Dialog)
            if (fixedWithKeyboard) window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
            onDispose { }
        }
        if (fixedWithKeyboard && window != null) SideEffect {
            // Older Compose dialog updates can restore the theme's keyboard mode after composition.
            window.decorView.post {
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
            }
        }
        if (fullWidth) content()
        else Box(Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp)) { content() }
    }
}

@Composable
fun SukiDialog(
    title: String,
    dismiss: () -> Unit,
    button: String? = null,
    confirm: () -> Unit = dismiss,
    cancelLabel: String? = null,
    cancel: () -> Unit = dismiss,
    enabled: Boolean = true,
    cancelEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    SukiDialogWindow(dismiss) {
        SukiDialogBody(title, dismiss, button, confirm, cancelLabel, cancel, enabled, cancelEnabled, content = content)
    }
}

@Composable
internal fun SukiDialogBody(
    title: String,
    dismiss: () -> Unit,
    button: String? = null,
    confirm: () -> Unit = dismiss,
    cancelLabel: String? = null,
    cancel: () -> Unit = dismiss,
    enabled: Boolean = true,
    cancelEnabled: Boolean = true,
    modifier: Modifier = Modifier.fillMaxWidth(),
    drawSurface: Boolean = true,
    headerModifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    actionsModifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    SukiDialogCard(title, dismiss, modifier, drawSurface = drawSurface, headerModifier = headerModifier,
        contentModifier = contentModifier, content = content,
        actions = if (button == null) null else ({
            Row(actionsModifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                if (cancelLabel != null) Primary(cancelLabel, cancel, Modifier.weight(1f), enabled = cancelEnabled, quiet = true)
                Primary(button, confirm, Modifier.weight(1f), enabled)
            }
        }))
}

@Composable
internal fun SukiDialogCard(
    title: String,
    dismiss: () -> Unit,
    modifier: Modifier,
    closeLabel: String = "关闭",
    drawSurface: Boolean = true,
    headerModifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
    actions: (@Composable ColumnScope.() -> Unit)? = null,
) {
    CompositionLocalProvider(LocalPeachControls provides true) {
        val surface = if (drawSurface) modifier.promptSurface(RoundedCornerShape(27.dp)) else modifier
        Column(
            surface.padding(horizontal = 18.dp, vertical = 17.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(headerModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                SukiAppIcon(Modifier.size(42.dp))
                Text(title, Modifier.weight(1f), color = LogInk, fontSize = 21.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold)
                SukiDialogClose(dismiss, closeLabel)
            }
            Column(
                contentModifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
            if (actions != null) Column(Modifier.fillMaxWidth(), content = actions)
        }
    }
}

@Composable
internal fun SukiDialogClose(dismiss: () -> Unit, label: String = "关闭") {
    Box(
        Modifier.size(44.dp).clickable(interactionSource = null, indication = null, role = Role.Button, onClick = dismiss)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(35.dp).background(Color(0xFFFFEAD8), CircleShape).border(1.dp, PromptOutline, CircleShape),
            contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(10.dp)) {
                drawLine(Ink, Offset.Zero, Offset(size.width, size.height), 1.5.dp.toPx(), StrokeCap.Round)
                drawLine(Ink, Offset(size.width, 0f), Offset(0f, size.height), 1.5.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

@Composable
fun SukiNotice(message: String, success: Boolean = false) {
    Row(
        Modifier.widthIn(max = 340.dp).promptSurface(RoundedCornerShape(22.dp)).padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (success) {
            val reveal = remember { Animatable(0f) }
            LaunchedEffect(Unit) { reveal.animateTo(1f, tween(240)) }
            Canvas(Modifier.size(30.dp)) {
                val t = reveal.value
                val green = Color(0xFF366950)
                drawCircle(Color(0xFFDBEDDF), radius = size.minDimension * (.36f + .14f * t))
                val start = Offset(size.width * .25f, size.height * .51f)
                val bend = Offset(size.width * .43f, size.height * .68f)
                val end = Offset(size.width * .75f, size.height * .34f)
                drawLine(green, start, androidx.compose.ui.geometry.lerp(start, bend, (t * 3).coerceAtMost(1f)), 2.dp.toPx(), StrokeCap.Round)
                if (t > .33f) drawLine(green, bend, androidx.compose.ui.geometry.lerp(bend, end, ((t - .33f) / .67f).coerceIn(0f, 1f)), 2.dp.toPx(), StrokeCap.Round)
            }
        } else SukiAppIcon(Modifier.size(29.dp))
        Text(message, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun TransferProgress(label: String, percent: Int?) {
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
        .clip(shape).background(PromptSurface).border(1.dp, PromptOutline, shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = Ink, fontWeight = FontWeight.Medium, fontSize = 14.sp)
            if (percent != null) Text("$percent%", color = LogOrange, fontSize = 13.sp)
        }
        if (percent != null) LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth(),
            color = PromptAction, trackColor = LogPeach)
        else LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = PromptAction, trackColor = LogPeach)
    }
}

@Composable
fun SukiField(
    value: String, change: (String) -> Unit, hint: String, modifier: Modifier = Modifier,
    singleLine: Boolean = true, visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    enabled: Boolean = true,
    isError: Boolean = false,
) {
    val peach = LocalPeachControls.current
    val shape = RoundedCornerShape(if (peach) 12.dp else 16.dp)
    val fieldHeight = if (peach) 52.dp else 44.dp
    val outline = when {
        isError -> MaterialTheme.colorScheme.error
        peach -> PromptFieldOutline
        else -> Color(0xFFDDBA94)
    }
    BasicTextField(
        value, change, modifier.fillMaxWidth().heightIn(min = fieldHeight), enabled = enabled,
        singleLine = singleLine, maxLines = if (singleLine) 1 else 3,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        textStyle = TextStyle(color = Ink, fontSize = if (peach) 16.sp else 14.sp),
        cursorBrush = SolidColor(if (peach) LogOrange else WarmLine),
        decorationBox = { inner ->
            Box(
                Modifier.fillMaxWidth().defaultMinSize(minHeight = fieldHeight).clip(shape)
                    .background(if (peach) PromptFieldFill else Color(0xFFFFF7E8))
                    .border(1.dp, outline, shape).padding(horizontal = 13.dp, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) Text(hint, color = Muted, fontSize = if (peach) 15.sp else 13.sp)
                inner()
            }
        },
    )
}

@Composable
fun SukiSwitch(checked: Boolean, modifier: Modifier = Modifier, update: (Boolean) -> Unit) {
    val position by animateDpAsState(if (checked) 27.dp else 3.dp, spring(.65f, 460f), label = "switch thumb")
    val fill by animateColorAsState(if (checked) Color(0xFFFF9852) else Color(0xFFDDDDE2), label = "switch track")
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier.size(56.dp, 48.dp).toggleable(checked, interactionSource = interaction, indication = null, role = Role.Switch, onValueChange = update),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(56.dp, 32.dp).clip(CircleShape).background(fill)) {
            Box(Modifier.align(Alignment.CenterStart).offset(x = position).size(26.dp)
                .shadow(2.dp, CircleShape).background(ColorWhite, CircleShape))
        }
    }
}

@Composable
fun Bar(title: String, back: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Box(Modifier.fillMaxWidth().height(59.dp).background(Paper).paperTexture()) {
        BackButton(back, Modifier.align(Alignment.CenterStart))
        if (title == "SukiLog") {
            Sticker(R.drawable.sk_wordmark, Modifier.align(Alignment.Center).size(93.dp, 34.dp), "SukiLog")
        } else {
            Text(title, Modifier.align(Alignment.Center), color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        }
        Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

@Composable
fun StickerButton(id: Int, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.size(46.dp).clip(CircleShape).press(onClick), contentAlignment = Alignment.Center) {
        Sticker(id, Modifier.size(26.dp), label)
    }
}
