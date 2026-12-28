package com.samyak.photofromemoji.ui.screen

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.samyak.photofromemoji.R
import com.samyak.photofromemoji.ui.components.AppIcons
import com.samyak.photofromemoji.ui.theme.AccentGold
import com.samyak.photofromemoji.ui.theme.CharcoalSurface
import com.samyak.photofromemoji.ui.theme.GlassBorder
import com.samyak.photofromemoji.ui.theme.GlassChrome
import com.samyak.photofromemoji.ui.theme.Obsidian
import com.samyak.photofromemoji.ui.theme.TextSecondary
import com.samyak.photofromemoji.util.HapticUtil
import com.samyak.photofromemoji.util.NormalizedCropRect
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private const val MAX_CROP_ZOOM = 4.5f

enum class CropAspectPreset(val label: String, val ratio: Float?) {
    ORIGINAL("Original", null),
    SQUARE("1:1", 1f),
    FOUR_FIVE("4:5", 4f / 5f),
    THREE_FOUR("3:4", 3f / 4f),
    NINE_SIXTEEN("9:16", 9f / 16f)
}

private data class CropGeometry(
    val cropW: Float,
    val cropH: Float,
    val cropLeft: Float,
    val cropTop: Float,
    val baseScale: Float
)

/**
 * Dark obsidian & gold in-app Auto-Face Crop Screen:
 *  - Top instruction bar matching the reference guidance ("Image should contain only hair, face and neck.")
 *  - Interactive pinch/drag viewport with rule-of-thirds overlay and crisp corner brackets
 *  - Live ticking Scale ruler slider (0%–100%), Aspect Ratio presets, Rotate 90°, and Auto-Frame button
 */
@Composable
fun AutoFaceCropScreen(
    sourceBitmap: Bitmap,
    detectedFaceRect: NormalizedCropRect?,
    isDetectingFace: Boolean,
    faceNotFound: Boolean,
    onRotate: () -> Unit,
    onCancel: () -> Unit,
    onConfirm: (Bitmap) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onCancel)

    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val imageBitmap = remember(sourceBitmap) { sourceBitmap.asImageBitmap() }

    var selectedPreset by remember { mutableStateOf(CropAspectPreset.ORIGINAL) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember(sourceBitmap) { mutableFloatStateOf(1f) }
    var panX by remember(sourceBitmap) { mutableFloatStateOf(0f) }
    var panY by remember(sourceBitmap) { mutableFloatStateOf(0f) }
    var autoFramedOnce by remember(sourceBitmap) { mutableStateOf(false) }
    var activeAnimJob by remember { mutableStateOf<Job?>(null) }

    val animZoom = remember { Animatable(1f) }
    val animPanX = remember { Animatable(0f) }
    val animPanY = remember { Animatable(0f) }

    val imgW = sourceBitmap.width.toFloat().coerceAtLeast(1f)
    val imgH = sourceBitmap.height.toFloat().coerceAtLeast(1f)
    val cropPadPx = with(density) { 18.dp.toPx() }

    val hasViewport = viewportSize.width > 0 && viewportSize.height > 0
    val geometry = remember(viewportSize, imgW, imgH, selectedPreset, cropPadPx) {
        if (!hasViewport) {
            CropGeometry(0f, 0f, 0f, 0f, 1f)
        } else {
            val viewW = viewportSize.width.toFloat()
            val viewH = viewportSize.height.toFloat()
            val availW = (viewW - cropPadPx * 2f).coerceAtLeast(1f)
            val availH = (viewH - cropPadPx * 2f).coerceAtLeast(1f)
            val cropAspect = (selectedPreset.ratio ?: (imgW / imgH)).coerceIn(0.3f, 3.0f)
            val cropW: Float
            val cropH: Float
            if (availW / availH > cropAspect) {
                cropH = availH
                cropW = cropH * cropAspect
            } else {
                cropW = availW
                cropH = cropW / cropAspect
            }
            CropGeometry(
                cropW = cropW,
                cropH = cropH,
                cropLeft = (viewW - cropW) * 0.5f,
                cropTop = (viewH - cropH) * 0.5f,
                baseScale = max(cropW / imgW, cropH / imgH)
            )
        }
    }

    fun clampPan(rawPanX: Float, rawPanY: Float, z: Float): Pair<Float, Float> {
        if (!hasViewport) return 0f to 0f
        val maxPX = ((imgW * geometry.baseScale * z - geometry.cropW) * 0.5f).coerceAtLeast(0f)
        val maxPY = ((imgH * geometry.baseScale * z - geometry.cropH) * 0.5f).coerceAtLeast(0f)
        return rawPanX.coerceIn(-maxPX, maxPX) to rawPanY.coerceIn(-maxPY, maxPY)
    }

    fun animateTransformTo(targetZ: Float, targetX: Float, targetY: Float) {
        activeAnimJob?.cancel()
        val spec = spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        )
        val startZ = zoom
        val startX = panX
        val startY = panY
        activeAnimJob = scope.launch {
            launch {
                animZoom.snapTo(startZ)
                animZoom.animateTo(targetZ, spec) { zoom = value }
            }
            launch {
                animPanX.snapTo(startX)
                animPanX.animateTo(targetX, spec) { panX = value }
            }
            launch {
                animPanY.snapTo(startY)
                animPanY.animateTo(targetY, spec) { panY = value }
            }
        }
    }

    fun animateToFace(faceRect: NormalizedCropRect) {
        if (!hasViewport) return
        val fw = faceRect.width * imgW
        val fh = faceRect.height * imgH
        val targetZ = minOf(
            geometry.cropW / (fw * geometry.baseScale).coerceAtLeast(1f),
            geometry.cropH / (fh * geometry.baseScale).coerceAtLeast(1f)
        ).coerceIn(1f, MAX_CROP_ZOOM)
        val dx = (faceRect.centerX - 0.5f) * imgW
        val dy = (faceRect.centerY - 0.5f) * imgH
        val (tx, ty) = clampPan(
            rawPanX = -dx * geometry.baseScale * targetZ,
            rawPanY = -dy * geometry.baseScale * targetZ,
            z = targetZ
        )
        animateTransformTo(targetZ, tx, ty)
    }

    fun performCrop(): Bitmap {
        if (!hasViewport || geometry.cropW <= 0f || geometry.cropH <= 0f) {
            return sourceBitmap
        }
        val totalScale = (geometry.baseScale * zoom).coerceAtLeast(0.001f)
        val srcWf = geometry.cropW / totalScale
        val srcHf = geometry.cropH / totalScale
        val srcLeftF = imgW * 0.5f - (geometry.cropW * 0.5f + panX) / totalScale
        val srcTopF = imgH * 0.5f - (geometry.cropH * 0.5f + panY) / totalScale

        val x = srcLeftF.roundToInt().coerceIn(0, (sourceBitmap.width - 1).coerceAtLeast(0))
        val y = srcTopF.roundToInt().coerceIn(0, (sourceBitmap.height - 1).coerceAtLeast(0))
        val w = srcWf.roundToInt().coerceIn(1, sourceBitmap.width - x)
        val h = srcHf.roundToInt().coerceIn(1, sourceBitmap.height - y)
        return Bitmap.createBitmap(sourceBitmap, x, y, w, h)
    }

    // Automatically spring onto the detected hair/face/neck box once viewport dimensions are known.
    LaunchedEffect(sourceBitmap, detectedFaceRect, selectedPreset, hasViewport) {
        if (!hasViewport) return@LaunchedEffect
        if (detectedFaceRect != null && !autoFramedOnce) {
            autoFramedOnce = true
            animateToFace(detectedFaceRect)
        } else {
            val (cx, cy) = clampPan(panX, panY, zoom)
            panX = cx
            panY = cy
        }
    }

    val latestClampPan by rememberUpdatedState(::clampPan)

    val triggerConfirm = {
        activeAnimJob?.cancel()
        HapticUtil.confirm(view)
        onConfirm(performCrop())
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Obsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top header bar: Cancel | Crop Instruction | Confirm
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    activeAnimJob?.cancel()
                    HapticUtil.tick(view)
                    onCancel()
                },
                modifier = Modifier.testTag("crop_cancel_button")
            ) {
                Icon(
                    imageVector = AppIcons.Close,
                    contentDescription = stringResource(R.string.crop_cancel),
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp)
            ) {
                Text(
                    text = stringResource(R.string.crop_instruction_label),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    ),
                    color = AccentGold,
                    maxLines = 1
                )
                Text(
                    text = stringResource(R.string.crop_instruction_text),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = FontWeight.Medium,
                        lineHeight = 16.sp
                    ),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = triggerConfirm,
                modifier = Modifier.testTag("crop_confirm_button")
            ) {
                Icon(
                    imageVector = AppIcons.Check,
                    contentDescription = stringResource(R.string.crop_confirm),
                    tint = AccentGold,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // Unobstructed interactive crop viewport above the bottom control dock
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .onSizeChanged { viewportSize = it }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        activeAnimJob?.cancel()
                        val nextZoom = (zoom * gestureZoom).coerceIn(1f, MAX_CROP_ZOOM)
                        val (cx, cy) = latestClampPan(panX + pan.x, panY + pan.y, nextZoom)
                        zoom = nextZoom
                        panX = cx
                        panY = cy
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (hasViewport) {
                val drawW = with(density) { (imgW * geometry.baseScale).toDp() }
                val drawH = with(density) { (imgH * geometry.baseScale).toDp() }

                Image(
                    bitmap = imageBitmap,
                    contentDescription = stringResource(R.string.crop_instruction_text),
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .size(drawW, drawH)
                        .graphicsLayer {
                            scaleX = zoom
                            scaleY = zoom
                            translationX = panX
                            translationY = panY
                        }
                )

                // Translucent outer scrim + crisp rule-of-thirds grid + white corner brackets
                CropOverlayFrame(
                    cropRect = Rect(
                        offset = Offset(geometry.cropLeft, geometry.cropTop),
                        size = Size(geometry.cropW, geometry.cropH)
                    )
                )
            }

            // Subtle status pill (detecting / auto-framed / no face)
            val statusText = when {
                isDetectingFace -> stringResource(R.string.crop_detecting_face)
                detectedFaceRect != null -> stringResource(R.string.crop_face_detected)
                faceNotFound -> stringResource(R.string.crop_no_face_found)
                else -> null
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = statusText != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(GlassChrome)
                        .border(1.dp, GlassBorder, RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isDetectingFace) {
                        CircularProgressIndicator(
                            color = AccentGold,
                            strokeWidth = 1.8.dp,
                            modifier = Modifier.size(12.dp)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (detectedFaceRect != null) AccentGold else TextSecondary)
                        )
                    }
                    Text(
                        text = statusText.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
            }
        }

        // Bottom control dock sits cleanly below the viewport with zero overlap
        CropBottomDock(
            zoomPercent = (((zoom - 1f) / (MAX_CROP_ZOOM - 1f)) * 100f).roundToInt().coerceIn(0, 100),
            selectedPreset = selectedPreset,
            hasDetectedFace = detectedFaceRect != null,
            onZoomPercentChange = { pct ->
                activeAnimJob?.cancel()
                val nextZoom = 1f + (pct / 100f) * (MAX_CROP_ZOOM - 1f)
                val (cx, cy) = clampPan(panX, panY, nextZoom)
                zoom = nextZoom
                panX = cx
                panY = cy
            },
            onSelectPreset = { preset ->
                activeAnimJob?.cancel()
                HapticUtil.tick(view)
                selectedPreset = preset
                if (detectedFaceRect != null) {
                    autoFramedOnce = false
                }
            },
            onRotate = {
                activeAnimJob?.cancel()
                HapticUtil.tick(view)
                onRotate()
            },
            onAutoFrame = {
                HapticUtil.tick(view)
                if (detectedFaceRect != null) {
                    animateToFace(detectedFaceRect)
                } else {
                    animateTransformTo(1f, 0f, 0f)
                }
            },
            onConfirmCrop = triggerConfirm
        )
    }
}

@Composable
private fun CropBottomDock(
    zoomPercent: Int,
    selectedPreset: CropAspectPreset,
    hasDetectedFace: Boolean,
    onZoomPercentChange: (Float) -> Unit,
    onSelectPreset: (CropAspectPreset) -> Unit,
    onRotate: () -> Unit,
    onAutoFrame: () -> Unit,
    onConfirmCrop: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(CharcoalSurface),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = GlassBorder)
        Spacer(modifier = Modifier.height(8.dp))

        // Tactile ticking Scale ruler slider styled after the reference screenshot
        ScaleRulerBar(
            percent = zoomPercent,
            onPercentChange = onZoomPercentChange
        )

        // Aspect ratio preset selector strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CropAspectPreset.entries.forEach { preset ->
                val active = preset == selectedPreset
                Column(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelectPreset(preset) }
                        .testTag("crop_ratio_${preset.name.lowercase()}")
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = preset.label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (active) AccentGold else TextSecondary
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(if (active) AccentGold else Color.Transparent)
                    )
                }
            }
        }

        // Bottom quick tools: Rotate | Auto-Frame | Confirm CTA
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CropToolButton(
                icon = AppIcons.RotateRight,
                label = stringResource(R.string.crop_rotate),
                tint = Color.White,
                onClick = onRotate,
                modifier = Modifier
                    .weight(1f)
                    .testTag("crop_rotate_button")
            )
            CropToolButton(
                icon = AppIcons.AutoFrame,
                label = stringResource(R.string.crop_auto_frame),
                tint = if (hasDetectedFace) AccentGold else Color.White,
                onClick = onAutoFrame,
                modifier = Modifier
                    .weight(1f)
                    .testTag("crop_auto_frame_button")
            )
            CropToolButton(
                icon = AppIcons.Check,
                label = stringResource(R.string.crop_confirm),
                tint = AccentGold,
                onClick = onConfirmCrop,
                modifier = Modifier
                    .weight(1f)
                    .testTag("crop_dock_confirm_button")
            )
        }
    }
}

@Composable
private fun CropToolButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(21.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint
        )
    }
}

@Composable
private fun ScaleRulerBar(
    percent: Int,
    onPercentChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val latestPercent by rememberUpdatedState(percent)
    val latestOnPercentChange by rememberUpdatedState(onPercentChange)
    var lastHapticBucket by remember { mutableIntStateOf(percent / 5) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.crop_scale),
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Text(
                text = "$percent%",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum"
                ),
                color = AccentGold
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("crop_scale_ruler")
                .pointerInput(Unit) {
                    var dragPercent = latestPercent.toFloat()
                    detectHorizontalDragGestures(
                        onDragStart = {
                            dragPercent = latestPercent.toFloat()
                        }
                    ) { change, dragAmount ->
                        change.consume()
                        val deltaPct = (dragAmount / size.width.coerceAtLeast(1)) * 100f
                        dragPercent = (dragPercent + deltaPct).coerceIn(0f, 100f)
                        val bucket = (dragPercent / 5f).roundToInt()
                        if (bucket != lastHapticBucket) {
                            lastHapticBucket = bucket
                            HapticUtil.tick(view)
                        }
                        latestOnPercentChange(dragPercent)
                    }
                }
        ) {
            val tickCount = 30
            val centerX = size.width * 0.5f
            val midY = size.height * 0.5f
            val shiftPx = ((percent - 50f) / 100f) * size.width * 0.4f

            for (i in -tickCount..tickCount) {
                val x = centerX + i * (size.width / 26f) - shiftPx
                if (x < 0f || x > size.width) continue
                val distFromCenter = abs(x - centerX) / (size.width * 0.5f)
                val alpha = (1f - distFromCenter * 0.85f).coerceIn(0.15f, 0.9f)
                val isMajor = i % 5 == 0
                val halfH = if (isMajor) 9.dp.toPx() else 5.5.dp.toPx()
                drawLine(
                    color = Color.White.copy(alpha = alpha * if (isMajor) 0.9f else 0.55f),
                    start = Offset(x, midY - halfH),
                    end = Offset(x, midY + halfH),
                    strokeWidth = if (isMajor) 1.8.dp.toPx() else 1.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Fixed gold center needle
            drawLine(
                color = AccentGold,
                start = Offset(centerX, midY - 13.dp.toPx()),
                end = Offset(centerX, midY + 13.dp.toPx()),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun CropOverlayFrame(cropRect: Rect) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        // Dim everything outside the crop rectangle using an even-odd hole path.
        val scrimPath = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(Offset.Zero, size))
            addRect(cropRect)
        }
        drawPath(scrimPath, color = Color(0xB8000000))

        // Crisp 1px outer crop border
        drawRect(
            color = Color.White.copy(alpha = 0.72f),
            topLeft = cropRect.topLeft,
            size = cropRect.size,
            style = Stroke(width = 1.dp.toPx())
        )

        // Rule-of-thirds internal guide lines
        val thirdW = cropRect.width / 3f
        val thirdH = cropRect.height / 3f
        val gridColor = Color.White.copy(alpha = 0.34f)
        val gridStroke = 0.8.dp.toPx()
        for (i in 1..2) {
            val gx = cropRect.left + thirdW * i
            drawLine(gridColor, Offset(gx, cropRect.top), Offset(gx, cropRect.bottom), gridStroke)
            val gy = cropRect.top + thirdH * i
            drawLine(gridColor, Offset(cropRect.left, gy), Offset(cropRect.right, gy), gridStroke)
        }

        // Bold white L-shaped corner brackets matching the reference screenshot
        val cornerLen = 22.dp.toPx()
        val cornerStroke = 3.5.dp.toPx()
        val cColor = Color.White
        val l = cropRect.left
        val t = cropRect.top
        val r = cropRect.right
        val b = cropRect.bottom

        // Top-left
        drawLine(cColor, Offset(l, t), Offset(l + cornerLen, t), cornerStroke, StrokeCap.Square)
        drawLine(cColor, Offset(l, t), Offset(l, t + cornerLen), cornerStroke, StrokeCap.Square)
        // Top-right
        drawLine(cColor, Offset(r, t), Offset(r - cornerLen, t), cornerStroke, StrokeCap.Square)
        drawLine(cColor, Offset(r, t), Offset(r, t + cornerLen), cornerStroke, StrokeCap.Square)
        // Bottom-left
        drawLine(cColor, Offset(l, b), Offset(l + cornerLen, b), cornerStroke, StrokeCap.Square)
        drawLine(cColor, Offset(l, b), Offset(l, b - cornerLen), cornerStroke, StrokeCap.Square)
        // Bottom-right
        drawLine(cColor, Offset(r, b), Offset(r - cornerLen, b), cornerStroke, StrokeCap.Square)
        drawLine(cColor, Offset(r, b), Offset(r, b - cornerLen), cornerStroke, StrokeCap.Square)
    }
}
