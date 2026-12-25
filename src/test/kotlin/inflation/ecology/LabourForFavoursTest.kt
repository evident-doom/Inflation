package inflation.ecology

import inflation.world.World
import inflation.world.WorldConfig
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Labour for favours ([callInLabour]): a band short of building days calls on a band that owes it; the debtor pledges
 * people, who walk there at their band's cost; at the next call what was built with is paid by the debtor's band, the
 * workers are fed from the creditor's larder (food moved, not made) and the debt shrinks.
 */
class LabourForFavoursTest {
    private val cfg = WorldConfig(seed = 5, widthKm = 300, heightKm = 300, erosionSteps = 10, plates = 6, oceanMarginKm = 40.0)

    @Test
    fun `a debtor sends people to build and is fed and quit of debt for what was built with`() {
        val sim = HexSim(World.generate(cfg)).withPeople()
        sim.step()
        val gs = sim.groups; val w = sim.weather
        val (c, d) = gs.nearBands(w, CONTACT_KM)
        val cb = c.band!!; val db = d.band!!
        // (Only this creditor calls, and no pledges of last week are left to settle.)
        gs.groups.forEachLiveBand { _, b -> b.buildShort = 0f; b.labourFrom.clear(); b.labourUsed = Float.NaN }
        cb.buildShort = 50f
        c.stores[Store.entries.first()] += 1000f
        cb.favours[d.id] = 5f; db.favours[c.id] = -5f
        d.fed = 1f; db.spareDays = 50f
        val walked = db.labourOwed
        gs.callInLabour(w)
        val pledged = cb.labourFrom[d.id]
        assertNotNull(pledged, "the debtor pledged no one")
        assertTrue(pledged > 0f)
        assertTrue(db.labourOwed > walked, "its people walked there for nothing")

        // Built with in full: settled at the next call.
        cb.buildShort = 0f; cb.labourUsed = 1f
        val food = c.larder + d.larder; val dLarder = d.larder; val owes = db.owesTo(c.id); val owed = db.labourOwed
        gs.callInLabour(w)
        assertTrue(cb.labourFrom.isEmpty(), "the pledges were not settled")
        assertEquals(owed + pledged, db.labourOwed, 1e-3f * max(1f, owed + pledged), "the debtor's band pays the days it worked")
        assertTrue(abs(food - (c.larder + d.larder)) <= 1e-3f * max(1f, food), "food made or lost at the work feast: %.3f -> %.3f".format(food, c.larder + d.larder))
        assertTrue(d.larder > dLarder, "the workers were not fed")
        assertTrue(db.owesTo(c.id) < owes, "the debt did not shrink")
    }

    @Test
    fun `a leader of standing calls a debtor from beyond two days' walk, one without does not`() {
        val sim = HexSim(World.generate(cfg)).withPeople()
        sim.step()
        val gs = sim.groups; val w = sim.weather
        val bs = gs.groups.liveBands().filter { it.adults > 0 }.sortedBy { it.id }
        fun hexOf(g: HexGroup) = gs.hw.placeHex[g.place]
        val most = 3f * CONTACT_KM
        val (c, d) = bs.firstNotNullOf { a -> bs.firstOrNull { b -> a !== b && gs.hex.crowFliesKm(hexOf(a), hexOf(b)) > CONTACT_KM &&
            gs.hex.crowFliesKm(hexOf(a), hexOf(b)) <= most && gs.findWay(b, hexOf(b), hexOf(a), w, most) != null }?.let { a to it } }
        val cb = c.band!!; val db = d.band!!
        gs.groups.forEachLiveBand { _, b -> b.buildShort = 0f; b.labourFrom.clear(); b.labourUsed = Float.NaN }
        cb.buildShort = 50f; c.stores[Store.entries.first()] += 1000f
        cb.favours.clear(); cb.favours[d.id] = 5f; db.favours[c.id] = -5f
        d.fed = 1f; db.spareDays = 50f
        cb.lead = 0f
        gs.callInLabour(w)
        assertTrue(cb.labourFrom.isEmpty(), "called from afar without standing")
        cb.lead = 2f * LEAD_REACH
        gs.callInLabour(w)
        assertTrue((cb.labourFrom[d.id] ?: 0f) > 0f, "standing did not reach the debtor")
    }
}
