package com.samyak.emojiartstudio.ui.components

import android.graphics.Path as AndroidPath
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.samyak.emojiartstudio.engine.HeartRenderer
import com.samyak.emojiartstudio.model.ProcessingParticles
import com.samyak.emojiartstudio.ui.theme.AccentGold
import com.samyak.emojiartstudio.ui.theme.Obsidian
import com.samyak.emojiartstudio.ui.theme.TextSecondary
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Full-bleed live processing screen shown immediately after tapping ✓ on Crop Photo:
 *  - Center viewport: ~1,400 glowing floating hearts colored from the user's cropped photo
 *    converging smoothly along curved arcs in real time with generation progress.
 *  - Bottom safe HUD: crisp tabular percentage, status label, and thin gold progress bar.
 */
@Composable
fun ProcessingAssemblyOverlay(
    progress: Float,
    statusLabel: String,
    particles: ProcessingParticles?,
    modifier: Modifier = Modifier
) {
    val smoothedProgress = remember { Animatable(0.05f) }
    LaunchedEffect(progress) {
        val target = progress.coerceIn(0.05f, 1f)
        if (target > smoothedProgress.value) {
            smoothedProgress.animateTo(
                targetValue = target,
                animationSpec = tween(durationMillis = 320, easing = LinearEasing)
            )
        } else {
            smoothedProgress.snapTo(target)
        }
    }

    val animatedBar by animateFloatAsState(
        targetValue = progress.coerceIn(0.05f, 1f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "processingBar"
    )

    val driftTransition = rememberInfiniteTransition(label = "processingDrift")
    val driftPhase by driftTransition.animateFloat(
        initialValue = 0f,
        targetValue = (PI * 2.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "driftPhase"
    )

    val heartPaint = remember { HeartRenderer.createHeartPaint() }
    val heartPath = remember { AndroidPath() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Obsidian)
    ) {
        // Live floating-heart assembly viewport aligned identically with MosaicCanvasViewer
        Canvas(
            modifier = Modifier.fillMaxSize()
        ) {
            val viewW = size.width
            val viewH = size.height
            if (viewW <= 1f || viewH <= 1f) return@Canvas

            val nativeCanvas = drawContext.canvas.nativeCanvas

            if (particles == null || particles.count == 0) {
                // Brief ambient sparkle pulse while the newly cropped photo decodes.
                val cx = viewW * 0.5f
                val cy = viewH * 0.45f
                val radius = minOf(viewW, viewH) * 0.14f
                for (i in 0 until 12) {
                    val angle = driftPhase * 0.6f + (i / 12f) * (PI * 2.0).toFloat()
                    val r = radius * (0.65f + 0.35f * sin(driftPhase + i * 0.9f))
                    val px = cx + cos(angle) * r
                    val py = cy + sin(angle) * r
                    val pulse = 0.4f + 0.6f * (0.5f + 0.5f * sin(driftPhase * 1.4f + i * 0.7f))
                    val sizePx = 22f + pulse * 14f
                    val alpha = (pulse * 190f).toInt().coerceIn(0, 255)
                    HeartRenderer.drawHeart(
                        canvas = nativeCanvas,
                        path = heartPath,
                        paint = heartPaint,
                        colorArgb = (alpha shl 24) or 0xFFD60A,
                        left = px - sizePx * 0.5f,
                        top = py - sizePx * 0.5f,
                        cellSize = sizePx
                    )
                }
                return@Canvas
            }

            drawProcessingParticles(
                nativeCanvas = nativeCanvas,
                heartPath = heartPath,
                heartPaint = heartPaint,
                particles = particles,
                viewW = viewW,
                viewH = viewH,
                progress = smoothedProgress.value,
                driftPhase = driftPhase,
                globalAlpha = 1f
            )
        }

        // Bottom safe HUD: tabular percentage + status label + thin gold progress bar
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.72f),
                            Color.Black.copy(alpha = 0.94f)
                        )
                    )
                )
                .navigationBarsPadding()
                .padding(horizontal = 36.dp)
                .padding(top = 40.dp, bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val pct = (smoothedProgress.value * 100f).roundToInt().coerceIn(0, 100)
            Text(
                text = "$pct%",
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                    letterSpacing = (-0.5).sp
                ),
                color = Color.White
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(14.dp))
            LinearProgressIndicator(
                progress = { animatedBar },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = AccentGold,
                trackColor = Color.White.copy(alpha = 0.14f),
                strokeCap = StrokeCap.Round
            )
        }
    }
}

/**
 * Brief lock-in overlay rendered directly on top of the popping-in finished mosaic
 * so the final assembled hearts visibly snap and dissolve into the crisp result.
 */
@Composable
fun ProcessingLockInParticlesOverlay(
    particles: ProcessingParticles,
    revealProgress: Float,
    modifier: Modifier = Modifier
) {
    val heartPaint = remember { HeartRenderer.createHeartPaint() }
    val heartPath = remember { AndroidPath() }

    Canvas(modifier = modifier.fillMaxSize()) {
        val viewW = size.width
        val viewH = size.height
        if (viewW <= 1f || viewH <= 1f) return@Canvas

        val fadeOut = (1f - revealProgress).coerceIn(0f, 1f)
        val smoothFade = fadeOut * fadeOut
        if (smoothFade <= 0.01f) return@Canvas

        drawProcessingParticles(
            nativeCanvas = drawContext.canvas.nativeCanvas,
            heartPath = heartPath,
            heartPaint = heartPaint,
            particles = particles,
            viewW = viewW,
            viewH = viewH,
            progress = 1f,
            driftPhase = 0f,
            globalAlpha = smoothFade
        )
    }
}

private fun drawProcessingParticles(
    nativeCanvas: android.graphics.Canvas,
    heartPath: AndroidPath,
    heartPaint: android.graphics.Paint,
    particles: ProcessingParticles,
    viewW: Float,
    viewH: Float,
    progress: Float,
    driftPhase: Float,
    globalAlpha: Float
) {
    val imgAspect = particles.aspectRatio.coerceAtLeast(0.1f)
    val fitW: Float
    val fitH: Float
    if (viewW / viewH > imgAspect) {
        fitH = viewH
        fitW = fitH * imgAspect
    } else {
        fitW = viewW
        fitH = fitW / imgAspect
    }
    val fitLeft = (viewW - fitW) * 0.5f
    val fitTop = (viewH - fitH) * 0.5f
    val baseCellPx = (fitW / particles.cols.toFloat().coerceAtLeast(1f)) * 0.96f
    val maxDim = maxOf(viewW, viewH)

    val count = particles.count
    val targetNX = particles.targetNormX
    val targetNY = particles.targetNormY
    val colors = particles.colors
    val startOX = particles.startOffsetX
    val startOY = particles.startOffsetY
    val arcX = particles.arcCurveX
    val arcY = particles.arcCurveY
    val delays = particles.delays
    val scales = particles.scales

    for (i in 0 until count) {
        val delay = delays[i]
        val span = (1f - delay).coerceAtLeast(0.25f)
        val localT = ((progress - delay) / span).coerceIn(0f, 1f)

        // Smooth cubic-out deceleration so hearts glide cleanly into exact portrait targets.
        val inv = 1f - localT
        val eased = 1f - inv * inv * inv
        val remain = 1f - eased
        val arc = sin(localT * PI.toFloat()) * remain

        // Gentle alive float while building that settles completely to 0 at lock-in.
        val floatAmp = remain * 10f
        val floatX = sin(driftPhase + i * 0.37f) * floatAmp
        val floatY = cos(driftPhase * 0.9f + i * 0.53f) * floatAmp

        val tx = fitLeft + targetNX[i] * fitW
        val ty = fitTop + targetNY[i] * fitH
        val px = tx + startOX[i] * maxDim * remain + arcX[i] * maxDim * arc + floatX
        val py = ty + startOY[i] * maxDim * remain + arcY[i] * maxDim * arc + floatY

        val sizePx = baseCellPx * (1f + (scales[i] - 1f) * remain)
        val fadeIn = smoothStep(0f, 0.14f, progress.coerceAtLeast(localT))
        val alphaF = (fadeIn * (0.45f + 0.55f * eased) * globalAlpha).coerceIn(0f, 1f)
        if (alphaF <= 0.02f) continue

        val aByte = (alphaF * 255f).toInt().coerceIn(0, 255)
        val argb = (aByte shl 24) or (colors[i] and 0x00FFFFFF)
        HeartRenderer.drawHeart(
            canvas = nativeCanvas,
            path = heartPath,
            paint = heartPaint,
            colorArgb = argb,
            left = px - sizePx * 0.5f,
            top = py - sizePx * 0.5f,
            cellSize = sizePx
        )
    }
}

private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
