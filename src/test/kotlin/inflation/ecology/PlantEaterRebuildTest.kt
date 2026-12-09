package inflation.ecology

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A plant-eater rebuilds the body it burnt once fed meets its hunger line; people and hunters keep to [WELL_FED]. */
class PlantEaterRebuildTest {
    private val grazer = Catalogue.ONAGER
    private val people = Catalogue.HUMAN

    @Test
    fun `a grazer fed above its line rebuilds what it burnt`() {
        val line = Hazards.hungerLine(grazer)
        // (At the rate of the line to fully fed: REBUILD x (fed - line) / (1 - line) days burnt a day.)
        val most = Hazards.starveDays(grazer) * (1f + Hazards.STARVE_SPREAD)
        var spent = 100f * most
        spent = Hazards.spentAfter(grazer, spent, line + 0.2f, 6)
        assertEquals(most - Hazards.REBUILD * 0.2f / (1f - line) * 6f, spent, 1e-3f)
        repeat(200) { spent = Hazards.spentAfter(grazer, spent, 1f, 6) }
        assertEquals(0f, spent, 1e-4f)
    }

    @Test
    fun `a grazer's counter stands no higher than what kills every animal`() {
        val line = Hazards.hungerLine(grazer)
        val most = Hazards.starveDays(grazer) * (1f + Hazards.STARVE_SPREAD)
        assertEquals(most, Hazards.spentAfter(grazer, 3f * most, line - 0.3f, 6), 1e-4f)
    }

    @Test
    fun `a grazer fed under its line burns as before`() {
        val line = Hazards.hungerLine(grazer)
        assertEquals(3f + 0.1f * 6f, Hazards.spentAfter(grazer, 3f, line - 0.1f, 6), 1e-4f)
        assertTrue(Hazards.spentAfter(grazer, 0f, line - 0.1f, 6) > 0f)
    }

    @Test
    fun `people keep the old rebuild from well fed`() {
        assertEquals(5f, Hazards.spentAfter(people, 5f, 0.85f, 6), 1e-4f)
    }
}
