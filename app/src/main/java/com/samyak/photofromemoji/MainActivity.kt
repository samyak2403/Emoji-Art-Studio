package com.samyak.photofromemoji

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.samyak.photofromemoji.ui.screen.MosaicScreen
import com.samyak.photofromemoji.ui.state.MosaicViewModel
import com.samyak.photofromemoji.ui.theme.PhotoFromEmojiTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        setContent {
            PhotoFromEmojiTheme {
                val vm: MosaicViewModel = viewModel()
                MosaicScreen(viewModel = vm)
            }
        }
    }
}
