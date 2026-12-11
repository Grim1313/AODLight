package bz.grim.aodlight.notify

import android.app.Notification
import android.app.NotificationManager
import bz.grim.aodlight.config.FilterMode
import bz.grim.aodlight.config.LightConfig

const val TEST_CHANNEL_ID = "test"

enum class Eligibility { EXCLUDED, MUTED_BY_DND, ALLOWED }

private const val EXCLUDED_FLAGS = Notification.FLAG_ONGOING_EVENT or Notification.FLAG_NO_CLEAR or
    Notification.FLAG_FOREGROUND_SERVICE or Notification.FLAG_GROUP_SUMMARY

/**
 * Whether a notification should light the LED: dismissable, audible-importance, app not suspended, not ours,
 * and not muted by DND when [respectDnd]. The test always lights, so it proves the setup even under DND.
 */
fun eligibility(
    flags: Int, importance: Int, suspended: Boolean, dndBlocked: Boolean, respectDnd: Boolean,
    pkg: String, channelId: String, ownPkg: String,
): Eligibility = when {
    flags and EXCLUDED_FLAGS != 0 || importance < NotificationManager.IMPORTANCE_DEFAULT || suspended -> Eligibility.EXCLUDED
    pkg == ownPkg && channelId != TEST_CHANNEL_ID -> Eligibility.EXCLUDED
    pkg != ownPkg && dndBlocked && respectDnd -> Eligibility.MUTED_BY_DND
    else -> Eligibility.ALLOWED
}

/** Whether the app filter lets [pkg] light the LED; the test notification never comes here. */
fun passesFilter(pkg: String, cfg: LightConfig): Boolean = when (cfg.filterMode) {
    FilterMode.ALL -> true
    FilterMode.ALLOW -> pkg in cfg.allowList
    FilterMode.IGNORE -> pkg !in cfg.ignoreList
}
