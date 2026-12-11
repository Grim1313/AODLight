package bz.grim.aodlight.ui

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import android.view.View
import android.widget.CheckBox
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ListView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import bz.grim.aodlight.R
import bz.grim.aodlight.colour.hexOf
import bz.grim.aodlight.config.FilterMode
import bz.grim.aodlight.config.SeenApps
import com.google.android.material.dialog.MaterialAlertDialogBuilder

private class App(val pkg: String, val label: String) {
    fun matches(query: String) = label.contains(query, true) || pkg.contains(query, true)

    // Hidden profile apps may expose only an identifier. Use a readable name in the colour picker.
    val colourLabel: String = if (label != pkg) label else {
        val parts = pkg.split('.')
        val name = parts.lastOrNull { it != "android" && it != "app" && it != "mobile" } ?: parts.last()
        name.replace('_', ' ').replaceFirstChar { it.titlecase() }
    }
}

fun Activity.chooseColourApp(colours: Map<String, Int>, includeOther: Boolean, onPick: (String, String) -> Unit) {
    val (own, other) = filterApps(colours.keys, includeOther)
    val apps = (own + other).sortedWith(compareByDescending<App> { it.pkg in colours }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.colourLabel })
    val view = layoutInflater.inflate(R.layout.dialog_app_colours, null)
    val list = view.findViewById<ListView>(R.id.colour_apps)
    val adapter = ArrayAdapter<String>(this, android.R.layout.simple_list_item_1)
    list.adapter = adapter
    var visible = apps
    fun filter(query: String) {
        visible = apps.filter { it.matches(query) || it.colourLabel.contains(query, true) }
        adapter.clear()
        adapter.addAll(visible.map { app ->
            val value = colours[app.pkg]?.let(::hexOf) ?: getString(R.string.colour_automatic)
            "${app.colourLabel} · $value"
        })
    }
    filter("")
    view.findViewById<EditText>(R.id.app_search).doAfterTextChanged { filter(it.toString().trim()) }
    val dialog = MaterialAlertDialogBuilder(this).setTitle(R.string.app_colours).setView(view)
        .setNegativeButton(android.R.string.cancel, null).show()
    list.setOnItemClickListener { _, _, index, _ ->
        val app = visible[index]
        dialog.dismiss()
        onPick(app.pkg, app.colourLabel)
    }
}

/**
 * [mode]'s list with [checked] ticked: this profile's apps, then, with [includeOther], other profiles' apps that
 * have notified. Done hands the ticked packages to [onDone], and Delete list an empty set; Cancel changes nothing.
 */
fun Activity.showAppFilter(mode: FilterMode, checked: Set<String>, includeOther: Boolean, onDone: (Set<String>) -> Unit) {
    val view = layoutInflater.inflate(R.layout.dialog_app_filter, null)
    view.findViewById<TextView>(R.id.hint).setText(
        if (mode == FilterMode.ALLOW) R.string.filter_allow_hint else R.string.filter_ignore_hint
    )
    val rows = view.findViewById<LinearLayout>(R.id.rows)
    val (own, other) = filterApps(checked, includeOther)
    val apps = own + other
    val picked = checked.toMutableSet()
    val boxes = apps.associateWith { app ->
        (layoutInflater.inflate(R.layout.item_filter_app, rows, false) as CheckBox).apply {
            text = app.label
            isChecked = app.pkg in picked
        }
    }
    val search = view.findViewById<EditText>(R.id.app_search)
    val selectedTitle = layoutInflater.inflate(R.layout.item_filter_hint, rows, false) as TextView
    selectedTitle.setText(R.string.filter_selected)
    selectedTitle.isAccessibilityHeading = true
    rows.addView(selectedTitle)
    fun group() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        rows.addView(this)
    }
    val selectedRows = group()
    val refreshSections = mutableListOf<(String) -> Unit>()
    val allHeader = view.findViewById<View>(R.id.all)
    val noneFound = layoutInflater.inflate(R.layout.item_filter_hint, rows, false) as TextView
    noneFound.setText(R.string.no_matching_apps)

    fun refresh() {
        val query = search.text.toString().trim()
        var anySelected = false
        var anyMatch = false
        for ((app, box) in boxes) {
            val matches = app.matches(query)
            box.visibility = if (matches) View.VISIBLE else View.GONE
            anyMatch = anyMatch || matches
            anySelected = anySelected || (matches && box.isChecked)
        }
        selectedTitle.visibility = if (anySelected) View.VISIBLE else View.GONE
        noneFound.visibility = if (anyMatch) View.GONE else View.VISIBLE
        refreshSections.forEach { it(query) }
    }

    val profileRows = mutableMapOf<App, LinearLayout>()
    fun arrange() {
        selectedRows.removeAllViews()
        profileRows.values.toSet().forEach { it.removeAllViews() }
        for ((app, box) in boxes) {
            box.isChecked = app.pkg in picked
            val parent = if (box.isChecked) selectedRows else profileRows.getValue(app)
            parent.addView(box)
        }
        refresh()
    }

    fun bulkControls(header: View, members: List<App>) {
        fun select(on: Boolean) {
            val query = search.text.toString().trim()
            for (app in members) if (app.matches(query)) {
                if (on) picked.add(app.pkg) else picked.remove(app.pkg)
            }
            arrange()
        }
        header.findViewById<View>(R.id.select_all).setOnClickListener { select(true) }
        header.findViewById<View>(R.id.select_none).setOnClickListener { select(false) }
    }
    allHeader.findViewById<TextView>(R.id.title).setText(R.string.filter_all_apps)
    bulkControls(allHeader, apps)

    fun profile(title: Int, members: List<App>, hint: View? = null) {
        val header = layoutInflater.inflate(R.layout.item_filter_section, rows, false)
        header.findViewById<TextView>(R.id.title).setText(title)
        val arrow = header.findViewById<View>(R.id.arrow)
        arrow.visibility = View.VISIBLE
        bulkControls(header, members)
        rows.addView(header)
        if (hint != null) rows.addView(hint)
        val content = group()
        members.forEach { profileRows[it] = content }
        var open = true
        refreshSections += { query ->
            val matching = members.any { it.matches(query) }
            val expanded = open || query.isNotEmpty()
            header.visibility = if (query.isEmpty() || matching) View.VISIBLE else View.GONE
            arrow.rotation = if (expanded) 0f else -90f
            content.visibility = if (expanded) View.VISIBLE else View.GONE
            hint?.visibility = if (open && query.isEmpty()) View.VISIBLE else View.GONE
            val controls = if (matching && expanded) View.VISIBLE else View.INVISIBLE
            header.findViewById<View>(R.id.select_all).visibility = controls
            header.findViewById<View>(R.id.select_none).visibility = controls
        }
        header.setOnClickListener { if (search.text.isNullOrBlank()) { open = !open; refresh() } }
    }
    profile(R.string.filter_this_profile, own)
    val hint = layoutInflater.inflate(R.layout.item_filter_hint, rows, false) as TextView
    if (includeOther) profile(R.string.filter_other_profiles, other, hint)
    else {
        hint.setText(R.string.filter_other_off_hint)
        hint.updatePadding(top = hint.paddingBottom * 2)
        rows.addView(hint)
        refreshSections += { query -> hint.visibility = if (query.isEmpty()) View.VISIBLE else View.GONE }
    }
    rows.addView(noneFound)
    for ((app, box) in boxes) box.setOnClickListener {
        if (box.isChecked) picked.add(app.pkg) else picked.remove(app.pkg)
        arrange()
    }
    arrange()
    search.doAfterTextChanged { refresh() }

    MaterialAlertDialogBuilder(this)
        .setTitle(if (mode == FilterMode.ALLOW) R.string.filter_allow else R.string.filter_ignore)
        .setView(view)
        .setPositiveButton(R.string.filter_done) { _, _ ->
            onDone(picked.toSet())
        }
        .setNegativeButton(android.R.string.cancel, null)
        .apply { if (checked.isNotEmpty()) setNeutralButton(R.string.filter_delete) { _, _ -> onDone(emptySet()) } }
        .show()
}

/** The packages in [listed] that the list shows under Other profiles: neither launcher apps here nor seen here. */
fun Activity.otherProfilePackages(listed: Set<String>): Set<String> =
    listed - launcherApps().map { it.activityInfo.packageName }.toSet() - SeenApps(this).get(own = true)

private fun Activity.launcherApps(): List<ResolveInfo> {
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return if (Build.VERSION.SDK_INT >= 33) {
        packageManager.queryIntentActivities(launcher, PackageManager.ResolveInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION") packageManager.queryIntentActivities(launcher, 0)
    }
}

/**
 * Apps for the list, each sorted by name. This profile: launcher apps plus those that have notified, named
 * where the package manager can see them. Other profiles can't be queried, so only those that have notified,
 * plus any already in [listed], by package name; an app in both profiles shows once, under this profile.
 * Without [includeOther], none from other profiles.
 */
private fun Activity.filterApps(listed: Set<String>, includeOther: Boolean): Pair<List<App>, List<App>> {
    val seen = SeenApps(this)
    val launcherLabels = launcherApps().associate {
        it.activityInfo.packageName to it.activityInfo.applicationInfo.loadLabel(packageManager).toString()
    }
    val ownPkgs = launcherLabels.keys + seen.get(own = true) - packageName
    val otherPkgs = if (includeOther) seen.get(own = false) + listed - ownPkgs - packageName else emptySet()
    fun label(pkg: String) = launcherLabels[pkg] ?: try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        pkg
    }
    return ownPkgs.map { App(it, label(it)) }.sortedBy { it.label.lowercase() } to
        otherPkgs.map { App(it, label(it)) }.sortedBy { it.label.lowercase() }
}
