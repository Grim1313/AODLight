package bz.grim.aodlight.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.text.util.Linkify
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import bz.grim.aodlight.R
import bz.grim.aodlight.colour.Palette
import bz.grim.aodlight.colour.hexOf
import bz.grim.aodlight.colour.hueSaturationBrightness
import bz.grim.aodlight.colour.parseHex
import bz.grim.aodlight.colour.pickedColour
import bz.grim.aodlight.colour.visibleOnBlack
import bz.grim.aodlight.config.Animation
import bz.grim.aodlight.config.ColourMode
import bz.grim.aodlight.config.FilterMode
import bz.grim.aodlight.config.LightConfig
import bz.grim.aodlight.config.LightOff
import bz.grim.aodlight.config.TIMEOUT_MINUTES
import bz.grim.aodlight.notify.TestReport
import bz.grim.aodlight.notify.TestProblem
import bz.grim.aodlight.notify.TEST_CHANNEL_ID
import bz.grim.aodlight.config.Prefs
import bz.grim.aodlight.config.SeenApps
import bz.grim.aodlight.config.Style
import bz.grim.aodlight.config.withFilterList
import bz.grim.aodlight.config.withoutPackages
import bz.grim.aodlight.platform.OneUi
import bz.grim.aodlight.platform.readAodSwitch
import bz.grim.aodlight.render.cutoutPath
import bz.grim.aodlight.render.effectiveAnimation
import bz.grim.aodlight.service.LightListenerService
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.google.android.material.snackbar.Snackbar

internal const val DISABLED_ALPHA = 0.38f // Material's opacity for disabled content

class SettingsActivity : AppCompatActivity() {
    private lateinit var prefs: Prefs
    private lateinit var cfg: LightConfig
    private lateinit var statusRows: LinearLayout
    private val readyStatusRows = mutableListOf<View>()
    private var statusExpanded = false
    private lateinit var enabledSwitch: MaterialSwitch
    private lateinit var otherProfilesSwitch: MaterialSwitch
    private lateinit var batteryIconSwitch: MaterialSwitch
    private lateinit var systemAodSwitch: MaterialSwitch
    private lateinit var lightSettings: View
    private lateinit var palette: ChipGroup
    private lateinit var customChip: Chip
    private lateinit var styleMenu: StyleMenu
    private var cutout: Path? = null
    // Android restores checked states before onResume loads cfg. Ignore those callbacks
    // until syncControls has applied the saved preferences.
    private var binding = true

    private val animations = mapOf(Animation.OFF to R.id.anim_off, Animation.PULSE to R.id.anim_pulse, Animation.MOTION to R.id.anim_motion)
    private val colourModes = mapOf(ColourMode.APP to R.id.colour_app, ColourMode.FIXED to R.id.colour_fixed)
    private val lightOffs = mapOf(LightOff.ON_DISMISS to R.id.off_dismiss, LightOff.ON_UNLOCK to R.id.off_unlock)
    private val dndModes = mapOf(true to R.id.dnd_respect, false to R.id.dnd_ignore)
    private val filterModes = mapOf(FilterMode.ALL to R.id.filter_all, FilterMode.ALLOW to R.id.filter_allow, FilterMode.IGNORE to R.id.filter_ignore)

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scheduleTest()
        else TestReport.failed(TestReport.begin(), TestProblem.NOTIFICATIONS_OFF)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        // Edge to edge (targetSdk 35): keep the toolbar below the status bar and the last button above the nav bar
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { root, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            root.updatePadding(top = bars.top)
            findViewById<View>(R.id.content).updatePadding(bottom = bars.bottom)
            insets
        }
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            inflateMenu(R.menu.settings)
            setOnMenuItemClickListener {
                when (it.itemId) {
                    R.id.about -> showAbout()
                    R.id.close -> finish() // only closes this screen; the light keeps running in its services
                }
                true
            }
        }
        prefs = Prefs(this)
        statusRows = findViewById(R.id.status_rows)
        statusExpanded = savedInstanceState?.getBoolean("statusExpanded") == true
        findViewById<View>(R.id.status_toggle).setOnClickListener {
            statusExpanded = !statusExpanded
            updateStatusSummary()
        }
        lightSettings = findViewById(R.id.light_settings)
        palette = findViewById(R.id.palette)
        enabledSwitch = findViewById(R.id.enabled)
        enabledSwitch.setOnCheckedChangeListener { _, on -> if (!binding) save(cfg.copy(enabled = on)) }
        batteryIconSwitch = findViewById(R.id.battery_icon)
        batteryIconSwitch.setOnCheckedChangeListener { _, on -> if (!binding) save(cfg.copy(batteryIcon = on)) }
        systemAodSwitch = findViewById(R.id.system_aod)
        systemAodSwitch.setOnCheckedChangeListener { _, on -> if (!binding) save(cfg.copy(systemAod = on)) }
        otherProfilesSwitch = findViewById(R.id.other_profiles)
        otherProfilesSwitch.setOnCheckedChangeListener { _, on ->
            if (binding) return@setOnCheckedChangeListener
            if (on) save(cfg.copy(includeOtherProfiles = true)) else leaveOutOtherProfiles()
        }

        findViewById<View>(R.id.help_status).setOnClickListener { showHelp(it, R.string.help_status) }
        findViewById<View>(R.id.help_other_profiles).setOnClickListener { showHelp(it, R.string.help_other_profiles, above = true) }
        findViewById<View>(R.id.help_filter).setOnClickListener { showHelp(it, R.string.help_filter, above = true) }
        findViewById<View>(R.id.help_light_off).setOnClickListener { showHelp(it, R.string.help_light_off, above = true) }
        findViewById<View>(R.id.help_respect_dnd).setOnClickListener { showHelp(it, R.string.help_respect_dnd, above = true) }
        cutout = cutoutPath()
        buildStyleMenu()
        // Clicks, not checks: tapping Pulse when it's already in use opens its settings again
        findViewById<View>(R.id.anim_off).setOnClickListener { save(cfg.copy(animation = Animation.OFF)) }
        findViewById<View>(R.id.anim_pulse).setOnClickListener { editPulse() }
        findViewById<View>(R.id.anim_motion).setOnClickListener { save(cfg.copy(animation = Animation.MOTION)) }
        bindToggle(R.id.colour_group, colourModes) { cfg.copy(colourMode = it) }
        bindToggle(R.id.light_off_group, lightOffs) { cfg.copy(lightOff = it) }
        findViewById<View>(R.id.notification_timeout).setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.notification_timeout)
                .setSingleChoiceItems(TIMEOUT_MINUTES.map(::timeoutLabel).toTypedArray(), TIMEOUT_MINUTES.indexOf(cfg.timeoutMinutes)) { dialog, index ->
                    save(cfg.copy(timeoutMinutes = TIMEOUT_MINUTES[index]))
                    dialog.dismiss()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
        bindToggle(R.id.dnd_group, dndModes) { cfg.copy(respectDnd = it) }
        // Clicks, not checks: tapping the list already in use opens it again
        findViewById<View>(R.id.filter_all).setOnClickListener { save(cfg.copy(filterMode = FilterMode.ALL)) }
        findViewById<View>(R.id.filter_allow).setOnClickListener { editFilterList(FilterMode.ALLOW) }
        findViewById<View>(R.id.filter_ignore).setOnClickListener { editFilterList(FilterMode.IGNORE) }
        // Spoken as "Animation: Off", so an option makes sense when reached by touch rather than after its label
        mapOf(
            R.id.animation_group to R.string.setting_animation, R.id.colour_group to R.string.setting_colour,
            R.id.filter_group to R.string.setting_filter, R.id.light_off_group to R.string.setting_light_off,
            R.id.dnd_group to R.string.setting_respect_dnd,
        ).forEach { (group, label) ->
            findViewById<ViewGroup>(group).children.forEach {
                it.contentDescription = getString(R.string.option_description, getString(label), (it as Button).text)
            }
        }
        fitFilterButtons()
        findViewById<View>(R.id.help_cycle_colours).setOnClickListener { showHelp(it, R.string.help_cycle, above = true) }
        buildPalette()
        findViewById<MaterialSwitch>(R.id.cycle_colours).setOnCheckedChangeListener { _, on ->
            if (!binding) save(cfg.copy(cycleColours = on))
        }
        findViewById<View>(R.id.cycle_row).setOnClickListener { findViewById<View>(R.id.cycle_colours).performClick() }
        findViewById<View>(R.id.app_colours).setOnClickListener {
            chooseColourApp(cfg.appColours, cfg.includeOtherProfiles) { pkg, label ->
                showColourPicker(label, cfg.appColours[pkg] ?: Palette.WHITE,
                    onAutomatic = { save(cfg.copy(appColours = cfg.appColours - pkg)) },
                    onColour = { save(cfg.copy(appColours = cfg.appColours + (pkg to it))) })
            }
        }

        findViewById<View>(R.id.adjust).setOnClickListener { startActivity(Intent(this, EditorActivity::class.java)) }
        findViewById<View>(R.id.test).setOnClickListener {
            // Android 12 has no notification permission: notifications are allowed by default
            if (!cfg.enabled || Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            ) {
                scheduleTest()
            } else {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        cfg = prefs.load() // the editor may have changed the style
        syncControls()
        buildStatusRows()
        TestReport.onChange = {
            showTestResult()
            if (TestReport.problem != null) findViewById<View>(R.id.test_fix).apply {
                post { requestRectangleOnScreen(Rect(0, 0, width, height)) }
            }
        }
        showTestResult()
    }

    override fun onPause() {
        TestReport.onChange = null
        super.onPause()
    }

    private fun timeoutLabel(minutes: Int) = if (minutes == 0) getString(R.string.timeout_unlimited)
        else resources.getQuantityString(R.plurals.timeout_minutes, minutes, minutes)

    private fun showTestResult() {
        val result = TestReport.summary(this)
        findViewById<TextView>(R.id.test_result).apply {
            text = result
            visibility = if (result == null) View.GONE else View.VISIBLE
        }
        val problem = TestReport.problem
        findViewById<Button>(R.id.test_fix).apply {
            val canFix = problem == TestProblem.POST_DENIED ||
                (problem != null && TestNotifier.problem(this@SettingsActivity) == problem)
            visibility = if (canFix) View.VISIBLE else View.GONE
            if (problem != null) {
                setText(problem.action)
                setOnClickListener { fixTest(problem) }
            }
        }
    }

    private fun fixTest(problem: TestProblem) {
        when (problem) {
            TestProblem.APP_OFF -> save(cfg.copy(enabled = true))
            TestProblem.NOTIFICATIONS_OFF, TestProblem.POST_DENIED -> open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            TestProblem.CHANNEL_OFF, TestProblem.CHANNEL_QUIET -> open(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName).putExtra(Settings.EXTRA_CHANNEL_ID, TEST_CHANNEL_ID))
            TestProblem.LISTENER_ACCESS -> open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(this, LightListenerService::class.java).flattenToString()))
            TestProblem.LISTENER_DISCONNECTED -> {
                NotificationListenerService.requestRebind(ComponentName(this, LightListenerService::class.java))
                Snackbar.make(findViewById(R.id.root), R.string.test_rebind_requested, Snackbar.LENGTH_LONG).show()
            }
            TestProblem.ACCESSIBILITY_OFF -> open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        showTestResult()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("statusExpanded", statusExpanded)
    }

    private fun <T> bindToggle(groupId: Int, ids: Map<T, Int>, update: (T) -> LightConfig) {
        findViewById<MaterialButtonToggleGroup>(groupId).addOnButtonCheckedListener { _, id, checked ->
            if (!checked || binding) return@addOnButtonCheckedListener
            save(update(ids.entries.first { it.value == id }.key))
        }
    }

    /** Opens [mode]'s list; Done saves it and switches to it, and a list saved empty is deleted, with an Undo. */
    private fun editFilterList(mode: FilterMode) {
        syncControls() // the tap checked this option; it waits for Done
        val before = cfg
        showAppFilter(mode, if (mode == FilterMode.ALLOW) cfg.allowList else cfg.ignoreList, cfg.includeOtherProfiles) { picked ->
            save(cfg.withFilterList(mode, picked) ?: return@showAppFilter)
            if (picked.isEmpty()) Snackbar.make(
                findViewById(R.id.root),
                if (mode == FilterMode.ALLOW) R.string.filter_allow_deleted else R.string.filter_ignore_deleted,
                Snackbar.LENGTH_LONG,
            ).setAction(R.string.undo) {
                // The list comes back, and the filter as it was before
                save(
                    if (mode == FilterMode.ALLOW) cfg.copy(filterMode = before.filterMode, allowList = before.allowList)
                    else cfg.copy(filterMode = before.filterMode, ignoreList = before.ignoreList)
                )
            }.show()
        }
    }

    /** Off forgets other profiles' apps and takes them off both lists; asks first when that changes a list. */
    private fun leaveOutOtherProfiles() {
        val listed = otherProfilePackages(cfg.allowList + cfg.ignoreList + cfg.appColours.keys)
        fun apply() {
            save(cfg.copy(includeOtherProfiles = false).withoutPackages(listed))
            SeenApps(this).forget(own = false)
        }
        if (listed.isEmpty()) return apply()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.other_profiles_off_title)
            .setMessage(resources.getQuantityString(R.plurals.other_profiles_off_message, listed.size, listed.size))
            .setPositiveButton(R.string.other_profiles_off) { _, _ -> apply() }
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { syncControls() } // Cancel turns the switch back on
            .show()
    }

    /** Opens the pulse settings; Done saves them and switches to Pulse. */
    private fun editPulse() {
        syncControls() // the tap checked Pulse; it waits for Done
        showPulse(cfg.pulse) { save(cfg.copy(animation = Animation.PULSE, pulse = it)) }
    }

    private fun scheduleTest() {
        val message = TestNotifier.schedule(this) ?: return
        Snackbar.make(findViewById(R.id.root), message, Snackbar.LENGTH_LONG).show()
    }

    private fun showAbout() {
        val version = if (Build.VERSION.SDK_INT >= 33) {
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0)).versionName
        } else {
            @Suppress("DEPRECATION") packageManager.getPackageInfo(packageName, 0).versionName
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.app_name)
            .setMessage(getString(R.string.about_version, version) + "\n\n" + getString(R.string.about_links))
            .setPositiveButton(android.R.string.ok, null)
            .show()
        // Tapping a link opens the browser; the app itself has no internet permission
        dialog.findViewById<TextView>(android.R.id.message)?.let { Linkify.addLinks(it, Linkify.WEB_URLS) }
    }

    private fun buildStyleMenu() {
        styleMenu = StyleMenu(findViewById(R.id.style_field), findViewById(R.id.style_menu), cutout) {
            if (!binding) save(cfg.copy(style = it))
        }
    }

    /** Stack the segments if large text or a narrow window leaves too little room for their labels. */
    private fun fitFilterButtons() {
        val group = findViewById<MaterialButtonToggleGroup>(R.id.filter_group)
        val buttons = group.children.filterIsInstance<Button>().toList()
        group.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val required = buttons.sumOf { button ->
                val text = button.transformationMethod?.getTransformation(button.text, button) ?: button.text
                maxOf(button.minimumWidth, kotlin.math.ceil(button.paint.measureText(text.toString())).toInt() +
                    button.compoundPaddingLeft + button.compoundPaddingRight)
            }
            val stack = required > right - left - group.paddingLeft - group.paddingRight
            val orientation = if (stack) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            if (group.orientation != orientation) {
                group.orientation = orientation
                buttons.forEach { button ->
                    val params = button.layoutParams as LinearLayout.LayoutParams
                    params.width = if (stack) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
                    params.weight = if (stack) 0f else 1f
                    button.layoutParams = params
                }
            }
        }
    }

    private fun buildPalette() {
        val names = resources.getStringArray(R.array.palette_names)
        Palette.ALL.forEachIndexed { i, colour ->
            palette.addView(Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
                id = View.generateViewId()
                tag = colour
                text = names[i]
                isCheckable = true
                chipIcon = getDrawable(R.drawable.ic_ring)
                chipIconTint = ColorStateList.valueOf(colour)
                isChipIconVisible = true
            })
        }
        // Custom opens the picker on every tap; it's checked by syncControls once a custom colour is saved
        customChip = Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
            id = View.generateViewId()
            text = getString(R.string.colour_custom)
            isCheckable = true
            chipIcon = getDrawable(R.drawable.ic_ring)
            isChipIconVisible = true
            setOnClickListener {
                showColourPicker(getString(R.string.colour_custom_title), cfg.fixedColour) { save(cfg.copy(fixedColour = it)) }
            }
        }
        palette.addView(customChip)
        palette.setOnCheckedStateChangeListener { group, checkedIds ->
            if (binding || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val colour = group.findViewById<Chip>(checkedIds[0]).tag as? Int ?: return@setOnCheckedStateChangeListener
            save(cfg.copy(fixedColour = colour))
        }
    }

    private fun showColourPicker(title: String, initial: Int, onAutomatic: (() -> Unit)? = null, onColour: (Int) -> Unit) {
        val view = layoutInflater.inflate(R.layout.dialog_colour, null)
        val preview = view.findViewById<ImageView>(R.id.preview)
        val warning = view.findViewById<View>(R.id.contrast_warning)
        val hue = view.findViewById<Slider>(R.id.hue)
        val saturation = view.findViewById<Slider>(R.id.saturation)
        val brightness = view.findViewById<Slider>(R.id.brightness)
        val hex = view.findViewById<EditText>(R.id.hex)
        // The colour that OK saves: from the sliders, or exactly as typed in the hex field
        var colour = initial
        // Sliders and hex field follow each other; syncing stops each from echoing back into the other
        var syncing = false
        fun show() {
            preview.imageTintList = ColorStateList.valueOf(colour)
            warning.visibility = if (visibleOnBlack(colour)) View.INVISIBLE else View.VISIBLE
        }
        fun setSliders() {
            val (h, s, v) = hueSaturationBrightness(colour)
            syncing = true
            hue.value = h
            saturation.value = s
            brightness.value = v
            syncing = false
        }
        fun setHex() {
            syncing = true
            hex.setText(hexOf(colour))
            syncing = false
        }
        setSliders()
        setHex()
        show()
        val fromSliders = Slider.OnChangeListener { _, _, _ ->
            if (syncing) return@OnChangeListener
            colour = pickedColour(hue.value, saturation.value, brightness.value)
            setHex()
            show()
        }
        listOf(hue, saturation, brightness).forEach { it.addOnChangeListener(fromSliders) }
        hex.doAfterTextChanged { text ->
            if (syncing) return@doAfterTextChanged
            colour = parseHex(text.toString()) ?: return@doAfterTextChanged
            setSliders()
            show()
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(view)
            .setPositiveButton(android.R.string.ok) { _, _ -> onColour(colour) }
            .apply { if (onAutomatic != null) setNeutralButton(R.string.colour_automatic) { _, _ -> onAutomatic() } }
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { syncControls() } // a cancelled pick leaves the previous chip checked
            .show()
        hex.doAfterTextChanged {
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).isEnabled = parseHex(it.toString()) != null
        }
    }

    private fun save(c: LightConfig) {
        val enabledChanged = cfg.enabled != c.enabled
        cfg = c
        prefs.save(c)
        syncControls()
        if (enabledChanged) showTestResult()
    }

    private fun syncControls() {
        binding = true
        enabledSwitch.isChecked = cfg.enabled
        setTreeEnabled(lightSettings, cfg.enabled)
        styleMenu.show(cfg.style)
        // Ripple and Radar only exist in motion: Motion shows as chosen and Off and Pulse can't be picked.
        // A dot on Motion pulses (effectiveAnimation): Motion can't be picked and shows as Pulse.
        findViewById<MaterialButtonToggleGroup>(R.id.animation_group)
            .check(animations.getValue(effectiveAnimation(cfg.style, cfg.animation)))
        when (cfg.style) {
            Style.RIPPLE, Style.RADAR -> listOf(R.id.anim_off, R.id.anim_pulse)
            Style.DOT -> listOf(R.id.anim_motion)
            else -> emptyList()
        }.forEach { findViewById<View>(it).isEnabled = false }
        findViewById<MaterialButtonToggleGroup>(R.id.colour_group).check(colourModes.getValue(cfg.colourMode))
        findViewById<MaterialButtonToggleGroup>(R.id.light_off_group).check(lightOffs.getValue(cfg.lightOff))
        findViewById<Button>(R.id.notification_timeout).text = getString(R.string.timeout_value, timeoutLabel(cfg.timeoutMinutes))
        findViewById<MaterialButtonToggleGroup>(R.id.dnd_group).check(dndModes.getValue(cfg.respectDnd))
        otherProfilesSwitch.isChecked = cfg.includeOtherProfiles
        batteryIconSwitch.isChecked = cfg.batteryIcon
        systemAodSwitch.isChecked = cfg.systemAod
        findViewById<MaterialButtonToggleGroup>(R.id.filter_group).check(filterModes.getValue(cfg.filterMode))
        palette.visibility = if (cfg.colourMode == ColourMode.FIXED) View.VISIBLE else View.GONE
        val appVisibility = if (cfg.colourMode == ColourMode.APP) View.VISIBLE else View.GONE
        findViewById<View>(R.id.app_colours).visibility = appVisibility
        findViewById<View>(R.id.cycle_row).visibility = appVisibility
        findViewById<MaterialSwitch>(R.id.cycle_colours).isChecked = cfg.cycleColours
        val preset = (0 until palette.childCount).map { palette.getChildAt(it) as Chip }
            .firstOrNull { it.tag == cfg.fixedColour }
        palette.check((preset ?: customChip).id)
        customChip.chipIconTint = ColorStateList.valueOf(
            if (preset == null) cfg.fixedColour
            else MaterialColors.getColor(customChip, com.google.android.material.R.attr.colorOnSurfaceVariant),
        )
        binding = false
    }

    /** Enables or disables [v] and everything in it; plain text and icons have no disabled look, so they fade. */
    private fun setTreeEnabled(v: View, on: Boolean) {
        v.isEnabled = on
        if (v is ViewGroup) v.children.forEach { setTreeEnabled(it, on) }
        else if (v !is Button && v !is EditText) v.alpha = if (on) 1f else DISABLED_ALPHA
    }

    private fun buildStatusRows() {
        statusRows.removeAllViews()
        readyStatusRows.clear()
        addStatusRow(R.string.status_listener, Status.listenerGranted(this)) {
            open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                ComponentName(this, LightListenerService::class.java).flattenToString(),
            ))
        }
        addStatusRow(R.string.status_accessibility, Status.accessibilityEnabled(this)) {
            open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        addStatusRow(R.string.status_battery, Status.batteryUnrestricted(this)) {
            // The request dialog closes at once when we're already unrestricted, so show App info instead
            val action = if (Status.batteryUnrestricted(this)) Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                else Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
            open(Intent(action, Uri.parse("package:$packageName")))
        }
        val oneUi = OneUi.active(this)
        val samsungMode = if (oneUi) OneUi.aod(this) else null
        val aodEnabled = if (oneUi) samsungMode?.let { it != OneUi.Aod.OFF } else readAodSwitch(this)
        val aodWarning = when (samsungMode) {
            OneUi.Aod.TAP_TO_SHOW -> R.string.status_aod_tap_to_show
            OneUi.Aod.SCHEDULED -> R.string.status_aod_scheduled
            else -> null
        }
        val page = AodSettingsPage.forDevice(oneUi, Build.MANUFACTURER, Build.BRAND, Build.VERSION.SDK_INT)
        addStatusRow(
            R.string.status_aod, aodEnabled, unknownWarning = R.string.status_aod_needed,
            warning = aodWarning, path = page.path,
        ) {
            page.open(this)
        }
        updateStatusSummary()
    }

    private fun updateStatusSummary() {
        val ready = readyStatusRows.size == statusRows.childCount
        for (row in readyStatusRows) row.visibility = if (statusExpanded) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.status_verdict).apply {
            setText(if (ready) R.string.status_ready else R.string.status_attention)
            setTextColor(MaterialColors.getColor(this, if (ready) androidx.appcompat.R.attr.colorPrimary else androidx.appcompat.R.attr.colorError))
        }
        findViewById<ImageView>(R.id.status_arrow).rotation = if (statusExpanded) 180f else 0f
        findViewById<View>(R.id.status_toggle).stateDescription =
            getString(if (statusExpanded) R.string.status_expanded else R.string.status_collapsed)
    }

    /**
     * [unknownWarning] is a red line under the summary while [ok] is unknown; [warning] one whatever [ok] is.
     * [path] gives the manual settings route when the check needs attention.
     */
    private fun addStatusRow(
        title: Int,
        ok: Boolean?,
        unknownWarning: Int? = null,
        warning: Int? = null,
        path: Int? = null,
        onClick: () -> Unit,
    ) {
        val row = layoutInflater.inflate(R.layout.item_status, statusRows, false)
        val ready = ok == true && warning == null
        if (ready) readyStatusRows.add(row)
        row.findViewById<TextView>(R.id.title).setText(title)
        row.findViewById<TextView>(R.id.summary).apply {
            setText(when (ok) {
                true -> R.string.status_ok
                false -> R.string.status_missing
                null -> R.string.status_unknown
            })
            if (!ready && path != null) {
                append("\n")
                append(getText(path))
            }
        }
        (warning ?: unknownWarning?.takeIf { ok == null })?.let {
            row.findViewById<TextView>(R.id.warning).apply {
                setText(it)
                visibility = View.VISIBLE
            }
        }
        row.findViewById<ImageView>(R.id.icon).apply {
            setImageResource(if (ready) R.drawable.ic_status_ok else R.drawable.ic_status_missing)
            imageTintList = ColorStateList.valueOf(
                MaterialColors.getColor(
                    this,
                    if (ready) androidx.appcompat.R.attr.colorPrimary else androidx.appcompat.R.attr.colorError,
                )
            )
        }
        row.setOnClickListener { onClick() }
        statusRows.addView(row)
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            // Fallbacks for settings pages that don't exist on this build
            val fallback = when (intent.action) {
                Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS -> Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
                else -> Settings.ACTION_SETTINGS
            }
            startActivity(Intent(fallback))
        }
    }
}
