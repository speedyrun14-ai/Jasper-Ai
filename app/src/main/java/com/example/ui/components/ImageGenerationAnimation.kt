package com.example.ui.components

import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class DiffusionLobe(
    val cx: Float,
    val cy: Float,
    val rx: Float,
    val ry: Float,
    val r: Float,
    val fx: Float,
    val fy: Float,
    val px: Float,
    val py: Float,
    val c0: Color,
    val c1: Color
)

private val LIQUID_SILVER_LOBES = listOf(
    DiffusionLobe(0.32f, 0.34f, 0.24f, 0.20f, 0.52f, 1f, 1f, 0.0f, 1.2f, Color.White.copy(alpha = 0.42f), Color(180, 185, 198, 31)),
    DiffusionLobe(0.68f, 0.62f, 0.22f, 0.24f, 0.50f, 1f, 2f, 2.1f, 0.4f, Color(235, 238, 246, 92), Color(140, 146, 160, 26)),
    DiffusionLobe(0.52f, 0.48f, 0.26f, 0.18f, 0.46f, 2f, 1f, 4.0f, 2.6f, Color.White.copy(alpha = 0.30f), Color(200, 205, 216, 20)),
    DiffusionLobe(0.28f, 0.70f, 0.18f, 0.22f, 0.44f, 1f, 1f, 1.1f, 3.9f, Color(195, 202, 216, 71), Color(110, 116, 130, 15)),
    DiffusionLobe(0.72f, 0.28f, 0.20f, 0.18f, 0.42f, 2f, 2f, 3.3f, 5.0f, Color(248, 249, 252, 82), Color(160, 166, 180, 18))
)

private val OBSIDIAN_FRAME_BASE = Color(0xFF0D0D10)
private val DARK_SCULPT_LOBES_COLOR = Color(0xFF0A0A0C)

/**
 * Pure Compose implementation of the supplied Jasper Image Generation loading animation
 * (jasper_image_generation_animation_78267ad7.html): obsidian #0d0d10 frame, 26dp corner radius,
 * 5 Screen-blended liquid-silver radial lobes + sculpting shadow lobe on a 10s loop, subtle
 * micro-grain dot texture, and 3.6s 118-degree glass sheen glide — zero overlays or extra text.
 */
@Composable
fun ImageGenerationLoadingCard(
    animationsEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val transition = if (animationsEnabled) {
        rememberInfiniteTransition(label = "jasper_image_generation")
    } else {
        null
    }
    val phase: Float = transition?.animateFloat(
        initialValue = 0f,
        targetValue = (PI * 2.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 10_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "diffusion_phase"
    )?.value ?: (PI * 0.3).toFloat()

    val sheenProgress: Float = transition?.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3_600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "glass_sheen"
    )?.value ?: 0.5f

    val shape = RoundedCornerShape(26.dp)
    val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = 1.24f
                scaleY = 1.24f
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .blur(22.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
    } else {
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = 1.24f
                scaleY = 1.24f
                compositingStrategy = CompositingStrategy.Offscreen
            }
    }

    Surface(
        shape = shape,
        color = OBSIDIAN_FRAME_BASE,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        shadowElevation = 18.dp,
        modifier = modifier
            .widthIn(max = 276.dp)
            .fillMaxWidth(0.78f)
            .aspectRatio(1f)
            .semantics { contentDescription = "Generating image" }
            .testTag("image_generation_loading_animation")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .background(OBSIDIAN_FRAME_BASE)
                .drawWithContent {
                    drawContent()
                    // Inset specular rim highlights matching CSS box-shadow inset top/bottom
                    drawLine(
                        color = Color.White.copy(alpha = 0.28f),
                        start = Offset(20.dp.toPx(), 1f),
                        end = Offset(size.width - 20.dp.toPx(), 1f),
                        strokeWidth = 1.2.dp.toPx()
                    )
                    drawLine(
                        color = Color.White.copy(alpha = 0.06f),
                        start = Offset(20.dp.toPx(), size.height - 1f),
                        end = Offset(size.width - 20.dp.toPx(), size.height - 1f),
                        strokeWidth = 1.dp.toPx()
                    )
                }
        ) {
            // 1. Aurora liquid-silver & dark sculpting diffusion canvas
            Canvas(modifier = blurModifier) {
                val w = size.width
                val h = size.height
                val minDim = minOf(w, h)
                val softRadiusMultiplier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 1.0f else 1.28f

                drawRect(color = OBSIDIAN_FRAME_BASE, size = Size(w, h))

                LIQUID_SILVER_LOBES.forEachIndexed { index, lobe ->
                    val cx = w * (lobe.cx + lobe.rx * sin(phase * lobe.fx + lobe.px))
                    val cy = h * (lobe.cy + lobe.ry * cos(phase * lobe.fy + lobe.py))
                    val radius = minDim * lobe.r * softRadiusMultiplier * (0.9f + 0.12f * sin(phase * 2f + index * 1.3f))
                    val center = Offset(cx, cy)

                    drawCircle(
                        brush = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to lobe.c0,
                                0.5f to lobe.c1,
                                1.0f to OBSIDIAN_FRAME_BASE.copy(alpha = 0f)
                            ),
                            center = center,
                            radius = radius
                        ),
                        radius = radius,
                        center = center,
                        blendMode = BlendMode.Screen
                    )
                }

                // Sculpting shadow lobe for depth & dynamic obsidian contrast
                val sx = w * (0.5f + 0.28f * cos(phase + 0.7f))
                val sy = h * (0.5f + 0.28f * sin(phase * 2f + 1.5f))
                val sr = minDim * 0.48f * softRadiusMultiplier
                val sCenter = Offset(sx, sy)
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to DARK_SCULPT_LOBES_COLOR.copy(alpha = 0.55f),
                            1.0f to DARK_SCULPT_LOBES_COLOR.copy(alpha = 0f)
                        ),
                        center = sCenter,
                        radius = sr
                    ),
                    radius = sr,
                    center = sCenter,
                    blendMode = BlendMode.SrcOver
                )
            }

            // 2. Subtle atmospheric micro-grain overlay (.grain-layer)
            Canvas(modifier = Modifier.fillMaxSize()) {
                val step = 6.dp.toPx().coerceAtLeast(6f)
                val dotRadius = 0.55.dp.toPx()
                val dotColor = Color.White.copy(alpha = 0.045f)
                var y = step * 0.5f
                var row = 0
                while (y < size.height) {
                    var x = if (row % 2 == 0) step * 0.5f else step
                    while (x < size.width) {
                        drawCircle(
                            color = dotColor,
                            radius = dotRadius,
                            center = Offset(x, y)
                        )
                        x += step
                    }
                    y += step
                    row++
                }
            }

            // 3. Diagonal liquid-glass sheen glide (.glass-sheen @ 118deg)
            val sheenAlpha = if (animationsEnabled) 1f else 0.35f
            val sheenMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier
                    .fillMaxSize()
                    .blur(10.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
            } else {
                Modifier.fillMaxSize()
            }
            Canvas(modifier = sheenMod) {
                val shiftX = (-0.55f + 1.10f * sheenProgress) * size.width
                val shiftY = (-0.12f + 0.24f * sheenProgress) * size.height
                val diagStart = Offset(shiftX - size.width * 0.45f, shiftY - size.height * 0.24f)
                val diagEnd = Offset(shiftX + size.width * 1.45f, shiftY + size.height * 1.24f)
                drawRect(
                    brush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0.34f to Color.White.copy(alpha = 0f),
                            0.44f to Color.White.copy(alpha = 0.04f * sheenAlpha),
                            0.50f to Color.White.copy(alpha = 0.22f * sheenAlpha),
                            0.56f to Color.White.copy(alpha = 0.04f * sheenAlpha),
                            0.66f to Color.White.copy(alpha = 0f)
                        ),
                        start = diagStart,
                        end = diagEnd
                    ),
                    size = size
                )
            }
        }
    }
}
