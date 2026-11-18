package com.suki.diary

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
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

@Composable
fun SukiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(primary = Gold, onPrimary = Ink, surface = Paper, onSurface = Ink),
        content = content,
    )
}

@Composable
fun Modifier.press(onClick: () -> Unit, enabled: Boolean = true): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(
        if (pressed && enabled) .94f else 1f,
        spring(dampingRatio = .59f, stiffness = 560f),
        label = "button press",
    )
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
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
fun Mascot(modifier: Modifier = Modifier, sleepy: Boolean = false) {
    Canvas(modifier.aspectRatio(1f)) {
        scale(size.width / 100f, size.height / 100f, pivot = Offset.Zero) {
            val black = Color(0xFF383535)
            val blue = Color(0xFFCEEAF4)
            fun piece(path: Path, fill: Color) {
                drawPath(path, fill)
                drawPath(path, black, style = Stroke(2.3f, cap = StrokeCap.Round))
            }
            val cushion = Path().apply {
                moveTo(13f, 85f); cubicTo(20f, 77f, 72f, 77f, 87f, 87f)
                cubicTo(87f, 94f, 30f, 97f, 12f, 90f); close()
            }
            piece(cushion, blue)
            val body = Path().apply {
                moveTo(20f, 79f); cubicTo(3f, 56f, 23f, 15f, 49f, 12f)
                cubicTo(74f, 8f, 92f, 55f, 82f, 78f)
                cubicTo(75f, 90f, 30f, 91f, 20f, 79f); close()
            }
            piece(body, Color(0xFFFFFEFC))
            if (sleepy) {
                val cap = Path().apply {
                    moveTo(46f, 13f); cubicTo(53f, 0f, 72f, 4f, 82f, 13f)
                    quadraticBezierTo(91f, 25f, 93f, 40f)
                    quadraticBezierTo(89f, 44f, 85f, 42f)
                    quadraticBezierTo(72f, 23f, 46f, 13f); close()
                }
                piece(cap, blue)
                drawCircle(ColorWhite, 4.3f, Offset(91f, 39f))
                drawCircle(black, 4.3f, Offset(91f, 39f), style = Stroke(1.6f))
            }
            drawOval(black, Offset(35f, 49f), androidx.compose.ui.geometry.Size(3.5f, 4.5f))
            drawOval(black, Offset(58f, 49f), androidx.compose.ui.geometry.Size(3.5f, 4.5f))
            drawOval(black, Offset(45f, 57f), androidx.compose.ui.geometry.Size(7f, 5f), style = Stroke(1.6f))
            drawOval(Color(0xFFFFC9BB), Offset(27f, 55f), androidx.compose.ui.geometry.Size(6f, 4f))
            drawOval(Color(0xFFFFC9BB), Offset(63f, 55f), androidx.compose.ui.geometry.Size(6f, 4f))
        }
    }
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
    val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 24.dp)
    val fill = if (!enabled) Color(0xFFECE6DF) else if (quiet) Color(0xFFFFF5E5) else Gold
    Box(
        modifier.heightIn(min = 48.dp).press(onClick, enabled).shadow(if (!enabled || quiet) 0.dp else 2.dp, shape)
            .clip(shape).background(fill).paperTexture().border(1.3.dp, if (enabled) WarmLine else Color(0xFFD9CEC3), shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (enabled) Ink else Muted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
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
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 26.dp), contentAlignment = Alignment.Center) {
            SukiDialogCard(title, dismiss, Modifier.widthIn(max = 360.dp).fillMaxWidth()) {
                content()
                if (button != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        if (cancelLabel != null) Primary(cancelLabel, cancel, Modifier.weight(1f), quiet = true)
                        Primary(button, confirm, Modifier.weight(1f), enabled)
                    }
                }
            }
        }
    }
}

@Composable
private fun SukiDialogCard(
    title: String,
    dismiss: () -> Unit,
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { withFrameNanos { }; visible = true }
    val motion = animateFloatAsState(if (visible) 1f else 0f, spring(.68f, 540f), label = "paper dialog")
    val shape = RoundedCornerShape(topStart = 26.dp, topEnd = 21.dp, bottomStart = 22.dp, bottomEnd = 26.dp)
    Column(
        modifier.graphicsLayer {
            val progress = motion.value
            scaleX = .91f + .09f * progress
            scaleY = scaleX
            alpha = (.05f + progress).coerceIn(0f, 1f)
        }.shadow(6.dp, shape).clip(shape).background(CreamCard).paperTexture()
            .border(1.6.dp, WarmLine, shape).verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Mascot(Modifier.size(37.dp))
            Text(title, Modifier.weight(1f), color = Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Box(
                Modifier.size(44.dp).clip(CircleShape).press(dismiss).semantics { contentDescription = "关闭" },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(29.dp).clip(CircleShape).background(PaleGold).border(1.dp, WarmLine, CircleShape), contentAlignment = Alignment.Center) {
                    Text("×", color = Ink, fontSize = 18.sp)
                }
            }
        }
        content()
    }
}

@Composable
fun SukiNotice(message: String) {
    Row(
        Modifier.widthIn(max = 340.dp).clip(RoundedCornerShape(24.dp)).background(CreamCard)
            .border(1.25.dp, WarmLine, RoundedCornerShape(24.dp)).paperTexture().padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Mascot(Modifier.size(29.dp))
        Text(message, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun SukiField(
    value: String, change: (String) -> Unit, hint: String, modifier: Modifier = Modifier,
    singleLine: Boolean = true, visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    val shape = RoundedCornerShape(16.dp)
    BasicTextField(
        value, change, modifier.fillMaxWidth().heightIn(min = 44.dp),
        singleLine = singleLine, maxLines = if (singleLine) 1 else 3,
        visualTransformation = visualTransformation,
        textStyle = TextStyle(color = Ink, fontSize = 14.sp), cursorBrush = SolidColor(WarmLine),
        decorationBox = { inner ->
            Box(
                Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).clip(shape).background(Color(0xFFFFF7E8))
                    .border(1.dp, Color(0xFFDDBA94), shape).padding(horizontal = 13.dp, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) Text(hint, color = Muted, fontSize = 13.sp)
                inner()
            }
        },
    )
}

@Composable
fun SukiSwitch(checked: Boolean, update: (Boolean) -> Unit) {
    val position by animateDpAsState(if (checked) 25.dp else 3.dp, spring(.65f, 460f), label = "paper switch")
    val fill by animateColorAsState(if (checked) Gold else HouseFloor, label = "paper switch fill")
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier.size(54.dp, 48.dp).toggleable(checked, interactionSource = interaction, indication = null, role = Role.Switch, onValueChange = update),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(50.dp, 26.dp).clip(CircleShape).background(fill).border(1.dp, WarmLine, CircleShape)) {
            Box(Modifier.align(Alignment.CenterStart).offset(x = position).size(22.dp).clip(CircleShape)
                .background(CreamCard).border(1.25.dp, WarmLine, CircleShape), contentAlignment = Alignment.Center) {
                if (checked) Text("✓", color = WarmLine, fontSize = 11.sp)
            }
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
