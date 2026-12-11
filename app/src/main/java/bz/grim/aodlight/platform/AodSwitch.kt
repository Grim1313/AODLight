package bz.grim.aodlight.platform

import android.content.Context
import android.os.Build
import android.provider.Settings

internal enum class AodSwitch(val key: String) {
    ANDROID("doze_always_on"),
    OPLUS("Setting_AodSwitchEnable"),
    XIAOMI("aod_mode"),
    VIVO("screen_off_remind");

    fun read(context: Context): String? = try {
        if (this == VIVO) Settings.System.getString(context.contentResolver, key)
        else Settings.Secure.getString(context.contentResolver, key)
    } catch (_: SecurityException) {
        null
    }
}

/** One UI has a separate reader that also distinguishes scheduled and tap-to-show modes. */
internal fun readAodSwitch(context: Context): Boolean? =
    readAodSwitch(Build.MANUFACTURER, Build.BRAND) { it.read(context) }

internal fun vendorAodSwitch(manufacturer: String, brand: String): AodSwitch? {
    fun vendor(name: String): AodSwitch? = when (name.lowercase()) {
        "oneplus", "oppo", "oplus", "realme" -> AodSwitch.OPLUS
        "xiaomi", "redmi", "poco" -> AodSwitch.XIAOMI
        "vivo", "iqoo" -> AodSwitch.VIVO
        else -> null
    }
    return vendor(brand) ?: vendor(manufacturer)
}

internal fun readAodSwitch(manufacturer: String, brand: String, read: (AodSwitch) -> String?): Boolean? {
    fun enabled(setting: AodSwitch): Boolean? = when (read(setting)) {
        "1" -> true
        "0" -> false
        else -> null
    }
    val preferred = vendorAodSwitch(manufacturer, brand)
    return preferred?.let(::enabled) ?: enabled(AodSwitch.ANDROID)
}
