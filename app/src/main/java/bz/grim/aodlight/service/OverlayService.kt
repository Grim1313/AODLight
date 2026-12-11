package bz.grim.aodlight.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.edit
import bz.grim.aodlight.colour.displayColour
import bz.grim.aodlight.config.Animation
import bz.grim.aodlight.config.BurnIn
import bz.grim.aodlight.config.Charge
import bz.grim.aodlight.config.ColourMode
import bz.grim.aodlight.config.LightConfig
import bz.grim.aodlight.config.Offset
import bz.grim.aodlight.config.Prefs
import bz.grim.aodlight.config.batteryIcon
import bz.grim.aodlight.config.chargeState
import bz.grim.aodlight.config.defaultCutout
import bz.grim.aodlight.config.defaultDot
import bz.grim.aodlight.config.circle
import bz.grim.aodlight.config.defaultCircle
import bz.grim.aodlight.config.placementDiffers
import bz.grim.aodlight.platform.OneUi
import bz.grim.aodlight.notify.TestReport
import bz.grim.aodlight.render.FRAME_MS
import bz.grim.aodlight.render.COLOUR_INTERVAL_MS
import bz.grim.aodlight.render.LightState
import bz.grim.aodlight.render.LightView
import bz.grim.aodlight.render.box
import bz.grim.aodlight.render.contourHalfSize
import bz.grim.aodlight.render.cornerRadius
import bz.grim.aodlight.render.cutoutPath
import bz.grim.aodlight.render.effectiveAnimation
import bz.grim.aodlight.render.lineThickness
import bz.grim.aodlight.render.pulseFor
import bz.grim.aodlight.render.pulseFrameDelay
import bz.grim.aodlight.render.screenGeometry
import kotlin.random.Random

/**
 * Owns the full-screen overlay that covers the AOD with black and draws the light; [OverlayController] decides
 * when. Screen broadcasts can arrive late in doze, so they only trigger a re-check.
 */
class OverlayService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private lateinit var dm: DisplayManager
    private lateinit var pm: PowerManager
    private lateinit var prefs: Prefs
    private lateinit var wake: DozeWake
    private lateinit var controller: OverlayController
    private var view: LightView? = null
    private var cfg = LightConfig()
    private var lastDisplayState = -1
    private var deadline: Long? = null
    private val timeout = Runnable {
        deadline = null
        controller.refresh()
    }
    // Pulse bursts count from here (uptime): the cover going up, the display coming back from OFF, a new alert
    private var pulseStart = 0L
    private var lastAlert: Long? = null
    private var charge: Charge? = null
    private var batteryStart = 0L
    // A still light only runs frames for a colour transition or the One UI keep-alive.
    private var keepingStill = false

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY) return
            val state = dm.getDisplay(displayId)?.state ?: return
            if (state == lastDisplayState) return // ignore brightness / refresh-rate changes
            if (lastDisplayState == Display.STATE_OFF) pulseStart = SystemClock.uptimeMillis()
            lastDisplayState = state
            TestReport.displayState(state)
            evaluate()
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_USER_PRESENT) {
                val now = System.currentTimeMillis()
                AppState.tracker.markSeen(now)
                getSharedPreferences("screen_state", MODE_PRIVATE).edit { putLong("unlocked_at", now) }
                TestReport.unlocked()
                AppState.changed()
            }
            evaluate()
        }
    }

    private val onStateChanged: () -> Unit = { controller.refresh() }
    private val onPrefsChanged: () -> Unit = {
        val old = cfg
        cfg = prefs.load()
        if (cfg.systemAod != old.systemAod) view?.let {
            it.clear = cfg.systemAod
            wm.updateViewLayout(it, layoutParams())
        }
        if (cfg.placementDiffers(old)) controller.placementChanged()
        if (cfg.enabled != old.enabled) evaluate() else controller.refresh()
    }

    private val scheduler = object : Scheduler {
        override fun post(task: Runnable, delayMs: Long) {
            handler.postDelayed(task, delayMs)
        }

        override fun cancel(task: Runnable) {
            handler.removeCallbacks(task)
        }
    }

    private val host = object : OverlayController.Host {
        override fun coverUp() {
            AppState.rebuild?.invoke()
            pulseStart = SystemClock.uptimeMillis()
            batteryStart = SystemClock.uptimeMillis() // each showing fills from empty
            view = LightView(this@OverlayService).also {
                it.clear = cfg.systemAod
                wm.addView(it, layoutParams())
            }
        }

        override fun coverDown() {
            armTimeout(null)
            wake.releaseCpu() // a pulse pause may be holding it
            view?.let { wm.removeView(it) }
            view = null
        }

        override fun draw(offset: Offset): Light = this@OverlayService.draw(offset)

        override fun frame(): Long {
            val alive = keepAlive()
            // Kept alive, both locks hold until the next redraw
            wake.poke(if (alive) OneUi.KEEP_ALIVE_MS + 100 else 100)
            view?.invalidate()
            if (keepingStill) {
                if ((view?.state?.cycle?.size ?: 0) < 2) return OneUi.KEEP_ALIVE_MS
                val elapsed = SystemClock.uptimeMillis() - pulseStart
                val untilChange = COLOUR_INTERVAL_MS - elapsed % COLOUR_INTERVAL_MS
                if (alive) return minOf(untilChange, OneUi.KEEP_ALIVE_MS)
                wake.holdCpu(untilChange + 100)
                return untilChange
            }
            // Own timing: a pulse pause mustn't stretch these frames, which keep the CPU up anyway
            if (batteryAnimates()) return FRAME_MS
            if (effectiveAnimation(cfg.style, cfg.animation) != Animation.PULSE) return FRAME_MS
            if (alive) return minOf(pulseFrameDelay(SystemClock.uptimeMillis() - pulseStart, pulseFor(cfg)), OneUi.KEEP_ALIVE_MS)
            // In a pause nothing is drawn, but the CPU is held awake for it: unplugged, the Pixel 10a sleeps and this
            // uptime timer with it, so the next burst never came (2026-11-04). The saving is the drawing, not the CPU.
            // To let the CPU sleep too, wake for the next burst with an exact alarm instead (USE_EXACT_ALARM is granted
            // at install, but doze may limit how often alarms fire, which short pauses would hit).
            val delay = pulseFrameDelay(SystemClock.uptimeMillis() - pulseStart, pulseFor(cfg))
            if (delay > FRAME_MS) wake.holdCpu(delay + 1000)
            return delay
        }
    }

    override fun onServiceConnected() {
        wm = getSystemService(WindowManager::class.java)
        dm = getSystemService(DisplayManager::class.java)
        pm = getSystemService(PowerManager::class.java)
        prefs = Prefs(this)
        wake = DozeWake(this)
        controller = OverlayController(host, scheduler, SystemClock::elapsedRealtime) {
            // At least the battery outline's width, so it moves off its pixels
            val s = state(Offset(0, 0), null)
            BurnIn.next(Random, BurnIn.shift(maxOf(s.lineThickness(), s.battery?.stroke ?: 0f)))
        }
        cfg = prefs.load()
        lastDisplayState = dm.getDisplay(Display.DEFAULT_DISPLAY)?.state ?: Display.STATE_UNKNOWN
        dm.registerDisplayListener(displayListener, handler)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            // Android Auto keeps its own displays awake, so the device as a whole never sleeps and SCREEN_OFF/ON stop
            // coming (#9). The AOD's doze dream still starts and stops with the phone's own screen.
            addAction(Intent.ACTION_DREAMING_STARTED)
            addAction(Intent.ACTION_DREAMING_STOPPED)
        }
        // Exported: USER_PRESENT comes from SystemUI, an app uid, so a not-exported receiver never gets it.
        // Safe, all five actions are protected and only the system can send them. Android 12 has no flag.
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenReceiver, filter, RECEIVER_EXPORTED)
        else registerReceiver(screenReceiver, filter)
        registerReceiver(tickReceiver, IntentFilter(Intent.ACTION_TIME_TICK))
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        AppState.addListener(onStateChanged)
        prefs.onChange(onPrefsChanged)
        evaluate()
    }

    // Protected system broadcast, so no export flag is needed
    private val tickReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (deadline?.let { it <= System.currentTimeMillis() } == true) controller.refresh()
            else controller.tick()
        }
    }

    // Protected (no export flag) and sticky (current state at once)
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val next = chargeState(
                intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0),
                intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
                intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1),
                // API 34+; tells the 80% limit apart
                if (Build.VERSION.SDK_INT >= 34) intent.getIntExtra(BatteryManager.EXTRA_CHARGING_STATUS, -1) else -1,
            )
            // Also sent on voltage and temperature changes
            if (next != charge) {
                if (charge == null) batteryStart = SystemClock.uptimeMillis() // plugged in: fill from empty
                charge = next
                controller.refresh()
            }
        }
    }

    override fun onDestroy() {
        if (::prefs.isInitialized) {
            dm.unregisterDisplayListener(displayListener)
            unregisterReceiver(screenReceiver)
            unregisterReceiver(tickReceiver)
            unregisterReceiver(batteryReceiver)
            AppState.removeListener(onStateChanged)
            prefs.removeOnChange(onPrefsChanged)
            controller.stop()
        }
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    // Off counts as awake: the cover stays down and the system AOD shows as if AODLed weren't there
    private fun evaluate() = controller.screen(pm.isInteractive || !cfg.enabled)

    private fun layoutParams(): WindowManager.LayoutParams {
        val bounds = wm.maximumWindowMetrics.bounds
        @Suppress("DEPRECATION") // FLAG_FULLSCREEN: proven in the doze spike; keep the same window setup
        return WindowManager.LayoutParams(
            bounds.width(),
            bounds.height(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_FULLSCREEN,
            // See-through only over the system AOD: an opaque cover lets the system skip what's under it
            if (cfg.systemAod) PixelFormat.TRANSLUCENT else PixelFormat.OPAQUE,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setFitInsetsTypes(0)
            title = "AODLight"
            OneUi.prepareWindow(this@OverlayService, this)
        }
    }

    /** Recomputes what to draw at [offset] and hands it to the view. */
    private fun draw(offset: Offset): Light {
        val v = view ?: return Light.OFF
        // Display fully off (no AOD): stop the frame and shift loops; the display listener redraws on DOZE / ON
        if (lastDisplayState == Display.STATE_OFF) {
            armTimeout(null)
            wake.releaseCpu() // a pulse pause may be holding it
            return Light.OFF
        }
        val tracker = AppState.tracker
        val alert = tracker.latestAlert(cfg.lightOff)
        val end = tracker.deadline(cfg.timeoutMinutes)
        val active = alert != null && (end == null || end > System.currentTimeMillis())
        armTimeout(end.takeIf { active })
        val cycling = cfg.cycleColours && cfg.colourMode == ColourMode.APP
        val cycle = if (active && cycling) tracker.colours(cfg.lightOff)
            else emptyList()
        val current = if (active && cycle.isEmpty()) tracker.current(cfg.lightOff) else null
        val colour = cycle.firstOrNull() ?: current?.let { displayColour(it.colour, cfg) }
        if (alert != lastAlert) {
            lastAlert = alert
            pulseStart = SystemClock.uptimeMillis()
        }
        val state = state(offset, colour, cycle)
        wake.poke()
        v.state = state
        TestReport.key?.let { key ->
            if (active && (current?.key == key || cycling && tracker.includes(key, cfg.lightOff))) {
                TestReport.drawRequested()
            }
        }
        val light = lightFor(
            colour, effectiveAnimation(cfg.style, cfg.animation) != Animation.OFF, state.battery != null, batteryAnimates(),
        )
        keepingStill = light == Light.STILL && (cycle.size > 1 || keepAlive())
        return if (keepingStill) Light.ANIMATED else light
    }

    private fun batteryAnimates() = cfg.batteryIcon && charge?.full == false

    private fun armTimeout(end: Long?) {
        if (end == deadline) return
        deadline = end
        handler.removeCallbacks(timeout)
        if (end != null) handler.postDelayed(timeout, (end - System.currentTimeMillis()).coerceAtLeast(1L))
    }

    private fun keepAlive() = OneUi.needsKeepAlive(
        this, charge == null, lastDisplayState == Display.STATE_DOZE || lastDisplayState == Display.STATE_DOZE_SUSPEND,
    )

    /** The saved config on this screen, with placements left at default derived from the cutout. */
    private fun state(offset: Offset, colour: Int?, cycle: List<Int> = emptyList()): LightState {
        val (width, height, cutout) = screenGeometry()
        val path = cutoutPath()
        return LightState(
            cfg = cfg,
            ring = cfg.circle() ?: defaultCircle(cfg.style, path?.box(), width),
            dot = cfg.dot ?: defaultDot(cutout, width),
            colour = colour,
            cycle = cycle,
            offset = offset,
            cornerRadius = cornerRadius(),
            aod = true,
            cutout = cfg.cutout ?: path?.let { defaultCutout(it.box(), it.contourHalfSize()) },
            cutoutPath = path,
            pulse = pulseFor(cfg),
            pulseStart = pulseStart,
            battery = charge?.takeIf { cfg.batteryIcon }
                ?.let { batteryIcon(width, height, resources.displayMetrics.density, offset) },
            charge = charge,
            batteryStart = batteryStart,
            batteryAnimates = true,
        )
    }
}
