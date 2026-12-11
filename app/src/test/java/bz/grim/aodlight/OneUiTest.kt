package bz.grim.aodlight

import bz.grim.aodlight.platform.OneUi.Aod
import bz.grim.aodlight.platform.aodFrom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OneUiTest {
    @Test fun `unreadable mode is unknown`() = assertNull(aodFrom(null, 1, 0, 0))
    @Test fun `mode 0 is off`() = assertEquals(Aod.OFF, aodFrom(0, 1, 60, 420))
    @Test fun `on without extras shows always`() = assertEquals(Aod.ALWAYS, aodFrom(1, null, null, null))
    @Test fun `on with equal times shows always`() = assertEquals(Aod.ALWAYS, aodFrom(1, 0, 0, 0))
    @Test fun `tap to show`() = assertEquals(Aod.TAP_TO_SHOW, aodFrom(1, 1, 0, 0))
    @Test fun `tap to show wins over a schedule`() = assertEquals(Aod.TAP_TO_SHOW, aodFrom(1, 1, 60, 420))
    @Test fun `different times are a schedule`() = assertEquals(Aod.SCHEDULED, aodFrom(1, 0, 1320, 420))
    @Test fun `one missing time is no schedule`() = assertEquals(Aod.ALWAYS, aodFrom(1, 0, 1320, null))
}
