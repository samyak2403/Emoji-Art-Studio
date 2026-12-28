package com.samyak.emojiartstudio.ui.state

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.samyak.emojiartstudio.R
import com.samyak.emojiartstudio.engine.EmojiAtlasProvider
import com.samyak.emojiartstudio.engine.EmojiMosaicEngine
import com.samyak.emojiartstudio.model.BannerAsset
import com.samyak.emojiartstudio.model.MosaicMode
import com.samyak.emojiartstudio.model.MosaicResult
import com.samyak.emojiartstudio.model.MosaicUiState
import com.samyak.emojiartstudio.util.FaceCropDetector
import com.samyak.emojiartstudio.util.ImageLoader
import com.samyak.emojiartstudio.util.MediaExportUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface MosaicEvent {
    data class ShowMessage(val text: String, val isError: Boolean = false) : MosaicEvent
    data class ShareReady(val intent: Intent) : MosaicEvent
    data object GenerationCompleted : MosaicEvent
}

class MosaicViewModel(application: Application) : AndroidViewModel(application) {

    val atlasProvider = EmojiAtlasProvider()
    private val engine = EmojiMosaicEngine(atlasProvider)

    private val _uiState = MutableStateFlow<MosaicUiState>(MosaicUiState.Empty)
    val uiState: StateFlow<MosaicUiState> = _uiState.asStateFlow()

    private val _homeBannerAsset = MutableStateFlow<BannerAsset?>(null)
    val homeBannerAsset: StateFlow<BannerAsset?> = _homeBannerAsset.asStateFlow()

    private val _events = MutableSharedFlow<MosaicEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<MosaicEvent> = _events.asSharedFlow()

    private var currentSourceBitmap: Bitmap? = null
    private var lastResult: MosaicResult? = null
    private var selectedMode: MosaicMode = MosaicMode.EMOJIS
    private var loupeEnabled: Boolean = false

    private var activeRenderJob: Job? = null
    private var modeSwitchJob: Job? = null
    private var exportJob: Job? = null
    private var cropDetectJob: Job? = null

    init {
        loadHomeMulticolorBanner()
    }

    private fun loadHomeMulticolorBanner() {
        viewModelScope.launch(Dispatchers.Default) {
            runCatching {
                val res = getApplication<Application>().resources
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeResource(res, R.drawable.ic_banner, bounds)
                var sample = 1
                val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
                while (maxSide / sample > 900) sample *= 2

                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val raw = BitmapFactory.decodeResource(res, R.drawable.ic_banner, opts) ?: return@runCatching
                val bannerAsset = engine.generateMulticolorBannerAsset(raw)
                if (bannerAsset.bitmap != raw && !raw.isRecycled) raw.recycle()
                _homeBannerAsset.value = bannerAsset
            }
        }
    }

    fun onPhotoPicked(uri: Uri) {
        activeRenderJob?.cancel()
        cropDetectJob?.cancel()
        val prevReady = _uiState.value as? MosaicUiState.Ready
        cropDetectJob = viewModelScope.launch {
            val decoded = ImageLoader.decodeScaledBitmap(getApplication(), uri, maxDimension = 2400)
            val bitmap = decoded.getOrElse { err ->
                _events.tryEmit(
                    MosaicEvent.ShowMessage(
                        err.localizedMessage ?: "Couldn't open photo.",
                        isError = true
                    )
                )
                return@launch
            }
            _uiState.value = MosaicUiState.Cropping(
                sourceBitmap = bitmap,
                detectedFaceRect = null,
                isDetectingFace = true,
                faceNotFound = false,
                previousResult = prevReady?.result,
                previousSource = prevReady?.sourceBitmap
            )
            detectAndApplyFaceCrop(bitmap)
        }
    }

    fun rotateCroppingPhoto() {
        val current = _uiState.value as? MosaicUiState.Cropping ?: return
        cropDetectJob?.cancel()
        cropDetectJob = viewModelScope.launch(Dispatchers.Default) {
            val matrix = Matrix().apply { postRotate(90f) }
            val rotated = Bitmap.createBitmap(
                current.sourceBitmap,
                0,
                0,
                current.sourceBitmap.width,
                current.sourceBitmap.height,
                matrix,
                true
            )
            _uiState.value = current.copy(
                sourceBitmap = rotated,
                detectedFaceRect = null,
                isDetectingFace = true,
                faceNotFound = false
            )
            detectAndApplyFaceCrop(rotated)
        }
    }

    private suspend fun detectAndApplyFaceCrop(bitmap: Bitmap) {
        val faceRect = FaceCropDetector.detectHairFaceNeckRect(bitmap)
        val latest = _uiState.value
        if (latest is MosaicUiState.Cropping && latest.sourceBitmap === bitmap) {
            _uiState.value = latest.copy(
                detectedFaceRect = faceRect,
                isDetectingFace = false,
                faceNotFound = faceRect == null
            )
        }
    }

    fun onCropConfirmed(croppedBitmap: Bitmap) {
        cropDetectJob?.cancel()
        activeRenderJob?.cancel()
        currentSourceBitmap = croppedBitmap
        activeRenderJob = viewModelScope.launch {
            runGeneration(source = croppedBitmap)
        }
    }

    fun onCropCancelled() {
        cropDetectJob?.cancel()
        val current = _uiState.value as? MosaicUiState.Cropping ?: return
        val prevResult = current.previousResult
        val prevSource = current.previousSource
        if (prevResult != null && prevSource != null && !prevSource.isRecycled) {
            _uiState.value = MosaicUiState.Ready(
                sourceBitmap = prevSource,
                result = prevResult,
                isLoupeEnabled = loupeEnabled
            )
        } else {
            _uiState.value = MosaicUiState.Empty
        }
    }

    fun onCroppedPhotoReady(croppedUri: Uri) {
        activeRenderJob?.cancel()
        activeRenderJob = viewModelScope.launch {
            _uiState.value = MosaicUiState.Generating(
                progress = 0.05f,
                statusLabel = "Loading cropped photo…",
                sourceBitmap = null,
                previewParticles = null,
                previousResult = null
            )

            val bitmapResult = ImageLoader.decodeScaledBitmap(getApplication(), croppedUri)
            val source = bitmapResult.getOrElse { err ->
                _uiState.value = MosaicUiState.Error(
                    message = err.localizedMessage ?: "Couldn't open cropped photo.",
                    previousResult = lastResult
                )
                return@launch
            }

            currentSourceBitmap = source
            runGeneration(source = source)
        }
    }

    fun onCropError(message: String) {
        _events.tryEmit(MosaicEvent.ShowMessage(message, isError = true))
    }

    fun selectMode(mode: MosaicMode) {
        if (selectedMode == mode) return
        selectedMode = mode
        val current = _uiState.value
        if (current !is MosaicUiState.Ready) return

        modeSwitchJob?.cancel()
        modeSwitchJob = viewModelScope.launch {
            val updated = engine.switchMode(current.result, mode)
            lastResult = updated
            val latest = _uiState.value
            if (latest is MosaicUiState.Ready) {
                _uiState.value = latest.copy(result = updated)
            }
        }
    }

    fun toggleLoupe() {
        val current = _uiState.value
        if (current !is MosaicUiState.Ready) return
        loupeEnabled = !loupeEnabled
        _uiState.value = current.copy(isLoupeEnabled = loupeEnabled)
    }

    fun returnToHome() {
        activeRenderJob?.cancel()
        modeSwitchJob?.cancel()
        exportJob?.cancel()
        cropDetectJob?.cancel()
        loupeEnabled = false
        selectedMode = MosaicMode.EMOJIS
        currentSourceBitmap = null
        lastResult = null
        _uiState.value = MosaicUiState.Empty
    }

    fun saveHdToGallery() {
        val current = _uiState.value
        if (current !is MosaicUiState.Ready || current.isExporting) return

        exportJob?.cancel()
        exportJob = viewModelScope.launch {
            _uiState.value = current.copy(isExporting = true)
            try {
                val hdBitmap = engine.renderHdExport(current.result)
                try {
                    val saveResult = MediaExportUtil.saveToGallery(getApplication(), hdBitmap)
                    saveResult.fold(
                        onSuccess = {
                            _events.tryEmit(MosaicEvent.ShowMessage("Saved 8K Ultra HD to Pictures/PhotoFromEmoji"))
                        },
                        onFailure = { err ->
                            _events.tryEmit(
                                MosaicEvent.ShowMessage(
                                    err.localizedMessage ?: "Could not save image",
                                    isError = true
                                )
                            )
                        }
                    )
                } finally {
                    if (!hdBitmap.isRecycled) hdBitmap.recycle()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _events.tryEmit(
                    MosaicEvent.ShowMessage(
                        t.localizedMessage ?: "Export failed",
                        isError = true
                    )
                )
            } finally {
                val latest = _uiState.value
                if (latest is MosaicUiState.Ready) {
                    _uiState.value = latest.copy(isExporting = false)
                }
            }
        }
    }

    fun shareHd(chooserTitle: String) {
        val current = _uiState.value
        if (current !is MosaicUiState.Ready || current.isExporting) return

        exportJob?.cancel()
        exportJob = viewModelScope.launch {
            _uiState.value = current.copy(isExporting = true)
            try {
                val hdBitmap = engine.renderHdExport(current.result)
                try {
                    val shareResult = MediaExportUtil.prepareShareIntent(
                        context = getApplication(),
                        bitmap = hdBitmap,
                        chooserTitle = chooserTitle
                    )
                    shareResult.fold(
                        onSuccess = { intent -> _events.tryEmit(MosaicEvent.ShareReady(intent)) },
                        onFailure = { err ->
                            _events.tryEmit(
                                MosaicEvent.ShowMessage(
                                    err.localizedMessage ?: "Could not prepare share image",
                                    isError = true
                                )
                            )
                        }
                    )
                } finally {
                    if (!hdBitmap.isRecycled) hdBitmap.recycle()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _events.tryEmit(
                    MosaicEvent.ShowMessage(
                        t.localizedMessage ?: "Share failed",
                        isError = true
                    )
                )
            } finally {
                val latest = _uiState.value
                if (latest is MosaicUiState.Ready) {
                    _uiState.value = latest.copy(isExporting = false)
                }
            }
        }
    }

    fun dismissError() {
        val source = currentSourceBitmap
        val prev = lastResult
        if (source != null && prev != null) {
            _uiState.value = MosaicUiState.Ready(
                sourceBitmap = source,
                result = prev,
                isLoupeEnabled = loupeEnabled
            )
        } else {
            _uiState.value = MosaicUiState.Empty
        }
    }

    private suspend fun runGeneration(source: Bitmap) {
        val particles = runCatching { engine.extractProcessingParticles(source) }.getOrNull()
        _uiState.value = MosaicUiState.Generating(
            progress = 0.10f,
            statusLabel = "Preparing palette…",
            sourceBitmap = source,
            previewParticles = particles,
            previousResult = null
        )

        try {
            val result = engine.generate(source, selectedMode) { progress, label ->
                _uiState.value = MosaicUiState.Generating(
                    progress = progress,
                    statusLabel = label,
                    sourceBitmap = source,
                    previewParticles = particles,
                    previousResult = null
                )
            }
            lastResult = result
            _uiState.value = MosaicUiState.Ready(
                sourceBitmap = source,
                result = result,
                isLoupeEnabled = loupeEnabled
            )
            _events.tryEmit(MosaicEvent.GenerationCompleted)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            _uiState.value = MosaicUiState.Error(
                message = t.localizedMessage ?: "Generation failed. Please try another photo.",
                previousResult = lastResult
            )
        }
    }

    override fun onCleared() {
        activeRenderJob?.cancel()
        modeSwitchJob?.cancel()
        exportJob?.cancel()
        cropDetectJob?.cancel()
        currentSourceBitmap = null
        lastResult = null
        _homeBannerAsset.value = null
        atlasProvider.clearCaches()
        super.onCleared()
    }
}
