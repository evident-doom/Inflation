package inflation

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Makes straight distance the awkward choice (consolidation review, item 6; Olli, 5 Dec 2026). Where people and animals go is
 * reckoned by the going ([inflation.ecology.findWay], [inflation.ecology.reachOf], [inflation.ecology.goingKm]); a distance as
 * the crow flies ([inflation.world.HexMap.crowFliesKm]), or one made by hand from hexes' centres ([inflation.world.HexMap.centreKm]),
 * is easy to reach for and wrong wherever the ground is in the way. This counts both in the model, file by file, and fails
 * when a count moves: a new use is listed here with why it may stay (a search's bound, a direction, a grid key, what flies
 * or blows, a report), or goes by the going instead; a use removed lowers its count, so the counts only ever fall. Reports
 * and pictures (tools, ui, ecology/trace) and the map's own geometry are not counted. Comment lines are not counted.
 */
class CrowFliesTest {
    private val root = File("src/main/kotlin/inflation")
    private val skipped = listOf("tools/", "ui/", "ecology/trace/", "world/HexMap.kt")

    private fun counts(call: String): Map<String, Int> {
        val out = sortedMapOf<String, Int>()
        for (f in root.walkTopDown().filter { it.isFile && it.extension == "kt" }) {
            val rel = f.relativeTo(root).invariantSeparatorsPath
            if (skipped.any { rel.startsWith(it) }) continue
            val n = f.readLines().filter { l -> l.trim().let { !it.startsWith("//") && !it.startsWith("*") && !it.startsWith("/*") } }
                .sumOf { l -> Regex("""\b${Regex.escape(call)}\(""").findAll(l).count() }
            if (n > 0) out[rel] = n
        }
        return out
    }

    private fun check(call: String, listed: Map<String, Pair<Int, String>>) {
        val found = counts(call)
        val wrong = (found.keys + listed.keys).sorted().filter { found[it] != listed[it]?.first }.map { f ->
            val n = found[f] ?: 0; val l = listed[f]?.first ?: 0
            if (n > l) "$f: $call found $n, listed $l. Go by the going ([findWay], [reachOf], [goingKm]), or list the use with why straight distance is right there."
            else "$f: $call found $n, listed $l: lower the count to $n."
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    @Test
    fun `straight distances are listed`() = check("crowFliesKm", CROW_FLIES)

    @Test
    fun `distances made from hexes' centres are listed`() = check("centreKm", CENTRES)

    companion object {
        /** The uses of [inflation.world.HexMap.crowFliesKm] in the model, as of 2026-12-05. "Item 6": steers where it should go by the going. */
        val CROW_FLIES: Map<String, Pair<Int, String>> = mapOf(
            "ecology/Boats.kt" to (2 to "a river step's cost in the boats' search: the length of the step between neighbouring hexes"),
            "ecology/CultureRegions.kt" to (1 to "item 6: culture regions join bands within GATHER_KM straight"),
            "ecology/GroupFood.kt" to (2 to "which hunting parties go to the finer pass, by how far their way and ground spread: a bound on the work, not a going"),
            "ecology/HexCulture.kt" to (2 to "a famous home known beyond HOMES_KM as far as its fame carries, which is not walked (homeKm); item 6: homes apart for burial (homesApart)"),
            "ecology/HexGroups.kt" to (2 to "a sea crossing's length beyond the coast, found ring by ring; whether an appointment lies within a hex"),
            "ecology/HexHurricane.kt" to (1 to "a storm's nearest hex: weather, not a going"),
            "ecology/HexLifeAndDeath.kt" to (1 to "census: how far a band's salt lies"),
            "ecology/HexRoutes.kt" to (2 to "item 6: routes told within ROUTE_TOLD_KM straight; the routes' legs, for the summary"),
            "ecology/HexWater.kt" to (2 to "seabirds forage and resettle over the sea: they fly"),
            "ecology/Movement.kt" to (1 to "the bound of a way's search (wayReach)"),
            "ecology/PeopleRaids.kt" to (1 to "item 6: of bands as wary, the nearer home first"),
            "ecology/PeopleSpread.kt" to (1 to "item 6: a beaten band scatters farthest from the raiders (scatterBeaten)"),
            "ecology/PlanScore.kt" to (1 to "whether a hex is the next one, within a hex's width"),
            "ecology/Reach.kt" to (2 to "beyond the going's search, the straight km as the least it can be (goalKm); item 6: the salt a band knows (saltKnown)"),
            "ecology/Rites.kt" to (1 to "whether a band has come to its omen's place, within roundArrivedKm"),
            "ecology/TradeAsking.kt" to (1 to "item 6: bands to ask for goods within ASK_REACH_KM straight"),
            "ecology/TradeLabour.kt" to (1 to "item 6: bands to work for within CONTACT_KM straight"),
            "ecology/TradeWorth.kt" to (2 to "the least a source's going can be, to skip searching the ground for one that cannot win; the nearest source any band could know"),
            "world/HexFires.kt" to (1 to "fire spreads through the air"),
        )

        /** The uses of [inflation.world.HexMap.centreKm] in the model, as of 2026-12-05: a position, a direction or a grid key, unless marked item 6. */
        val CENTRES: Map<String, Pair<Int, String>> = mapOf(
            "ecology/Bands.kt" to (2 to "sources spaced in blocks of SOURCE_KM: a grid key"),
            "ecology/CultureMeetings.kt" to (1 to "a told home blurred over a disc of its doubt (blurred)"),
            "ecology/GroupFood.kt" to (1 to "parties grouped in squares for the cores: a grid key"),
            "ecology/HexBearings.kt" to (1 to "the kinds' sense of the land works in the plane (bearings)"),
            "ecology/HexGeography.kt" to (2 to "whether a hex lies between land masses: directions"),
            "ecology/HexGroups.kt" to (1 to "a founding band's lineage seeded from where it starts"),
            "ecology/HexHurricane.kt" to (1 to "a storm's position, described"),
            "ecology/HexLifeAndDeath.kt" to (3 to "item 6: a new band's season places inherited within SEASON_RANGE_KM straight (inheritSeasons)"),
            "ecology/HexRoutes.kt" to (1 to "the span of the largest net of routes, for the summary"),
            "ecology/HexSmallLife.kt" to (3 to "vultures spaced in blocks and ranging VULTURE_RANGE_KM: they fly"),
            "ecology/HexWater.kt" to (3 to "the wind's fetch from the land about; seabird colonies spaced in blocks"),
            "ecology/ResidentMoving.kt" to (2 to "the direction of the residents' flows, for the census"),
            "world/HexFires.kt" to (2 to "fire spreads downwind: directions"),
        )
    }
}
