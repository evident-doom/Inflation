package inflation.ecology

import inflation.enumFloats
import inflation.weeksIn
import inflation.world.Date
import inflation.world.Place
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StoreRateTest {
    private fun band(lean: Float) = Band(1).apply { for (m in forageReturn.indices) forageReturn[m] = if (m == 2) lean else 6f }

    @Test
    fun `laying food by pays in plenty and not in the lean month`() {
        val b = band(lean = 3f)
        assertTrue(storeRate(b, 6f, 0.9f) > 1.5f, "plenty: ${storeRate(b, 6f, 0.9f)}")
        assertTrue(storeRate(b, 3f, 0.9f) < 1f, "lean: ${storeRate(b, 3f, 0.9f)}")
        assertEquals(0f, storeRate(b, 0f, 0.9f))
    }

    @Test
    fun `a band with no month on record yet lays none by on that account`() {
        assertTrue(storeRate(Band(1), 6f, 0.9f) <= 1f)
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

    @Test
    fun `what a band lays by is to keep till its leanest month`() {
        val b = band(lean = 3f) // (month 2)
        assertEquals(0f, weeksToLean(b, 2))
        assertEquals(5 * weeksIn(Date.DAYS_PER_MONTH), weeksToLean(b, 9), 1e-3f)
        assertTrue(weeksToLean(b, 3) > weeksToLean(b, 9))
    }

    @Test
    fun `the part of a take laid by is of what keeps best`() {
        val o = Offers(2)
        // (As much food a day of fruit as of mast.)
        o.add(Food.FRUIT, 0, FoodSource.PLAIN, Place(0), 1f, 1f, 1f, 1f, 0.1f, Party.GATHERERS)
        o.add(Food.ROOTS, 0, FoodSource.MAST, Place(0), 1f, 1f, 1f, 1f, 0.1f, Party.GATHERERS)
        o.takeUp()
        val keeps = enumFloats<Store> { if (it == Store.SEED) 1f else 0f }
        assertEquals(1f, o.laidByKeeps(0.5f, keeps), 1e-4f)
        assertEquals(0.5f, o.laidByKeeps(1f, keeps), 1e-4f)
    }
}
