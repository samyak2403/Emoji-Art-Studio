package com.samyak.emojiartstudio.ui.screen

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.core.view.WindowInsetsControllerCompat
import com.samyak.emojiartstudio.R
import com.samyak.emojiartstudio.ui.components.AppIcons
import com.samyak.emojiartstudio.ui.theme.CropBottomSlate
import com.samyak.emojiartstudio.ui.theme.CropHeaderInk
import com.samyak.emojiartstudio.ui.theme.CropHeaderWhite
import com.samyak.emojiartstudio.ui.theme.CropRotateIcon
import com.samyak.emojiartstudio.ui.theme.CropScaleOrange
import com.samyak.emojiartstudio.ui.theme.CropScrim
import com.samyak.emojiartstudio.ui.theme.CropTickDark
import com.samyak.emojiartstudio.ui.theme.Obsidian
import com.samyak.emojiartstudio.util.HapticUtil
import com.samyak.emojiartstudio.util.NormalizedCropRect
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private const val MAX_CROP_ZOOM = 4.5f
private const val CROP_FRAME_ASPECT = 4f / 5f

private data class CropGeometry(
    val cropW: Float,
    val cropH: Float,
    val cropLeft: Float,
    val cropTop: Float,
    val baseScale: Float
)

/**
 * Exact 1:1 reference Crop Screen UI/UX:
 *  - Solid white top bar with black close button, instruction text, and black confirm check
 *  - Pure black crop stage with dimmed outer bleed and clean white 3×3 rule-of-thirds grid
 *  - Rounded-top white scale ruler sheet with centered orange % readout and orange needle
 *  - Dark slate 2-button bottom bar: Rotate icon (left) and orange Scale tab (right)
 * On-device android.media.FaceDetector runs silently on open and after rotation to frame hair, face, and neck.
 */
@Composable
fun AutoFaceCropScreen(
    sourceBitmap: Bitmap,
    detectedFaceRect: NormalizedCropRect?,
    @Suppress("UNUSED_PARAMETER") isDetectingFace: Boolean,
    @Suppress("UNUSED_PARAMETER") faceNotFound: Boolean,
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

    // Match system status-bar icons (dark over white header) and nav-bar icons (light over dark slate bar).
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowInsetsControllerCompat(it, view) }
        val prevLightStatus = controller?.isAppearanceLightStatusBars
        val prevLightNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = true
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            if (prevLightStatus != null) controller.isAppearanceLightStatusBars = prevLightStatus
            if (prevLightNav != null) controller.isAppearanceLightNavigationBars = prevLightNav
        }
    }

    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember(sourceBitmap) { mutableFloatStateOf(1f) }
    var panX by remember(sourceBitmap) { mutableFloatStateOf(0f) }
    var panY by remember(sourceBitmap) { mutableFloatStateOf(0f) }
    var autoFramedOnce by remember(sourceBitmap) { mutableStateOf(false) }
    var showScaleRuler by remember { mutableStateOf(true) }
    var activeAnimJob by remember { mutableStateOf<Job?>(null) }

    val animZoom = remember { Animatable(1f) }
    val animPanX = remember { Animatable(0f) }
    val animPanY = remember { Animatable(0f) }

    val imgW = sourceBitmap.width.toFloat().coerceAtLeast(1f)
    val imgH = sourceBitmap.height.toFloat().coerceAtLeast(1f)
    val horizontalPadPx = with(density) { 14.dp.toPx() }
    val verticalPadPx = with(density) { 18.dp.toPx() }

    val hasViewport = viewportSize.width > 0 && viewportSize.height > 0
    val geometry = remember(viewportSize, imgW, imgH, horizontalPadPx, verticalPadPx) {
        if (!hasViewport) {
            CropGeometry(0f, 0f, 0f, 0f, 1f)
        } else {
            val viewW = viewportSize.width.toFloat()
            val viewH = viewportSize.height.toFloat()
            val availW = (viewW - horizontalPadPx * 2f).coerceAtLeast(1f)
            val availH = (viewH - verticalPadPx * 2f).coerceAtLeast(1f)
            val cropW: Float
            val cropH: Float
            if (availW / availH > CROP_FRAME_ASPECT) {
                cropH = availH
                cropW = cropH * CROP_FRAME_ASPECT
            } else {
                cropW = availW
                cropH = cropW / CROP_FRAME_ASPECT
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
                animPanX.animateTo(tx, spec) { panX = value }
            }
            launch {
                animPanY.snapTo(startY)
                animPanY.animateTo(ty, spec) { panY = value }
            }
        }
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

    // Silently spring onto the detected hair, face, and neck box once viewport is laid out.
    LaunchedEffect(sourceBitmap, detectedFaceRect, hasViewport) {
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
    val zoomPercent = (((zoom - 1f) / (MAX_CROP_ZOOM - 1f)) * 100f).roundToInt().coerceIn(0, 100)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Obsidian)
    ) {
        // 1. Solid white top header bar matching the reference screenshot
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CropHeaderWhite)
                .statusBarsPadding()
                .padding(horizontal = 4.dp, vertical = 6.dp),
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
                    tint = CropHeaderInk,
                    modifier = Modifier.size(22.dp)
                )
            }

            Text(
                text = stringResource(R.string.crop_title),
                color = CropHeaderInk,
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp)
            )

            IconButton(
                onClick = {
                    activeAnimJob?.cancel()
                    HapticUtil.confirm(view)
                    onConfirm(performCrop())
                },
                modifier = Modifier.testTag("crop_confirm_button")
            ) {
                Icon(
                    imageVector = AppIcons.Check,
                    contentDescription = stringResource(R.string.crop_confirm),
                    tint = CropHeaderInk,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // 2. Pure black interactive crop stage with thin white 3×3 grid (no brackets, no pills)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Obsidian)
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
                    contentDescription = stringResource(R.string.crop_instruction_full),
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

                CropGridOverlay(
                    cropRect = Rect(
                        offset = Offset(geometry.cropLeft, geometry.cropTop),
                        size = Size(geometry.cropW, geometry.cropH)
                    )
                )
            }
        }

        // 3. White rounded-top Scale ruler sheet sitting directly over the black viewport bottom edge
        AnimatedVisibility(
            visible = showScaleRuler,
            enter = expandVertically(expandFrom = Alignment.Bottom) + fadeIn(),
            exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut()
        ) {
            ScaleRulerSheet(
                percent = zoomPercent,
                onPercentChange = { pct ->
                    activeAnimJob?.cancel()
                    val nextZoom = 1f + (pct / 100f) * (MAX_CROP_ZOOM - 1f)
                    val (cx, cy) = clampPan(panX, panY, nextZoom)
                    zoom = nextZoom
                    panX = cx
                    panY = cy
                }
            )
        }

        // 4. Dark slate 2-button bottom bar: Rotate (left) and Scale (right)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CropBottomSlate)
                .navigationBarsPadding(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: Rotate icon only (no label)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 66.dp)
                    .clickable {
                        activeAnimJob?.cancel()
                        HapticUtil.tick(view)
                        onRotate()
                    }
                    .testTag("crop_rotate_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AppIcons.RotateRight,
                    contentDescription = stringResource(R.string.crop_rotate),
                    tint = CropRotateIcon,
                    modifier = Modifier.size(26.dp)
                )
            }

            // Right: Orange scale frame icon + white "Scale" label
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 66.dp)
                    .clickable {
                        HapticUtil.tick(view)
                        showScaleRuler = !showScaleRuler
                    }
                    .testTag("crop_scale_tab_button")
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = AppIcons.ScaleFrame,
                    contentDescription = stringResource(R.string.crop_scale),
                    tint = if (showScaleRuler) CropScaleOrange else CropRotateIcon,
                    modifier = Modifier.size(23.dp)
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.crop_scale),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (showScaleRuler) Color.White else CropRotateIcon
                )
            }
        }
    }
}

@Composable
private fun ScaleRulerSheet(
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
            .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .background(CropHeaderWhite)
            .padding(top = 12.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "$percent%",
            color = CropScaleOrange,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            style = androidx.compose.material3.LocalTextStyle.current.copy(
                fontFeatureSettings = "tnum"
            )
        )

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 12.dp)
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
            val spacing = size.width / 26f
            val shiftPx = ((percent - 50f) / 100f) * size.width * 0.4f
            val tickHalfH = 6.5.dp.toPx()
            val tickStroke = 2.dp.toPx()

            for (i in -tickCount..tickCount) {
                val x = centerX + i * spacing - shiftPx
                if (x < 0f || x > size.width) continue
                val distFromCenter = abs(x - centerX) / (size.width * 0.5f)
                val alpha = (1f - distFromCenter * 0.88f).coerceIn(0.14f, 0.95f)
                drawLine(
                    color = CropTickDark.copy(alpha = alpha),
                    start = Offset(x, midY - tickHalfH),
                    end = Offset(x, midY + tickHalfH),
                    strokeWidth = tickStroke,
                    cap = StrokeCap.Butt
                )
            }

            // Tall thick orange vertical center needle matching the reference screenshot
            val needleHalfH = 13.dp.toPx()
            drawLine(
                color = CropScaleOrange,
                start = Offset(centerX, midY - needleHalfH),
                end = Offset(centerX, midY + needleHalfH),
                strokeWidth = 3.5.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun CropGridOverlay(cropRect: Rect) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        // Translucent dark scrim outside the crop box using an even-odd hole path.
        val scrimPath = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(Offset.Zero, size))
            addRect(cropRect)
        }
        drawPath(scrimPath, color = CropScrim)

        // Thin crisp white outer rectangle border
        drawRect(
            color = Color.White.copy(alpha = 0.92f),
            topLeft = cropRect.topLeft,
            size = cropRect.size,
            style = Stroke(width = 1.dp.toPx())
        )

        // Clean 3×3 white rule-of-thirds grid lines (no corner brackets)
        val thirdW = cropRect.width / 3f
        val thirdH = cropRect.height / 3f
        val gridColor = Color.White.copy(alpha = 0.82f)
        val gridStroke = 0.9.dp.toPx()
        for (i in 1..2) {
            val gx = cropRect.left + thirdW * i
            drawLine(gridColor, Offset(gx, cropRect.top), Offset(gx, cropRect.bottom), gridStroke)
            val gy = cropRect.top + thirdH * i
            drawLine(gridColor, Offset(cropRect.left, gy), Offset(cropRect.right, gy), gridStroke)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
