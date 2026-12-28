package com.samyak.emojiartstudio.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.samyak.emojiartstudio.R
import com.samyak.emojiartstudio.engine.EmojiAtlasProvider
import com.samyak.emojiartstudio.model.MosaicResult
import com.samyak.emojiartstudio.ui.theme.GlassChrome
import com.samyak.emojiartstudio.ui.theme.Obsidian
import kotlinx.coroutines.launch

/**
 * Full-bleed dark viewport supporting:
 *  - Fluid 1:1 pinch-to-zoom (1x..6x) & pan with interruptible spring settle
 *  - Double-tap toggle between fit-to-screen and 2.6x zoom
 *  - Smooth cross-fade reveal of the aligned original photo during Compare hold
 *  - Toggleable live 4x circular [MagnifyingLoupe] with crisp native emoji rendering
 */
@Composable
fun MosaicCanvasViewer(
    result: MosaicResult,
    sourceBitmap: Bitmap?,
    atlasProvider: EmojiAtlasProvider,
    isLoupeEnabled: Boolean,
    showOriginalCompare: Boolean,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    val animScale = remember { Animatable(1f) }
    val animOffsetX = remember { Animatable(0f) }
    val animOffsetY = remember { Animatable(0f) }

    var loupeTouch by remember { mutableStateOf<Offset?>(null) }

    // Smoothly reset zoom when activating the magnifying loupe so mapping stays intuitive.
    LaunchedEffect(isLoupeEnabled) {
        if (isLoupeEnabled) {
            loupeTouch = null
            launch { animScale.snapTo(scale); animScale.animateTo(1f, spring(Spring.DampingRatioNoBouncy)) { scale = value } }
            launch { animOffsetX.snapTo(offsetX); animOffsetX.animateTo(0f, spring(Spring.DampingRatioNoBouncy)) { offsetX = value } }
            launch { animOffsetY.snapTo(offsetY); animOffsetY.animateTo(0f, spring(Spring.DampingRatioNoBouncy)) { offsetY = value } }
        }
    }

    val compareAlpha by animateFloatAsState(
        targetValue = if (showOriginalCompare) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "compareAlpha"
    )

    val mosaicImageBitmap = remember(result.previewBitmap) {
        result.previewBitmap.asImageBitmap()
    }
    val originalImageBitmap = remember(sourceBitmap) {
        sourceBitmap?.asImageBitmap()
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Obsidian),
        contentAlignment = Alignment.Center
    ) {
        val viewportW = with(density) { maxWidth.toPx() }
        val viewportH = with(density) { maxHeight.toPx() }

        // Match the exact ContentScale.Fit rect (accounting for comfortable chrome margins).
        // Full-bleed viewport matching Google Photos edge-to-edge layout
        val availW = viewportW.coerceAtLeast(1f)
        val availH = viewportH.coerceAtLeast(1f)

        val imgAspect = result.previewBitmap.width.toFloat() / result.previewBitmap.height.toFloat()
        val fitWidth: Float
        val fitHeight: Float
        if (availW / availH > imgAspect) {
            fitHeight = availH
            fitWidth = fitHeight * imgAspect
        } else {
            fitWidth = availW
            fitHeight = fitWidth / imgAspect
        }
        val fitRect = Rect(
            offset = Offset(
                x = (viewportW - fitWidth) * 0.5f,
                y = (availH - fitHeight) * 0.5f
            ),
            size = Size(fitWidth, fitHeight)
        )

        val gestureModifier = if (isLoupeEnabled) {
            Modifier.pointerInput(result) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    loupeTouch = down.position
                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull()
                        if (change != null && change.pressed) {
                            loupeTouch = change.position
                            change.consume()
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
        } else {
            Modifier
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { tapOffset ->
                            val targetScale = if (scale > 1.35f) 1f else 2.6f
                            val targetX = if (targetScale == 1f) 0f else {
                                ((viewportW * 0.5f - tapOffset.x) * (targetScale - 1f))
                                    .coerceIn(-fitWidth * (targetScale - 1f) * 0.55f, fitWidth * (targetScale - 1f) * 0.55f)
                            }
                            val targetY = if (targetScale == 1f) 0f else {
                                ((viewportH * 0.5f - tapOffset.y) * (targetScale - 1f))
                                    .coerceIn(-fitHeight * (targetScale - 1f) * 0.55f, fitHeight * (targetScale - 1f) * 0.55f)
                            }
                            val spec = spring<Float>(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                            scope.launch {
                                launch { animScale.snapTo(scale); animScale.animateTo(targetScale, spec) { scale = value } }
                                launch { animOffsetX.snapTo(offsetX); animOffsetX.animateTo(targetX, spec) { offsetX = value } }
                                launch { animOffsetY.snapTo(offsetY); animOffsetY.animateTo(targetY, spec) { offsetY = value } }
                            }
                        }
                    )
                }
                .pointerInput(fitWidth, fitHeight) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 6f)
                        scale = nextScale
                        if (nextScale <= 1.01f) {
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            val maxPanX = (fitWidth * nextScale - fitWidth * 0.4f).coerceAtLeast(0f) * 0.5f
                            val maxPanY = (fitHeight * nextScale - fitHeight * 0.4f).coerceAtLeast(0f) * 0.5f
                            offsetX = (offsetX + pan.x).coerceIn(-maxPanX, maxPanX)
                            offsetY = (offsetY + pan.y).coerceIn(-maxPanY, maxPanY)
                        }
                    }
                }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(gestureModifier)
        ) {
            // Mosaic artwork + aligned original overlay (full-bleed edge-to-edge)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offsetX
                        translationY = offsetY
                    },
                contentAlignment = Alignment.Center
            ) {
                Image(
                    bitmap = mosaicImageBitmap,
                    contentDescription = "Generated emoji portrait",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )

                if (originalImageBitmap != null && compareAlpha > 0.01f) {
                    Image(
                        bitmap = originalImageBitmap,
                        contentDescription = "Original photo",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = compareAlpha }
                    )
                }
            }

            // Live circular magnifying glass loupe (Reference Image 1)
            if (isLoupeEnabled) {
                val activeTouch = loupeTouch ?: Offset(fitRect.center.x, fitRect.center.y)
                MagnifyingLoupe(
                    result = result,
                    atlasProvider = atlasProvider,
                    imageRect = fitRect,
                    touchPosition = activeTouch
                )

                if (loupeTouch == null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 112.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(GlassChrome)
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.loupe_hint),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.9f)
                        )
                    }
                }
            }

            // Subtle "Original" badge while press-and-holding Compare
            if (compareAlpha > 0.1f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 112.dp)
                        .graphicsLayer { alpha = compareAlpha }
                        .clip(RoundedCornerShape(999.dp))
                        .background(GlassChrome)
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.compare_hint),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                }
            }
        }
    }
}
