package app.bolbol.tv.phone

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.util.Log
import android.view.Display
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.bolbol.tv.feature.playback.PlayerViewModel

/** A TV that Android itself connected (Miracast, HDMI cable), or null. */
@Composable
fun rememberSecondDisplay(): Display? {
    val context = LocalContext.current
    val manager = remember { context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager }
    fun find() = manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull()
    var display by remember { mutableStateOf(find()) }
    DisposableEffect(manager) {
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int) { display = find() }
            override fun onDisplayRemoved(id: Int) { display = find() }
            override fun onDisplayChanged(id: Int) = Unit
        }
        manager.registerDisplayListener(listener, null)
        display = find()
        onDispose { manager.unregisterDisplayListener(listener) }
    }
    return display
}

/** Shows only the film and its subtitles on [display], instead of a copy of the phone's screen. */
@Composable
fun SecondScreen(display: Display, vm: PlayerViewModel) {
    val activity = LocalActivity.current as? ComponentActivity ?: return
    DisposableEffect(display, vm) {
        val presentation = FilmPresentation(activity, display, vm)
        try {
            presentation.show()
        } catch (e: WindowManager.InvalidDisplayException) {
            Log.i("MehrnazCast", "second display is gone: ${e.message}")
        }
        onDispose { presentation.dismiss() }
    }
}

private class FilmPresentation(private val activity: ComponentActivity, display: Display, private val vm: PlayerViewModel) : Presentation(activity, display) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.decorView?.apply {
            setViewTreeLifecycleOwner(activity)
            setViewTreeSavedStateRegistryOwner(activity)
        }
        setContentView(
            ComposeView(context).apply {
                setContent {
                    PhoneTheme {
                        val status by vm.controller.status.collectAsStateWithLifecycle()
                        val style by vm.controller.subtitleStyle.collectAsStateWithLifecycle()
                        Box(Modifier.fillMaxSize().background(Color.Black)) {
                            Video(vm.player, status.videoAspectRatio)
                            SubtitleLines(vm, style, 0)
                        }
                    }
                }
            },
        )
    }
}
