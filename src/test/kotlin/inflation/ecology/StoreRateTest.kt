package inflation.ecology

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StoreRateTest {
    private fun band(lean: Float) = Band(1).apply { for (m in forageReturn.indices) forageReturn[m] = if (m == 2) lean else 6f }

    @Test
    fun `laying food by pays in plenty and not in the lean month`() {
        val b = band(lean = 3f)
        assertTrue(storeRate(b, 6f) > 1.5f, "plenty: ${storeRate(b, 6f)}")
        assertTrue(storeRate(b, 3f) < 1f, "lean: ${storeRate(b, 3f)}")
        assertEquals(0f, storeRate(b, 0f))
    }

    @Test
    fun `a band with no month on record yet lays none by on that account`() {
        assertTrue(storeRate(Band(1), 6f) <= 1f)
    }

    @Test
    fun `a worn kit holds back the stores of a band on nets alone, not a planner's`() {
        val b = Band(1)
        for (t in Tool.entries) b.kit[t] = 0f
        b.knows[Tool.PICK] = true
        b.mind = Mind.NETS
        assertTrue(mendsFirst(b))
        b.mind = Mind.PLANS
        assertFalse(mendsFirst(b))
    }
}
