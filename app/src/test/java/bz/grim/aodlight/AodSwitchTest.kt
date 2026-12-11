package bz.grim.aodlight

import bz.grim.aodlight.platform.AodSwitch
import bz.grim.aodlight.platform.readAodSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AodSwitchTest {
    @Test fun `vendor switch wins for both positions even when the stock value disagrees`() {
        val families = mapOf(
            AodSwitch.OPLUS to listOf("OnePlus", "OPPO", "realme", "OPlus"),
            AodSwitch.XIAOMI to listOf("Xiaomi", "Redmi", "POCO"),
            AodSwitch.VIVO to listOf("vivo", "iQOO"),
        )
        for ((setting, brands) in families) for (brand in brands) for (value in listOf("0", "1")) {
            val result = readAodSwitch("unknown", brand) {
                assertEquals(brand, setting, it)
                value
            }
            assertEquals(brand, value == "1", result)
        }
    }

    @Test fun `missing or unrecognised vendor value falls back to the Android switch`() {
        for (value in listOf(null, "", "7")) {
            val reads = mutableListOf<AodSwitch>()
            val result = readAodSwitch("OnePlus", "unknown") {
                reads.add(it)
                if (it == AodSwitch.OPLUS) value else "0"
            }
            assertEquals(false, result)
            assertEquals(listOf(AodSwitch.OPLUS, AodSwitch.ANDROID), reads)
        }
    }

    @Test fun `stock readers only use the Android master switch`() {
        for (brand in listOf("Google", "motorola", "Nothing", "CMF", "other")) {
            for (value in listOf("0", "1", null, "2")) {
                val result = readAodSwitch(brand, brand) {
                    assertEquals(AodSwitch.ANDROID, it)
                    value
                }
                when (value) {
                    "0" -> assertEquals(false, result)
                    "1" -> assertEquals(true, result)
                    else -> assertNull(result)
                }
            }
        }
    }
}
