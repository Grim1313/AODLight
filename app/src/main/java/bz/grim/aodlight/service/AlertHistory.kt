package bz.grim.aodlight.service

import android.content.Context
import android.util.Base64
import androidx.core.content.edit
import java.security.MessageDigest

/** Preserve original alert times across reconnects and silent reposts. Keys and timestamps only,
 * outside settings backup. Hash Android keys because their optional tags can contain app data. */
internal class AlertHistory(context: Context) {
    private val prefs = context.getSharedPreferences("alert_times", Context.MODE_PRIVATE)
    private val digest = MessageDigest.getInstance("SHA-256")
    private data class Stamp(val whenMillis: Long, val time: Long, val id: String)
    private val known = mutableMapOf<String, Stamp>()
    private var reconciled = false
    private fun id(key: String) = Base64.encodeToString(digest.digest(key.toByteArray()), Base64.NO_WRAP)
    var lastActivity: Long
        get() = prefs.getLong("last_activity", 0L)
        set(value) {
            if (value != lastActivity) prefs.edit { putLong("last_activity", value) }
        }

    fun alertAt(key: String, whenMillis: Long, postTime: Long): Long {
        val cached = known[key]
        if (cached?.whenMillis == whenMillis) return cached.time
        val id = cached?.id ?: id(key)
        val previous = prefs.getString(id, null)
        val restored = previous?.takeIf { it.substringBefore('/') == whenMillis.toString() }
            ?.substringAfter('/')?.toLongOrNull()
        val time = restored ?: postTime
        if (restored == null) prefs.edit { putString(id, "$whenMillis/$time") }
        known[key] = Stamp(whenMillis, time, id)
        return time
    }

    fun remove(key: String) {
        // An active but filtered notification can still have a disk stamp from before reconnect.
        val id = known.remove(key)?.id ?: id(key)
        if (prefs.contains(id)) prefs.edit { remove(id) }
    }

    fun retain(active: Set<String>) {
        for (key in known.keys - active) remove(key)
        if (!reconciled) {
            val obsolete = prefs.all.keys - "last_activity" - active.mapTo(HashSet()) { known[it]?.id ?: id(it) }
            if (obsolete.isNotEmpty()) prefs.edit { obsolete.forEach { remove(it) } }
            reconciled = true
        }
    }

    fun clear() {
        known.clear()
        reconciled = true
        if (prefs.all.isNotEmpty()) prefs.edit { clear() }
    }
}
