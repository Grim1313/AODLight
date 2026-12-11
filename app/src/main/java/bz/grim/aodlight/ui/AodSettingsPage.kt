package bz.grim.aodlight.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import bz.grim.aodlight.R
import bz.grim.aodlight.platform.AodSwitch
import bz.grim.aodlight.platform.vendorAodSwitch

internal enum class AodSettingsPage(val path: Int) {
    OPLUS(R.string.aod_path_oplus), SAMSUNG(R.string.aod_path_samsung),
    XIAOMI(R.string.aod_path_xiaomi), VIVO(R.string.aod_path_vivo),
    PIXEL(R.string.aod_path_pixel), PIXEL_LEGACY(R.string.aod_path_pixel_legacy),
    MOTOROLA(R.string.aod_path_motorola), NOTHING(R.string.aod_path_nothing),
    OTHER(R.string.aod_path_generic);

    fun open(activity: Activity) {
        val lockScreen = "android.settings.LOCK_SCREEN_SETTINGS"
        val pages = when (this) {
            OPLUS -> listOf(
                Intent("com.oplus.aod.ACTION_AOD_HOME_ACTIVITY").setPackage("com.oplus.aod"),
                Intent("com.oplus.uxdesign.personal.ACTION_LAUNCH_PERSONAL").setPackage("com.oplus.uxdesign"),
            )
            SAMSUNG -> listOf(Intent("com.samsung.android.app.aodservice.settings.AODSettingsMain")
                .setPackage("com.samsung.android.app.aodservice"))
            XIAOMI -> listOf(Intent().setClassName("com.miui.aod", "com.miui.aod.settings.AODSettingActivity"))
            PIXEL -> listOf(Intent(Settings.ACTION_DISPLAY_SETTINGS))
            PIXEL_LEGACY -> listOf(Intent(lockScreen), Intent(Settings.ACTION_DISPLAY_SETTINGS))
            MOTOROLA, NOTHING -> listOf(Intent(lockScreen))
            VIVO, OTHER -> emptyList()
        }
        for (intent in pages + Intent(Settings.ACTION_SETTINGS)) {
            try {
                activity.startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
                // The destination varies by OS version.
            } catch (_: SecurityException) {
                // Some vendor builds reserve this page for their own Settings app.
            }
        }
        Toast.makeText(activity, path, Toast.LENGTH_LONG).show()
    }

    companion object {
        fun forDevice(oneUi: Boolean, manufacturer: String, brand: String, sdk: Int): AodSettingsPage {
            if (oneUi) return SAMSUNG
            return when (vendorAodSwitch(manufacturer, brand)) {
                AodSwitch.OPLUS -> OPLUS
                AodSwitch.XIAOMI -> XIAOMI
                AodSwitch.VIVO -> VIVO
                else -> {
                    fun matches(name: String) = brand.equals(name, true) || manufacturer.equals(name, true)
                    when {
                        matches("Google") -> if (sdk >= 36) PIXEL else PIXEL_LEGACY
                        matches("motorola") -> MOTOROLA
                        matches("Nothing") || matches("CMF") -> NOTHING
                        else -> OTHER
                    }
                }
            }
        }
    }
}
