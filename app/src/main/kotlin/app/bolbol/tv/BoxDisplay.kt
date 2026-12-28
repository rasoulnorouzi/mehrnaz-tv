package app.bolbol.tv

import android.content.Context
import android.content.res.Configuration
import android.util.DisplayMetrics
import android.view.Window
import android.view.WindowManager
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.roundToInt

/** Makes a "phone Android" TV box look like Android TV (docs/device.md §Boxes). No effect on a real Android TV. */
internal object BoxDisplay {

    /** Android TV always lays out on a 960 x 540 dp canvas; docs/design-system.md is drawn for it. */
    private const val TV_WIDTH_DP = 960

    /**
     * The density at which the long screen side is [TV_WIDTH_DP] wide. Boxes report phone or tablet densities
     * (160 at 1080p is common), which would draw the whole UI at half size.
     */
    fun tvDensityDpi(widthPx: Int, heightPx: Int): Int =
        (maxOf(widthPx, heightPx) * DisplayMetrics.DENSITY_DEFAULT / TV_WIDTH_DP.toFloat()).roundToInt()

    /** Override for `Activity.applyOverrideConfiguration`, or null when the device already has the TV canvas. */
    fun tvConfiguration(base: Context): Configuration? {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION") // the replacement needs API 30; boxes are older
        (base.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val dpi = tvDensityDpi(metrics.widthPixels, metrics.heightPixels)
        if (dpi <= 0 || dpi == base.resources.configuration.densityDpi) return null
        return Configuration().apply {
            densityDpi = dpi
            fontScale = 1f
        }
    }

    /** Boxes have a status bar and often a navigation bar; Android TV has neither. */
    fun hideSystemBars(window: Window) {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}
