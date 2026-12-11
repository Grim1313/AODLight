package bz.grim.aodlight.notify

import bz.grim.aodlight.config.LightOff

/** [colour] is the resolved app colour, never black. */
data class NotifInfo(val key: String, val postTime: Long, val whenMillis: Long, val colour: Int)

/**
 * Pending qualifying notifications. Each key carries an alertAt: when it was first posted, or reposted
 * with a changed `when` (a new message in an existing conversation). Silent reposts keep the old alertAt.
 */
class PendingTracker {
    private class Entry(val info: NotifInfo, val alertAt: Long)

    private val entries = HashMap<String, Entry>()
    private var seenAt = 0L
    private var lastActivity = 0L

    // An older entry can affect the cycle even while the newest colour stays unchanged.
    fun reset(all: List<NotifInfo>): Boolean {
        val active = all.mapTo(HashSet()) { it.key }
        var changed = entries.keys.retainAll(active)
        if (entries.isEmpty()) lastActivity = 0L
        for (info in all) if (posted(info)) changed = true
        return changed
    }

    fun posted(n: NotifInfo): Boolean {
        val previous = entries[n.key]
        val next = entryFor(n, previous)
        entries[n.key] = next
        lastActivity = maxOf(lastActivity, next.alertAt)
        return previous == null || previous.alertAt != next.alertAt || previous.info.colour != n.colour
    }

    fun removed(key: String): Boolean {
        val removed = entries.remove(key) != null
        if (entries.isEmpty()) lastActivity = 0L
        return removed
    }

    /** A newer message extends the whole cycle, even if that message is subsequently dismissed. */
    fun deadline(minutes: Int): Long? =
        if (minutes == 0 || entries.isEmpty()) null else lastActivity + minutes * 60_000L

    /** Restores an already running timeout when its newest notification has since been dismissed. */
    fun restoreActivity(time: Long) {
        if (entries.isNotEmpty()) lastActivity = maxOf(lastActivity, time)
    }

    val lastActivityAt get() = lastActivity

    fun knownAlertAt(key: String, whenMillis: Long): Long? =
        entries[key]?.takeIf { it.info.whenMillis == whenMillis }?.alertAt

    fun includes(key: String, mode: LightOff): Boolean {
        val entry = entries[key] ?: return false
        return mode == LightOff.ON_DISMISS || entry.alertAt > seenAt
    }

    fun markSeen(nowMillis: Long) {
        seenAt = nowMillis
    }

    private val byAlert = compareBy<Entry>({ it.alertAt }, { it.info.key })

    fun current(mode: LightOff): NotifInfo? = lit(mode).maxWithOrNull(byAlert)?.info

    fun colours(mode: LightOff): List<Int> =
        lit(mode).sortedWith(byAlert.reversed()).map { it.info.colour }.distinct().toList()

    /** When the newest alert still lighting the LED came in; a new one starts a fresh pulse burst. */
    fun latestAlert(mode: LightOff): Long? = lit(mode).maxOfOrNull { it.alertAt }

    private fun lit(mode: LightOff) = entries.values.asSequence().filter { mode == LightOff.ON_DISMISS || it.alertAt > seenAt }

    private fun entryFor(n: NotifInfo, previous: Entry?): Entry =
        if (previous == null || previous.info.whenMillis != n.whenMillis) Entry(n, n.postTime)
        else Entry(n, previous.alertAt)
}
