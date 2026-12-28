package com.samyak.emojiartstudio.ui.components

import android.graphics.Color as AndroidColor
import android.graphics.Path as AndroidPath
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import com.samyak.emojiartstudio.engine.HeartRenderer
import com.samyak.emojiartstudio.model.BannerAsset
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

private const val ASSEMBLY_DURATION_MS = 2500
private const val SHIMMER_CYCLE_MS = 4800

/**
 * Renders the Home Screen hero portrait with a smooth 2.5-second cinematic particle assembly:
 *  - Stage 1 (0.0–1.6s): Glowing colored hearts float in from all four edges along curved arcs.
 *  - Stage 2 (1.4–2.5s): Particles lock cleanly into place while the full-res portrait cross-fades in.
 *  - Stage 3 (2.5s+): Portrait rests completely still with a soft, unhurried highlight shimmer.
 */
@Composable
fun AnimatedBannerHero(
    asset: BannerAsset,
    modifier: Modifier = Modifier
) {
    val bannerImage = remember(asset.bitmap) { asset.bitmap.asImageBitmap() }
    val assembly = remember(asset) { Animatable(0f) }
    val heartPaint = remember { HeartRenderer.createHeartPaint() }
    val heartPath = remember { AndroidPath() }

    LaunchedEffect(asset) {
        if (assembly.value < 1f) {
            assembly.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = ASSEMBLY_DURATION_MS,
                    easing = LinearEasing
                )
            )
        }
    }

    val shimmerTransition = rememberInfiniteTransition(label = "homeBannerShimmer")
    val shimmerPhase by shimmerTransition.animateFloat(
        initialValue = 0f,
        targetValue = (PI * 2.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = SHIMMER_CYCLE_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerPhase"
    )

    Box(
        modifier = modifier,
        contentAlignment = Alignment.BottomCenter
    ) {
        // Full-resolution crisp portrait cross-fades smoothly underneath as floating hearts arrive.
        Image(
            bitmap = bannerImage,
            contentDescription = "Artistic multicolor heart portrait",
            contentScale = ContentScale.Fit,
            alignment = Alignment.BottomCenter,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = assembly.value
                    alpha = smoothStep(0.50f, 0.94f, p)
                }
        )

        // Zero-allocation Canvas drawing flying assembly hearts and delicate post-settle shimmer.
        Canvas(modifier = Modifier.fillMaxSize()) {
            val viewW = size.width
            val viewH = size.height
            if (viewW <= 1f || viewH <= 1f) return@Canvas

            val imgAspect = asset.bitmap.width.toFloat() / asset.bitmap.height.toFloat().coerceAtLeast(1f)
            val fitW: Float
            val fitH: Float
            if (viewW / viewH > imgAspect) {
                fitH = viewH
                fitW = fitH * imgAspect
            } else {
                fitW = viewW
                fitH = fitW / imgAspect
            }
            // Match ContentScale.Fit + Alignment.BottomCenter
            val fitLeft = (viewW - fitW) * 0.5f
            val fitTop = viewH - fitH
            val baseCellPx = (fitW / asset.cols.toFloat().coerceAtLeast(1f)) * 1.45f

            val progress = assembly.value
            val nativeCanvas = drawContext.canvas.nativeCanvas
            val maxDim = maxOf(viewW, viewH)

            if (progress < 0.995f) {
                val count = asset.particleCount
                val targetNX = asset.targetNormX
                val targetNY = asset.targetNormY
                val colors = asset.colors
                val startOX = asset.startOffsetX
                val startOY = asset.startOffsetY
                val arcX = asset.arcCurveX
                val arcY = asset.arcCurveY
                val delays = asset.delays
                val scales = asset.scales

                // Fade flying particles seamlessly into the settled crisp bitmap during the last 24%.
                val globalFadeOut = 1f - smoothStep(0.76f, 1.0f, progress)

                for (i in 0 until count) {
                    val delay = delays[i]
                    val span = (1f - delay).coerceAtLeast(0.25f)
                    val localT = ((progress - delay) / span).coerceIn(0f, 1f)
                    if (localT <= 0f) continue

                    // Smooth quintic ease-out for weightless deceleration into final lock.
                    val inv = 1f - localT
                    val eased = 1f - inv * inv * inv * inv * inv
                    val remain = 1f - eased
                    val arc = sin(localT * PI.toFloat()) * remain

                    val tx = fitLeft + targetNX[i] * fitW
                    val ty = fitTop + targetNY[i] * fitH
                    val px = tx + startOX[i] * maxDim * remain + arcX[i] * maxDim * arc
                    val py = ty + startOY[i] * maxDim * remain + arcY[i] * maxDim * arc

                    val sizePx = baseCellPx * (1f + (scales[i] - 1f) * remain)
                    val fadeIn = smoothStep(0f, 0.16f, localT)
                    val alphaF = (fadeIn * globalFadeOut).coerceIn(0f, 1f)
                    if (alphaF <= 0.02f) continue

                    val baseColor = colors[i]
                    val aByte = (alphaF * 255f).toInt().coerceIn(0, 255)
                    val argb = (aByte shl 24) or (baseColor and 0x00FFFFFF)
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

            // Subtle ambient highlight shimmer once assembled (zero distraction, keeps portrait alive).
            val shimmerRamp = smoothStep(0.78f, 1.0f, progress)
            if (shimmerRamp > 0.01f) {
                val shimmerIdx = asset.shimmerIndices
                val phases = asset.shimmerPhases
                val targetNX = asset.targetNormX
                val targetNY = asset.targetNormY
                val colors = asset.colors
                val pulseHeartSize = baseCellPx * 1.15f
                val haloSize = baseCellPx * 2.1f

                for (k in shimmerIdx.indices) {
                    val idx = shimmerIdx[k]
                    val wave = 0.5f + 0.5f * sin(shimmerPhase + phases[k])
                    // Sharpen pulse so only a small handful of highlights sparkle softly at a time.
                    val sparkle = wave.toDouble().pow(5.0).toFloat() * shimmerRamp
                    if (sparkle < 0.06f) continue

                    val cx = fitLeft + targetNX[idx] * fitW
                    val cy = fitTop + targetNY[idx] * fitH
                    val baseColor = colors[idx]
                    val r = (AndroidColor.red(baseColor) + 55).coerceAtMost(255)
                    val g = (AndroidColor.green(baseColor) + 55).coerceAtMost(255)
                    val b = (AndroidColor.blue(baseColor) + 55).coerceAtMost(255)

                    // Soft tinted halo glow
                    val haloAlpha = (sparkle * 56f).toInt().coerceIn(0, 255)
                    heartPaint.color = (haloAlpha shl 24) or (r shl 16) or (g shl 8) or b
                    nativeCanvas.drawCircle(cx, cy, haloSize * 0.5f, heartPaint)

                    // Crisp glowing heart glint
                    val glintAlpha = (sparkle * 210f).toInt().coerceIn(0, 255)
                    HeartRenderer.drawHeart(
                        canvas = nativeCanvas,
                        path = heartPath,
                        paint = heartPaint,
                        colorArgb = (glintAlpha shl 24) or (r shl 16) or (g shl 8) or b,
                        left = cx - pulseHeartSize * 0.5f,
                        top = cy - pulseHeartSize * 0.5f,
                        cellSize = pulseHeartSize
                    )
                }
            }
        }
    }
}

private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
