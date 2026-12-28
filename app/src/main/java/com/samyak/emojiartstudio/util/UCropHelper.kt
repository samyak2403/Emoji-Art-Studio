package com.samyak.emojiartstudio.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import com.yalantis.ucrop.UCrop
import com.yalantis.ucrop.model.AspectRatio
import java.io.File

/**
 * Configures Yalantis uCrop with our dark obsidian & warm gold theme, free-style framing,
 * portrait aspect presets, and lossless high-resolution PNG output.
 */
object UCropHelper {

    private const val CROP_CACHE_DIR = "ucrop"
    private const val ACCENT_GOLD = 0xFFFFD60A.toInt()
    private const val DIMMED_SCRIM = 0xB8000000.toInt()

    fun buildCropIntent(
        context: Context,
        sourceUri: Uri,
        toolbarTitle: String
    ): Intent {
        val dir = File(context.cacheDir, CROP_CACHE_DIR).apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        val destUri = Uri.fromFile(File(dir, "cropped_${System.currentTimeMillis()}.png"))

        val options = UCrop.Options().apply {
            setCompressionFormat(Bitmap.CompressFormat.PNG)
            setCompressionQuality(100)
            setFreeStyleCropEnabled(true)
            setToolbarTitle(toolbarTitle)

            // Dark obsidian + gold visual harmony (uCrop 2.2.11 handles edge-to-edge status bars natively)
            setToolbarColor(Color.BLACK)
            setToolbarWidgetColor(Color.WHITE)
            setRootViewBackgroundColor(Color.BLACK)
            setActiveControlsWidgetColor(ACCENT_GOLD)
            setDimmedLayerColor(DIMMED_SCRIM)
            setCropFrameColor(Color.WHITE)
            setCropGridColor(0x55FFFFFF)

            setAspectRatioOptions(
                0,
                AspectRatio("Original", 0f, 0f),
                AspectRatio("1:1", 1f, 1f),
                AspectRatio("4:5", 4f, 5f),
                AspectRatio("3:4", 3f, 4f),
                AspectRatio("9:16", 9f, 16f)
            )
        }

        return UCrop.of(sourceUri, destUri)
            .withOptions(options)
            .withMaxResultSize(3200, 3200)
            .getIntent(context)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
