package bz.grim.aodlight.notify

import android.content.Context
import android.content.SharedPreferences
import android.hardware.display.DisplayManager
import android.view.Display
import androidx.core.content.edit
import bz.grim.aodlight.R
import java.text.DateFormat
import java.util.Date

enum class TestProblem(val message: Int, val action: Int) {
    APP_OFF(R.string.test_app_off, R.string.test_enable),
    NOTIFICATIONS_OFF(R.string.test_permission_needed, R.string.test_open_notifications),
    CHANNEL_OFF(R.string.test_channel_off, R.string.test_open_channel),
    CHANNEL_QUIET(R.string.test_channel_quiet, R.string.test_open_channel),
    LISTENER_ACCESS(R.string.test_listener_access, R.string.status_listener),
    LISTENER_DISCONNECTED(R.string.test_listener_disconnected, R.string.test_reconnect),
    ACCESSIBILITY_OFF(R.string.test_accessibility_off, R.string.status_accessibility),
    POST_DENIED(R.string.test_post_denied, R.string.test_open_notifications),
}

/** Main-thread observations for the last manual test. Stores no notification content. */
object TestReport {
    private const val WINDOW_MS = 120_000L
    private const val SENT = 1
    private const val RECEIVED = 2
    private const val DOZING = 4
    private const val DRAW = 8
    private lateinit var prefs: SharedPreferences
    private lateinit var displays: DisplayManager
    private var started = 0L
    private var flags = 0
    private var closed = true
    var problem: TestProblem? = null
        private set
    var key: String? = null
        private set
    var onChange: (() -> Unit)? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences("last_test", Context.MODE_PRIVATE)
        displays = context.getSystemService(DisplayManager::class.java)
        started = prefs.getLong("started", 0L)
        flags = prefs.getInt("flags", 0)
        closed = prefs.getBoolean("closed", false)
        val savedProblem = prefs.getString("problem", null)
        problem = TestProblem.entries.firstOrNull { it.name == savedProblem }
    }

    fun begin(): Long {
        started = System.currentTimeMillis()
        flags = 0
        key = null
        closed = false
        problem = null
        prefs.edit { clear(); putLong("started", started) }
        onChange?.invoke()
        return started
    }

    fun failed(run: Long, why: TestProblem) {
        if (run != started) return
        closed = true
        problem = why
        key = null
        prefs.edit { putBoolean("closed", true); putString("problem", why.name) }
        onChange?.invoke()
    }

    private fun observing() = !closed && System.currentTimeMillis() - started in 0L..WINDOW_MS

    private fun note(flag: Int) {
        if (flags and flag != 0 || !observing()) return
        flags = flags or flag
        prefs.edit { putInt("flags", flags) }
        onChange?.invoke()
    }

    fun sent(run: Long) {
        if (run != started) return
        note(SENT)
        displayState(displays.getDisplay(Display.DEFAULT_DISPLAY)?.state)
    }

    fun received(run: Long, notificationKey: String) {
        if (run != started || !observing()) return
        if (flags and DRAW == 0) key = notificationKey
        note(RECEIVED)
        displayState(displays.getDisplay(Display.DEFAULT_DISPLAY)?.state)
    }

    fun displayState(state: Int?) {
        if (state == Display.STATE_DOZE || state == Display.STATE_DOZE_SUSPEND) note(DOZING)
    }

    fun drawRequested() {
        note(DRAW)
        key = null
    }

    fun unlocked() {
        if (!observing() || flags and SENT == 0) return
        closed = true
        key = null
        prefs.edit { putBoolean("closed", true) }
    }

    fun summary(context: Context): String? {
        if (started == 0L) return null
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(started))
        problem?.let { return context.getString(R.string.test_blocked, time, context.getString(it.message)) }
        fun mark(flag: Int) = if (flags and flag != 0) "✓" else "—"
        return context.getString(R.string.test_result, time,
            mark(SENT), mark(RECEIVED), mark(DOZING), mark(DRAW))
    }
}
