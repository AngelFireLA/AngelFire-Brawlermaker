package com.angelfirela.brawlermaker.android

import android.app.Application
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Modifier
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.angelfirela.brawlermaker.ui.AppState
import com.angelfirela.brawlermaker.ui.BrawlerMakerApp

class MainViewModel(application: Application) : AndroidViewModel(application) {
    val platform = AndroidPlatform(application)
    val state = AppState(platform, viewModelScope).apply { errors.catchCrashes() }
}

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()

    private val open = registerForActivityResult(ActivityResultContracts.OpenDocument()) { model.platform.onOpened(it) }
    private val save = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { model.platform.onOpened(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        model.platform.activity = this
        setContent {
            BackHandler(enabled = model.state.canGoBack) { model.state.back() }
            BrawlerMakerApp(model.state, BuildConfig.VERSION_NAME, Modifier.windowInsetsPadding(WindowInsets.safeDrawing))
        }
    }

    override fun onDestroy() {
        if (model.platform.activity === this) model.platform.activity = null
        super.onDestroy()
    }

    fun launchOpen() = open.launch(arrayOf("*/*"))
    fun launchSave(name: String) = save.launch(name)

    fun keepScreenOn(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}
