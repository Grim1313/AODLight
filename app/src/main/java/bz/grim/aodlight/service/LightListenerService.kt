package bz.grim.aodlight.service

import android.app.NotificationManager
import android.content.ComponentName
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import bz.grim.aodlight.config.LightConfig
import bz.grim.aodlight.config.LightOff
import bz.grim.aodlight.notify.TestReport
import bz.grim.aodlight.notify.TEST_CHANNEL_ID
import bz.grim.aodlight.config.Prefs
import bz.grim.aodlight.config.SeenApps
import bz.grim.aodlight.notify.NotifInfo
import bz.grim.aodlight.notify.passesFilter
import bz.grim.aodlight.notify.Eligibility
import bz.grim.aodlight.notify.eligibility

/** Feeds qualifying notifications (Owner + Private Space + forwarded) into [AppState.tracker]. */
class LightListenerService : NotificationListenerService() {
    private lateinit var colours: ColourResolver
    private lateinit var prefs: Prefs
    private lateinit var seen: SeenApps
    private var cfg = LightConfig()
    private lateinit var history: AlertHistory
    private var connected = false
    private val rememberTimes get() = cfg.timeoutMinutes > 0 || cfg.lightOff == LightOff.ON_UNLOCK

    // Notifications already showing light up or go dark as soon as DND or the app filter changes
    private val onPrefsChanged: () -> Unit = {
        val now = prefs.load()
        val changed = now.enabled != cfg.enabled || now.lightOff != cfg.lightOff || now.timeoutMinutes != cfg.timeoutMinutes ||
            now.respectDnd != cfg.respectDnd || now.filterMode != cfg.filterMode ||
            now.allowList != cfg.allowList || now.ignoreList != cfg.ignoreList || now.appColours != cfg.appColours
        cfg = now
        if (changed && !rememberTimes) history.clear()
        if (changed && connected) {
            if (!now.enabled) clearPending()
            else if (rebuild(currentRanking)) AppState.changed()
        }
    }

    override fun onCreate() {
        super.onCreate()
        colours = ColourResolver(this)
        history = AlertHistory(this)
        prefs = Prefs(this)
        seen = SeenApps(this)
        cfg = prefs.load()
        if (!rememberTimes) history.clear()
        prefs.onChange(onPrefsChanged)
    }

    override fun onDestroy() {
        disconnect()
        prefs.removeOnChange(onPrefsChanged)
        super.onDestroy()
    }

    override fun onListenerConnected() {
        connected = true
        AppState.rebuild = { rebuild(currentRanking) }
        rebuild(currentRanking)
        AppState.changed()
    }

    override fun onListenerDisconnected() {
        disconnect()
        requestRebind(ComponentName(this, LightListenerService::class.java))
    }

    private fun disconnect() {
        connected = false
        AppState.rebuild = null
        clearPending()
    }

    private fun clearPending() {
        if (AppState.tracker.reset(emptyList())) AppState.changed()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        if (!connected || !cfg.enabled) return
        val info = toInfo(sbn, rankingMap)
        // Most traffic (progress bars, media, silent reposts) leaves the light as it is: don't wake the overlay
        val changed = if (info != null) AppState.tracker.posted(info) else AppState.tracker.removed(sbn.key)
        if (changed) pendingChanged()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap) {
        if (!connected || !cfg.enabled) return
        if (rememberTimes) history.remove(sbn.key)
        if (AppState.tracker.removed(sbn.key)) pendingChanged()
    }

    override fun onNotificationRankingUpdate(rankingMap: RankingMap) {
        if (rebuild(rankingMap)) AppState.changed()
    }

    private fun rebuild(rankingMap: RankingMap?): Boolean {
        if (!connected || !cfg.enabled) return false
        // Throws if called while unbound; the next connect rebuilds anyway
        val active = try { activeNotifications } catch (e: SecurityException) { null } ?: return false
        val qualified = active.mapNotNull { toInfo(it, rankingMap) }
        if (rememberTimes) history.retain(active.mapTo(HashSet()) { it.key })
        val changed = AppState.tracker.reset(qualified)
        if (cfg.timeoutMinutes > 0) {
            AppState.tracker.restoreActivity(history.lastActivity)
            history.lastActivity = AppState.tracker.lastActivityAt
        }
        return changed
    }

    private fun pendingChanged() {
        if (cfg.timeoutMinutes > 0) history.lastActivity = AppState.tracker.lastActivityAt
        AppState.changed()
    }

    private fun toInfo(sbn: StatusBarNotification, rankingMap: RankingMap?): NotifInfo? {
        val n = sbn.notification
        if (sbn.packageName == packageName && n.channelId == TEST_CHANNEL_ID) {
            TestReport.received(n.`when`, sbn.key)
        }
        val ranking = Ranking()
        val ranked = rankingMap?.getRanking(sbn.key, ranking) == true
        val importance = if (ranked) ranking.importance else NotificationManager.IMPORTANCE_DEFAULT
        val suspended = ranked && ranking.isSuspended
        val dndBlocked = ranked && !ranking.matchesInterruptionFilter()
        val status = eligibility(n.flags, importance, suspended, dndBlocked, cfg.respectDnd, sbn.packageName, n.channelId ?: "", packageName)
        if (status == Eligibility.EXCLUDED || (status == Eligibility.MUTED_BY_DND && !rememberTimes)) return null
        if (sbn.packageName != packageName) {
            val own = sbn.user == Process.myUserHandle()
            // Recorded before filtering, so an app stays in the list after it's left out
            if (status == Eligibility.ALLOWED && (own || cfg.includeOtherProfiles)) seen.record(sbn.packageName, own)
            if (!passesFilter(sbn.packageName, cfg)) return null
        }
        val time = if (rememberTimes) {
            val original = AppState.tracker.knownAlertAt(sbn.key, n.`when`) ?: sbn.postTime
            history.alertAt(sbn.key, n.`when`, original)
        } else sbn.postTime
        // Muting hides the light, but the original message time still matters after DND or a reconnect.
        if (status == Eligibility.MUTED_BY_DND) return null
        val colour = cfg.appColours[sbn.packageName] ?: colours.colourFor(sbn)
        return NotifInfo(sbn.key, time, n.`when`, colour)
    }
}
