package bz.grim.aodlight.ui

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import bz.grim.aodlight.R
import bz.grim.aodlight.notify.TEST_CHANNEL_ID
import bz.grim.aodlight.notify.TestReport
import bz.grim.aodlight.notify.TestProblem
import bz.grim.aodlight.config.Prefs
import bz.grim.aodlight.service.AppState

/** Posts one dismissable notification that lights the LED, for checking the setup. */
object TestNotifier {
    private const val ID = 1
    private const val DELAY_MS = 5_000L
    private val handler = Handler(Looper.getMainLooper())
    private var scheduled = false

    /** Called on the main thread. Keep the timer running if the screen locks during the countdown. */
    fun schedule(context: Context): Int? {
        if (scheduled) return R.string.test_pending
        val app = context.applicationContext
        val run = TestReport.begin()
        problem(app)?.let {
            TestReport.failed(run, it)
            return null
        }
        val power = app.getSystemService(PowerManager::class.java)
        val wake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AODLight:notificationTest")
        wake.acquire(DELAY_MS + 2_000L)
        scheduled = true
        handler.postDelayed({
            try {
                val why = problem(app)
                if (why != null) TestReport.failed(run, why)
                else {
                    post(app, run)
                    TestReport.sent(run)
                }
            } catch (_: SecurityException) {
                TestReport.failed(run, problem(app) ?: TestProblem.POST_DENIED)
            } finally {
                scheduled = false
                if (wake.isHeld) wake.release()
            }
        }, DELAY_MS)
        return R.string.test_scheduled
    }

    fun problem(c: Context): TestProblem? {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (!Prefs(c).load().enabled) return TestProblem.APP_OFF
        if (!nm.areNotificationsEnabled()) return TestProblem.NOTIFICATIONS_OFF
        val importance = nm.getNotificationChannel(TEST_CHANNEL_ID)?.importance
        return when {
            importance == NotificationManager.IMPORTANCE_NONE -> TestProblem.CHANNEL_OFF
            importance != null && importance < NotificationManager.IMPORTANCE_DEFAULT -> TestProblem.CHANNEL_QUIET
            !Status.listenerGranted(c) -> TestProblem.LISTENER_ACCESS
            AppState.rebuild == null -> TestProblem.LISTENER_DISCONNECTED
            !Status.accessibilityEnabled(c) -> TestProblem.ACCESSIBILITY_OFF
            else -> null
        }
    }

    private fun post(c: Context, run: Long) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(TEST_CHANNEL_ID, c.getString(R.string.test_channel), NotificationManager.IMPORTANCE_DEFAULT)
        )
        nm.notify(
            ID,
            Notification.Builder(c, TEST_CHANNEL_ID)
                .setWhen(run)
                .setSmallIcon(R.drawable.ic_ring)
                .setContentTitle(c.getString(R.string.test_title))
                .setContentText(c.getString(R.string.test_text))
                .setAutoCancel(true)
                .build()
        )
    }
}
