package bz.grim.aodlight.platform

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.WindowManager

/**
 * Everything specific to Samsung's One UI, so nothing else checks for Samsung; elsewhere it all does nothing.
 * Taken from Chainfire's HoleyLight (One UI 1–5) and unproven on One UI 8/9, so a failure falls back to stock.
 */
object OneUi {
    enum class Aod { OFF, ALWAYS, TAP_TO_SHOW, SCHEDULED }

    /** HoleyLight redrew every 6th frame in doze on battery; at our 30 fps that's 200 ms. */
    const val KEEP_ALIVE_MS = 200L

    @Volatile private var detected: Boolean? = null

    fun active(c: Context): Boolean = detected ?: detect(c).also { detected = it }

    // The feature is One UI's own, so a custom ROM on a Samsung phone doesn't count
    private fun detect(c: Context): Boolean =
        c.packageManager.hasSystemFeature("com.samsung.feature.samsung_experience_mobile") ||
            (Build.MANUFACTURER.equals("samsung", ignoreCase = true) && readInt(c, "aod_mode") != null)

    /** One UI skips drawing other windows while its AOD shows ("performDraw() was skipped by AOD_SHOW_STATE"). */
    fun prepareWindow(c: Context, params: WindowManager.LayoutParams) {
        if (!active(c)) return
        try {
            WindowManager.LayoutParams::class.java.getDeclaredMethod("semAddExtensionFlags", Int::class.java)
                .invoke(params, 0x40000)
        } catch (e: Exception) {
            // This One UI lacks the method: stock behaviour
        }
    }

    /**
     * In doze on battery One UI drops a window nothing redraws, and it may not honour the draw wake lock, so even a
     * still light needs redrawing every [KEEP_ALIVE_MS].
     */
    fun needsKeepAlive(c: Context, onBattery: Boolean, dozing: Boolean): Boolean = onBattery && dozing && active(c)

    /** Samsung's own always-on display setting (it ignores doze_always_on); null off One UI or when unreadable. */
    fun aod(c: Context): Aod? {
        if (!active(c)) return null
        return aodFrom(
            readInt(c, "aod_mode"),
            readInt(c, "aod_tap_to_show_mode"),
            readInt(c, "aod_mode_start_time"),
            readInt(c, "aod_mode_end_time"),
        )
    }

    private fun readInt(c: Context, key: String): Int? = try {
        Settings.System.getString(c.contentResolver, key)?.toIntOrNull()
    } catch (e: SecurityException) {
        null
    }
}

/** Start and end are minutes of the day; equal means no schedule. */
fun aodFrom(mode: Int?, tapToShow: Int?, start: Int?, end: Int?): OneUi.Aod? = when {
    mode == null -> null
    mode <= 0 -> OneUi.Aod.OFF
    (tapToShow ?: 0) > 0 -> OneUi.Aod.TAP_TO_SHOW
    start != null && end != null && start != end -> OneUi.Aod.SCHEDULED
    else -> OneUi.Aod.ALWAYS
}
