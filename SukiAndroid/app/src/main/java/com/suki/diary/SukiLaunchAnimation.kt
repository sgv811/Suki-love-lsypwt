package com.suki.diary

import androidx.compose.ui.platform.LocalInspectionMode

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

private const val LaunchDurationMillis = 1500
private const val ApproachDurationMillis = 1050
private const val FadeDurationMillis = 230
private val ApproachEasing = CubicBezierEasing(.32f, 0f, .25f, 1f)
private const val ArtworkSize = 432
private val ArtworkPixels = IntSize(ArtworkSize, ArtworkSize)

@Composable
internal fun SukiLaunchAnimation(onFinished: () -> Unit) {
    val inspection = LocalInspectionMode.current
    val progress = remember(inspection) { Animatable(if (inspection) .65f else 0f) }
    val artwork = ImageBitmap.imageResource(R.drawable.ic_suki_artwork)
    val layers = remember { LaunchArtworkLayers() }
    LaunchedEffect(Unit) {
        if (inspection) return@LaunchedEffect
        progress.animateTo(1f, tween(LaunchDurationMillis, easing = LinearEasing))
        onFinished()
    }
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val elapsed = progress.value * LaunchDurationMillis
            val fade = ((elapsed - (LaunchDurationMillis - FadeDurationMillis)) / FadeDurationMillis).coerceIn(0f, 1f)
            alpha = 1f - FastOutSlowInEasing.transform(fade)
        }.background(Paper).pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent().changes.forEach { it.consume() }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(204.dp).graphicsLayer { shape = RoundedCornerShape(22); clip = true }) {
            val elapsed = progress.value * LaunchDurationMillis
            val approach = ApproachEasing.transform((elapsed / ApproachDurationMillis).coerceIn(0f, 1f))
            val separation = (1f - approach) * 52f
            val original = ((approach - .88f) / .12f).coerceIn(0f, 1f)
            scale(size.width / ArtworkSize, size.height / ArtworkSize, pivot = Offset.Zero) {
                drawImage(artwork, dstSize = ArtworkPixels)
                if (original < 1f) {
                    layers.drawBackground(this)
                    translate(left = -separation) {
                        clipPath(layers.leftPerson) { drawImage(artwork, dstSize = ArtworkPixels) }
                    }
                    translate(left = separation) {
                        clipPath(layers.rightPerson) { drawImage(artwork, dstSize = ArtworkPixels) }
                    }
                    if (original > 0f) drawImage(artwork, dstSize = ArtworkPixels, alpha = original)
                }
            }
        }
    }
}

private class LaunchArtworkLayers {
    // Silhouettes in the source icon's 432 × 432 coordinate space.
    val leftPerson = path(
        "M102 357 C107 341 114 327 128 317 L125 311 Q125 301 141 296 " +
            "C133 290 126 280 123 268 Q120 257 126 252 Q120 252 117 247 " +
            "Q130 244 137 235 L127 231 Q146 224 159 228 L156 221 " +
            "Q172 220 183 227 Q194 225 201 232 L194 235 Q209 237 215 247 L209 249 " +
            "Q214 253 214 263 Q205 271 200 283 Q193 299 198 311 " +
            "Q208 315 212 327 Q222 339 226 358 Q215 357 208 355 Q187 353 170 362 " +
            "Q148 344 128 354 Q118 351 102 357 Z",
    )
    val rightPerson = path(
        "M198 304 Q193 285 204 271 Q215 254 238 254 L244 259 " +
            "Q245 251 253 251 L261 256 Q270 249 282 258 Q291 266 296 282 " +
            "Q299 291 299 301 Q309 316 306 328 Q311 337 301 347 L294 352 L299 364 " +
            "Q278 362 260 376 Q244 364 221 359 Q218 344 211 334 L217 325 Q206 319 198 304 Z",
    )
    private val people = Path.combine(PathOperation.Union, leftPerson, rightPerson)
    private val calendar = path("M111 165 L307 165 L303 264 Q301 286 283 295 Q274 300 259 300 L139 299 Q119 298 105 283 Q95 273 97 254 Z")
    private val farCloud = path("M0 317 Q61 306 91 319 Q114 298 148 320 Q171 329 195 333 Q225 313 250 333 Q277 316 304 335 Q325 323 344 319 Q373 299 432 315 V432 H0 Z")
    private val nearCloud = path("M0 362 Q67 352 91 354 Q113 347 135 355 Q155 347 175 361 Q203 346 226 358 Q245 361 260 376 Q276 363 299 363 Q333 347 356 356 Q384 339 432 350 V432 H0 Z")

    fun drawBackground(scope: DrawScope) = with(scope) {
        clipPath(people) {
            drawRect(Brush.verticalGradient(listOf(Color(0xFFF49988), Color(0xFFFEC39B)), 220f, 380f))
            drawPath(farCloud, Brush.verticalGradient(listOf(Color(0xFFFFDCC1), Color(0xFFFFBF96)), 310f, 385f))
            drawPath(calendar, Color(0xFFFEEADA))
            drawPath(calendar, Color(0xFF79392D), style = Stroke(2.5f))
            drawPath(nearCloud, Color(0xFFFFDAC1))
        }
    }

    private fun path(data: String): Path = PathParser().parsePathString(data).toPath()
}
