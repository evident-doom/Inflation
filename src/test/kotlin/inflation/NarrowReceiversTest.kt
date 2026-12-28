package inflation

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Keeps the rules from piling onto [inflation.ecology.HexGroups] (review 2026-11-30, finding 4 and A4): an extension on it
 * sees every group, band and field of the run, so nothing says what the rule reads. New code takes the narrowest receiver
 * that has what it reads: a [inflation.ecology.Band], [inflation.ecology.GroupWorld], a place, or plain arguments. This
 * counts the extensions on HexGroups in the model and fails when the count moves: when it goes up, give the new rule a
 * narrower receiver; when it goes down, lower [HEXGROUPS_EXTENSIONS] to match, so the count only ever falls.
 * (Comment lines are not counted.)
 */
class NarrowReceiversTest {
    private val root = File("src/main/kotlin/inflation/ecology")
    private val ext = Regex("""\bfun\s+(<[^>]*>\s+)?HexGroups\.""")

    @Test
    fun `no new rules on HexGroups`() {
        val found = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.sumOf { f ->
            f.readLines().count { l -> l.trim().let { !it.startsWith("//") && !it.startsWith("*") && !it.startsWith("/*") } && ext.containsMatchIn(l) }
        }
        assertTrue(found == HEXGROUPS_EXTENSIONS, "extensions on HexGroups: found $found, listed $HEXGROUPS_EXTENSIONS. " +
            if (found > HEXGROUPS_EXTENSIONS) "Give the new rule the narrowest receiver that has what it reads (Band, GroupWorld, a place)."
            else "Lower HEXGROUPS_EXTENSIONS to $found.")
    }

    companion object {
        /**
         * The extensions on HexGroups as of 2026-12-04: offerFoods split into its parts (offerGame, offerAlongWay,
         * offerPlantsAt, offerWater), which offer foods by [inflation.ecology.offer] and so need what it reads (dialUse); and
         * liveWeek's weekHazards, which reads the band's ways ([inflation.ecology.dialed]) and its beasts of prey. And, from
         * 2026-12-07, the 9 of the planning band's mind, restored as they were before #804 dropped it (PlanDays, PlanLook,
         * ReckonedMove, PlanBands): to be narrowed where they need less. And from 2026-12-28 the 5 of pits and snares at the
         * water, as the weir's are (offerPits offers foods; pitsAt, pitLack, pitAsk and buildPits read the run's structures).
         */
        const val HEXGROUPS_EXTENSIONS = 288
    }
}
