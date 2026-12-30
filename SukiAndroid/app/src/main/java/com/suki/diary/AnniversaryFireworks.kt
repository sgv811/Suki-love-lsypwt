package com.suki.diary

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private const val ShowMillis = 6400
private const val FirstBurst = 1.78f
private const val Turn = (2 * PI).toFloat()
private val Night = Color(0xFF18122C)
private val Champagne = Color(0xFFFFD997)
private val Starlight = Color(0xFFFFF5DE)
private val Palettes = listOf(
    listOf(Color(0xFFFF9FBE), Color(0xFFFFD0E3), Color(0xFFFFC095)),
    listOf(Color(0xFF81CCFF), Color(0xFFCCEDFF), Color(0xFFA7ADFF)),
    listOf(Color(0xFFB8A2FF), Color(0xFFF3C6FF), Color(0xFFB7C7FF)),
    listOf(Color(0xFF83E3C1), Color(0xFFD1FFF2), Color(0xFF9EDCFF)),
    listOf(Color(0xFFFFB570), Color(0xFFFFDE9B), Color(0xFFFFA2B0)),
)

@Composable
internal fun AnniversaryFireworks(seed: Int, onFinished: () -> Unit) {
    val elapsed = remember(seed) { Animatable(0f) }
    val show = remember(seed) { FireworkShow(Random(seed)) }
    LaunchedEffect(seed) {
        elapsed.animateTo(ShowMillis / 1000f, tween(ShowMillis, easing = LinearEasing))
        onFinished()
    }
    // The activity hosts this draw-only layer above navigation, with no pointer handlers.
    Canvas(Modifier.fillMaxSize()) {
        val time = elapsed.value
        val shade = smooth(0f, .72f, time) * (1f - smooth(4.85f, 6.35f, time))
        drawRect(Night.copy(alpha = .34f * shade))
        val scale = size.minDimension
        drawGathering(show.incoming, time, scale)
        for (burst in show.bursts) drawBurst(burst, time - burst.start, scale)
    }
}

private data class IncomingStar(
    val origin: Offset,
    val start: Float,
    val arrival: Float,
    val bend: Float,
    val radius: Float,
    val color: Color,
)

private data class Ember(
    val direction: Offset,
    val reach: Float,
    val lifetime: Float,
    val radius: Float,
    val delay: Float,
    val color: Color,
    val star: Boolean,
)

private data class Burst(
    val origin: Offset,
    val start: Float,
    val radius: Float,
    val tint: Color,
    val embers: List<Ember>,
)

private class FireworkShow(random: Random) {
    val incoming = List(156) { index ->
        val alongEdge = random.between(.01f, .99f)
        val origin = when (index % 4) {
            0 -> Offset(alongEdge, -.03f)
            1 -> Offset(1.03f, alongEdge)
            2 -> Offset(alongEdge, 1.03f)
            else -> Offset(-.03f, alongEdge)
        }
        IncomingStar(
            origin, random.between(0f, .62f), random.between(1.30f, FirstBurst),
            random.between(-.48f, .70f), random.between(.0013f, .0037f),
            (Palettes[index % Palettes.size] + Champagne).random(random),
        )
    }
    private val outerOrigins = listOf(
        Offset(.23f, .23f), Offset(.76f, .33f), Offset(.28f, .69f),
        Offset(.76f, .73f), Offset(.49f, .85f), Offset(.52f, .17f),
        Offset(.16f, .48f), Offset(.87f, .52f), Offset(.54f, .62f),
    ).shuffled(random)
    val bursts = buildList {
        add(makeBurst(random, Offset(.5f, .5f), FirstBurst, .62f, listOf(Champagne, Starlight, Color(0xFFBFE6FF)), 210))
        val palettes = Palettes.shuffled(random)
        outerOrigins.forEachIndexed { index, origin ->
            val position = origin + Offset(random.between(-.055f, .055f), random.between(-.065f, .065f))
            val start = 2.12f + index * .26f + random.between(0f, .14f)
            add(makeBurst(random, position, start, random.between(.23f, .41f), palettes[index % palettes.size], 82))
        }
    }
}

private fun makeBurst(
    random: Random, origin: Offset, start: Float, radius: Float, palette: List<Color>, count: Int,
): Burst {
    val rotation = random.between(0f, Turn)
    val embers = List(count) { index ->
        val angle = rotation + Turn * (index + random.nextFloat()) / count
        Ember(
            Offset(cos(angle), sin(angle)), random.between(.36f, 1.19f), random.between(.94f, 1.87f),
            random.between(.0010f, .0031f), random.between(0f, .145f), palette.random(random),
            index % 11 == 0,
        )
    }
    return Burst(origin, start, radius, palette.first(), embers)
}

private fun DrawScope.drawGathering(incoming: List<IncomingStar>, time: Float, scale: Float) {
    if (time > FirstBurst + .13f) return
    for (star in incoming) {
        if (time < star.start || time > star.arrival) continue
        val progress = (time - star.start) / (star.arrival - star.start)
        val vector = pixel(star.origin) - center
        val head = gatheringPosition(vector, progress, star.bend)
        val tail = gatheringPosition(vector, (progress - .10f).coerceAtLeast(0f), star.bend)
        val light = smooth(0f, .25f, progress) * (1f - smooth(.88f, 1f, progress))
        val radius = star.radius * scale
        drawLine(star.color.copy(alpha = .22f * light), tail, head, radius * 2.9f, StrokeCap.Round)
        drawLine(star.color.copy(alpha = .57f * light), tail + (head - tail) * .38f, head, radius, StrokeCap.Round)
        drawCircle(Starlight.copy(alpha = .89f * light), radius, head)
    }

    val energy = smooth(.96f, FirstBurst, time) * (1f - smooth(FirstBurst, FirstBurst + .13f, time))
    if (energy > 0f) {
        drawHalo(center, scale * (.048f + .081f * energy), Champagne, .55f * energy)
        drawCircle(Starlight.copy(alpha = .85f * energy), scale * (.003f + .009f * energy), center)
    }
}

private fun DrawScope.gatheringPosition(vector: Offset, progress: Float, bend: Float): Offset {
    val distance = 1f - progress * progress * (2f - progress)
    val angle = bend * progress
    val curved = Offset(vector.x * cos(angle) - vector.y * sin(angle), vector.x * sin(angle) + vector.y * cos(angle))
    return center + curved * distance
}

private fun DrawScope.drawBurst(burst: Burst, age: Float, scale: Float) {
    if (age < 0f || age > 2.02f) return
    val origin = pixel(burst.origin)
    val flash = smooth(0f, .09f, age) * (1f - smooth(.09f, .45f, age))
    if (flash > 0f) drawHalo(origin, scale * burst.radius * (.18f + age * .55f), burst.tint, flash * .44f)
    for (ember in burst.embers) {
        val time = age - ember.delay
        if (time <= 0f || time >= ember.lifetime) continue
        val radius = scale * ember.radius
        val velocity = ember.direction * (scale * burst.radius * ember.reach)
        val head = emberPosition(origin, velocity, scale, time)
        val tail = emberPosition(origin, velocity, scale, (time - .18f).coerceAtLeast(0f))
        val light = smooth(0f, .08f, time) * (1f - smooth(ember.lifetime * .35f, ember.lifetime, time))
        drawLine(ember.color.copy(alpha = .19f * light), tail, head, radius * 3.4f, StrokeCap.Round)
        drawLine(ember.color.copy(alpha = .82f * light), tail + (head - tail) * .27f, head, radius, StrokeCap.Round)
        drawCircle(Starlight.copy(alpha = .86f * light), radius * .94f, head)
        if (ember.star && time > .23f) {
            val glint = smooth(.23f, .42f, time) * (.66f + .34f * sin(time * 19f + ember.reach * Turn)) * light
            val ray = radius * 3.7f
            val color = Starlight.copy(alpha = .75f * glint)
            drawLine(color, head - Offset(ray, 0f), head + Offset(ray, 0f), radius * .7f)
            drawLine(color, head - Offset(0f, ray), head + Offset(0f, ray), radius * .7f)
        }
    }
}

private fun emberPosition(origin: Offset, velocity: Offset, scale: Float, time: Float): Offset =
    origin + velocity * (time / (time + .44f)) + Offset(0f, scale * .066f * time * time)

private fun DrawScope.drawHalo(origin: Offset, radius: Float, tint: Color, alpha: Float) {
    val glow = Brush.radialGradient(
        0f to Starlight.copy(alpha = alpha),
        .30f to tint.copy(alpha = alpha * .57f),
        1f to tint.copy(alpha = 0f),
        center = origin, radius = radius,
    )
    drawCircle(glow, radius, origin)
}

private fun DrawScope.pixel(unit: Offset) = Offset(unit.x * size.width, unit.y * size.height)

private fun smooth(start: Float, end: Float, value: Float): Float {
    val fraction = ((value - start) / (end - start)).coerceIn(0f, 1f)
    return fraction * fraction * (3f - 2f * fraction)
}

private fun Random.between(min: Float, max: Float) = min + nextFloat() * (max - min)
