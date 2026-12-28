package com.samyak.photofromemoji.ui.screen

import android.app.Activity
import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.samyak.photofromemoji.R
import com.samyak.photofromemoji.model.MosaicMode
import com.samyak.photofromemoji.model.MosaicUiState
import com.samyak.photofromemoji.model.ProcessingParticles
import com.samyak.photofromemoji.ui.components.AppIcons
import com.samyak.photofromemoji.ui.components.MosaicCanvasViewer
import com.samyak.photofromemoji.ui.components.ProcessingAssemblyOverlay
import com.samyak.photofromemoji.ui.components.ProcessingLockInParticlesOverlay
import com.samyak.photofromemoji.ui.state.MosaicEvent
import com.samyak.photofromemoji.ui.state.MosaicViewModel
import com.samyak.photofromemoji.ui.theme.AccentGold
import com.samyak.photofromemoji.ui.theme.CharcoalSurface
import com.samyak.photofromemoji.ui.theme.ErrorCoral
import com.samyak.photofromemoji.ui.theme.GlassBorder
import com.samyak.photofromemoji.ui.theme.GlassChrome
import com.samyak.photofromemoji.ui.theme.Obsidian
import com.samyak.photofromemoji.ui.theme.SuccessMint
import com.samyak.photofromemoji.ui.theme.TextSecondary
import com.samyak.photofromemoji.util.HapticUtil
import com.samyak.photofromemoji.util.UCropHelper
import com.yalantis.ucrop.UCrop
import kotlinx.coroutines.delay

@Composable
fun MosaicScreen(viewModel: MosaicViewModel) {
    val uiState by viewModel.uiState.collectAsState()
    val homeBannerAsset by viewModel.homeBannerAsset.collectAsState()
    val context = LocalContext.current
    val view = LocalView.current

    var showCompareOriginal by remember { mutableStateOf(false) }
    var toastState by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var lastParticles by remember { mutableStateOf<ProcessingParticles?>(null) }
    val lockInReveal = remember { Animatable(1f) }

    LaunchedEffect(uiState) {
        when (val state = uiState) {
            is MosaicUiState.Generating -> {
                if (state.previewParticles != null) {
                    lastParticles = state.previewParticles
                }
                if (lockInReveal.value != 0f) {
                    lockInReveal.snapTo(0f)
                }
            }
            is MosaicUiState.Ready -> {
                if (lastParticles != null && lockInReveal.value < 1f) {
                    lockInReveal.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing)
                    )
                    lastParticles = null
                } else if (lockInReveal.value < 1f) {
                    lockInReveal.snapTo(1f)
                }
            }
            MosaicUiState.Empty -> {
                lastParticles = null
                lockInReveal.snapTo(1f)
            }
            is MosaicUiState.Error -> {
                lastParticles = null
                lockInReveal.snapTo(1f)
            }
        }
    }

    val shareTitle = stringResource(R.string.share_title)
    val cropTitle = stringResource(R.string.crop_title)

    val uCropLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        when {
            result.resultCode == Activity.RESULT_OK && data != null -> {
                val croppedUri = UCrop.getOutput(data)
                if (croppedUri != null) {
                    HapticUtil.tick(view)
                    viewModel.onCroppedPhotoReady(croppedUri)
                } else {
                    viewModel.onCropError("Could not read cropped image")
                }
            }
            result.resultCode == UCrop.RESULT_ERROR && data != null -> {
                val err = UCrop.getError(data)
                viewModel.onCropError(err?.localizedMessage ?: "Crop failed")
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            HapticUtil.tick(view)
            val cropIntent = UCropHelper.buildCropIntent(
                context = context,
                sourceUri = uri,
                toolbarTitle = cropTitle
            )
            uCropLauncher.launch(cropIntent)
        }
    }

    val launchPicker = {
        photoPicker.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    BackHandler(enabled = uiState is MosaicUiState.Ready || uiState is MosaicUiState.Error) {
        HapticUtil.tick(view)
        viewModel.returnToHome()
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is MosaicEvent.ShowMessage -> {
                    if (!event.isError) HapticUtil.confirm(view)
                    toastState = event.text to event.isError
                }
                is MosaicEvent.ShareReady -> {
                    try {
                        context.startActivity(event.intent)
                    } catch (_: ActivityNotFoundException) {
                        toastState = "No share app available" to true
                    }
                }
                MosaicEvent.GenerationCompleted -> {
                    HapticUtil.confirm(view)
                }
            }
        }
    }

    LaunchedEffect(toastState) {
        if (toastState != null) {
            delay(2400)
            toastState = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian)
    ) {
        val stateKey = when (uiState) {
            MosaicUiState.Empty -> "empty"
            is MosaicUiState.Generating -> "generating"
            is MosaicUiState.Ready -> "canvas"
            is MosaicUiState.Error -> "error"
        }

        Crossfade(
            targetState = stateKey,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "screenState"
        ) { key ->
            when (key) {
                "empty" -> {
                    HomeScreen(
                        bannerAsset = homeBannerAsset,
                        onChoosePhoto = launchPicker
                    )
                }

                "generating" -> {
                    val gen = uiState as? MosaicUiState.Generating
                    ProcessingAssemblyOverlay(
                        progress = gen?.progress ?: 0.05f,
                        statusLabel = gen?.statusLabel ?: stringResource(R.string.status_preparing),
                        particles = gen?.previewParticles ?: lastParticles
                    )
                }

                "canvas" -> {
                    val ready = uiState as? MosaicUiState.Ready
                    if (ready != null) {
                        val reveal = lockInReveal.value
                        val chromeAlpha = ((reveal - 0.30f) / 0.70f).coerceIn(0f, 1f)
                        val revealScale = 0.965f + 0.035f * reveal
                        // Full-bleed Google Photos style viewer with seamless lock-in reveal:
                        //  - Edge-to-edge mosaic pops gently in beneath locking particles
                        //  - Translucent gradient Top Toolbar (Back + Style switch + New photo)
                        //  - Flat full-width 4-column Bottom Action Bar (Share · Loupe · Compare · Save)
                        Box(modifier = Modifier.fillMaxSize()) {
                            MosaicCanvasViewer(
                                result = ready.result,
                                sourceBitmap = ready.sourceBitmap,
                                atlasProvider = viewModel.atlasProvider,
                                isLoupeEnabled = ready.isLoupeEnabled,
                                showOriginalCompare = showCompareOriginal,
                                modifier = Modifier.graphicsLayer {
                                    scaleX = revealScale
                                    scaleY = revealScale
                                    alpha = reveal.coerceIn(0f, 1f)
                                }
                            )

                            val lockParticles = lastParticles
                            if (lockParticles != null && reveal < 0.99f) {
                                ProcessingLockInParticlesOverlay(
                                    particles = lockParticles,
                                    revealProgress = reveal
                                )
                            }

                            MosaicTopOverlayBar(
                                activeMode = ready.result.mode,
                                onBack = {
                                    HapticUtil.tick(view)
                                    viewModel.returnToHome()
                                },
                                onSelectMode = { nextMode ->
                                    HapticUtil.tick(view)
                                    viewModel.selectMode(nextMode)
                                },
                                onNewPhoto = {
                                    HapticUtil.tick(view)
                                    launchPicker()
                                },
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .graphicsLayer { alpha = chromeAlpha }
                            )

                            MosaicBottomActionBar(
                                isLoupeEnabled = ready.isLoupeEnabled,
                                isCompareHeld = showCompareOriginal,
                                isExporting = ready.isExporting,
                                onShare = {
                                    HapticUtil.tick(view)
                                    viewModel.shareHd(shareTitle)
                                },
                                onToggleLoupe = {
                                    HapticUtil.tick(view)
                                    viewModel.toggleLoupe()
                                },
                                onComparePressChange = { pressed ->
                                    if (pressed) HapticUtil.tick(view)
                                    showCompareOriginal = pressed
                                },
                                onSave = {
                                    HapticUtil.tick(view)
                                    viewModel.saveHdToGallery()
                                },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .graphicsLayer { alpha = chromeAlpha }
                            )
                        }
                    }
                }

                "error" -> {
                    val err = uiState as? MosaicUiState.Error
                    ErrorView(
                        message = err?.message ?: "Something went wrong.",
                        onRetry = launchPicker,
                        onBack = { viewModel.dismissError() }
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = toastState != null,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 64.dp)
        ) {
            val (msg, isError) = toastState ?: ("" to false)
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(CharcoalSurface)
                    .border(
                        width = 1.dp,
                        color = if (isError) ErrorCoral.copy(alpha = 0.5f) else GlassBorder,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (isError) ErrorCoral else SuccessMint)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White
                )
            }
        }
    }
}

/**
 * Google Photos-style top gradient toolbar: Back arrow on the left,
 * Emojis / Multicolor ♥ switcher and New Photo icon on the right.
 */
@Composable
private fun MosaicTopOverlayBar(
    activeMode: MosaicMode,
    onBack: () -> Unit,
    onSelectMode: (MosaicMode) -> Unit,
    onNewPhoto: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.Black.copy(alpha = 0.78f),
                        Color.Black.copy(alpha = 0.35f),
                        Color.Transparent
                    )
                )
            )
            .statusBarsPadding()
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = AppIcons.BackArrow,
                contentDescription = stringResource(R.string.action_back),
                tint = Color.White,
                modifier = Modifier.size(23.dp)
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ModeSwitcherPill(
                activeMode = activeMode,
                onSelectMode = onSelectMode
            )

            IconButton(onClick = onNewPhoto) {
                Icon(
                    imageVector = AppIcons.PhotoAdd,
                    contentDescription = stringResource(R.string.action_new_photo),
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun ModeSwitcherPill(
    activeMode: MosaicMode,
    onSelectMode: (MosaicMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(GlassChrome)
            .border(1.dp, GlassBorder, RoundedCornerShape(999.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MosaicMode.entries.forEach { mode ->
            val selected = activeMode == mode
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (selected) Color.White else Color.Transparent)
                    .clickable { onSelectMode(mode) }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = mode.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) Obsidian else TextSecondary
                )
            }
        }
    }
}

/**
 * Google Photos-style flat full-width bottom action bar with 4 evenly-spaced icon + label columns:
 * Share · Loupe · Compare · Save.
 */
@Composable
private fun MosaicBottomActionBar(
    isLoupeEnabled: Boolean,
    isCompareHeld: Boolean,
    isExporting: Boolean,
    onShare: () -> Unit,
    onToggleLoupe: () -> Unit,
    onComparePressChange: (Boolean) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.Transparent,
                        Color.Black.copy(alpha = 0.65f),
                        Color.Black.copy(alpha = 0.90f)
                    )
                )
            )
            .navigationBarsPadding()
            .padding(top = 14.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        BottomBarItem(
            icon = AppIcons.Share,
            label = stringResource(R.string.action_share),
            active = false,
            enabled = !isExporting,
            onClick = onShare,
            modifier = Modifier.weight(1f)
        )

        BottomBarItem(
            icon = AppIcons.Loupe,
            label = stringResource(R.string.action_loupe),
            active = isLoupeEnabled,
            enabled = true,
            onClick = onToggleLoupe,
            modifier = Modifier.weight(1f)
        )

        // Press-and-hold Compare column
        Column(
            modifier = Modifier
                .weight(1f)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        onComparePressChange(true)
                        waitForUpOrCancellation()
                        onComparePressChange(false)
                    }
                }
                .padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = AppIcons.Eye,
                contentDescription = stringResource(R.string.action_compare),
                tint = if (isCompareHeld) AccentGold else Color.White,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = stringResource(R.string.action_compare),
                style = MaterialTheme.typography.labelMedium,
                color = if (isCompareHeld) AccentGold else Color.White
            )
        }

        // Save column (shows spinner inline while exporting HD PNG)
        Column(
            modifier = Modifier
                .weight(1f)
                .clickable(enabled = !isExporting, onClick = onSave)
                .padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (isExporting) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(22.dp)
                )
            } else {
                Icon(
                    imageVector = AppIcons.Download,
                    contentDescription = stringResource(R.string.action_save),
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = stringResource(R.string.action_save),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White
            )
        }
    }
}

@Composable
private fun BottomBarItem(
    icon: ImageVector,
    label: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tint = if (active) AccentGold else Color.White
    Column(
        modifier = modifier
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = tint
        )
    }
}

@Composable
private fun ErrorView(
    message: String,
    onRetry: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(AccentGold)
                .clickable(onClick = onRetry)
                .padding(horizontal = 24.dp, vertical = 12.dp)
        ) {
            Text(
                text = stringResource(R.string.action_try_again),
                style = MaterialTheme.typography.titleMedium,
                color = Obsidian
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Dismiss",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable(onClick = onBack)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}
