package bz.grim.aodlight

import android.app.Application
import bz.grim.aodlight.service.AppState
import bz.grim.aodlight.notify.TestReport
import com.google.android.material.color.DynamicColors

class AodLedApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppState.tracker.markSeen(getSharedPreferences("screen_state", MODE_PRIVATE).getLong("unlocked_at", 0L))
        TestReport.init(this)
        DynamicColors.applyToActivitiesIfAvailable(this)
    }
}
