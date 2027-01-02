package inflation

import inflation.world.Hex
import inflation.world.Place
import inflation.world.get
import inflation.world.set

import inflation.ecology.DeathCause
import inflation.ecology.trace.HuntStep
import inflation.ecology.trace.Met
import inflation.ecology.trace.Tally
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Keeps dynamic-style code from coming back (see review/2026-10-20-keeping-string-keys-out.md and
 * review/2026-10-20-dynamic-style.md): a map keyed by text, a key matched by its text, a `!!`, a cast, an `Any` or
 * a reflective call is a place where the compiler cannot tell a right use from a wrong one. The ones there are on
 * purpose are counted here per file with why; a new one fails until it is typed or listed.
 * (Comment lines and imports are not counted.) Places go as `Place`, hexes as `Hex`, resident kinds as `FaunaKind`: a parameter named `p` or `q` that is a plain `Int` fails here too.
 */
class StringKeysTest {
    private val root = File("src/main/kotlin/inflation")

    private fun code(f: File) = f.readLines().filterNot { l -> l.trim().let { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") || it.startsWith("import ") } }.joinToString("\n")

    /** Count of [pattern] in the code of each file under [dirs] (paths relative to [root]). */
    private fun counts(pattern: Regex, vararg dirs: String): Map<String, Int> =
        dirs.flatMap { d -> File(root, d).walkTopDown().filter { it.isFile && it.extension == "kt" }.toList() }.distinct()
            .associate { f -> f.relativeTo(root).invariantSeparatorsPath to pattern.findAll(code(f)).count() }.filterValues { it > 0 }

    private fun check(pattern: String, allowed: Map<String, Pair<Int, String>>, what: String, hint: String, vararg dirs: String) {
        val found = counts(Regex(pattern), *dirs)
        val wrong = (found.keys + allowed.keys).filter { (found[it] ?: 0) != (allowed[it]?.first ?: 0) }.sorted()
        assertTrue(wrong.isEmpty(), "$what: count changed in " + wrong.joinToString { "$it (found ${found[it] ?: 0}, listed ${allowed[it]?.first ?: 0})" } +
            ". $hint, or list it here with why it must stay.")
    }

    @Test
    fun `no new maps keyed by text`() = check("""(?:Map|SkipListMap|HashMap|TreeMap)<String,""", mapOf(
        "Books.kt" to (7 to "flow names, matter by stock name and part: printed by the books, never read back by key"),
        "store/ObjectStore.kt" to (2 to "field names of saved objects, from reflection"),
        "ui/ViewLayers.kt" to (5 to "the viewer's layer names, shown as text"),
        "tools/fauna/Tallies.kt" to (4 to "causes and readers' sums by the text after the kind, for printing"),
        "tools/HexBandLuck.kt" to (1 to "people's deaths by cause, for printing"),
        "ecology/HexWater.kt" to (2 to "fish flows by name, printed and put in the history whole"),
        "ecology/Catalogue.kt" to (1 to "settled densities by kind name, read from a properties file"),
        "ecology/Band.kt" to (1 to "Band fields by name, checked by BandCarryTest"),
        "ecology/BandCarry.kt" to (2 to "Band fields by name, checked by BandCarryTest"),
        "ecology/Contracts.kt" to (4 to "Herd and Dogs fields by name, checked by BandCarryTest"),
        "Profile.kt" to (5 to "phase timings by phase name, time by part and kind, and the slowest jobs by what they were"),
        "tools/ProfileReport.kt" to (16 to "a recording's phases, loops, labels, frames, the lines the samples fell on by label, waits, time by part and kind, and slowest jobs by name, for printing; labels by class and method name, read from the @Part annotations"),
        "ecology/trace/HexHistory.kt" to (5 to "history series: the CSV columns are text"),
        "tools/StepSplit.kt" to (8 to "history series by name and the arms by label, as HexHistory keys them: printed, never read back"),
        "run/TestWorlds.kt" to (1 to "runs by test-world name, user input"),
        "run/Nominal.kt" to (1 to "history series grouped by kind name, as the CSV columns name them"),
        "learning/Critic.kt" to (2 to "each kind's return scale by kind name, saved with the net"),
        "learning/EcoCheck.kt" to (1 to "test runs by world name, user input"),
        "learning/HexPpo.kt" to (1 to "non-finite net outputs by kind and what, for the round log"),
    ), "maps keyed by String", "Type the new key (an enum, Species, TallyKey...)", ".")

    @Test
    fun `the model matches no keys by their text`() = check("""\.(?:startsWith|endsWith|substringAfter|substringBefore|removePrefix|removeSuffix)\(""", mapOf(
        "ecology/trace/HexHistory.kt" to (20 to "history series by prefix: the CSV columns are text (reports only)"),
        "ecology/trace/WeekStats.kt" to (8 to "the Tally builders' own parsing"),
        "ecology/trace/HuntDiag.kt" to (2 to "the hunt steps' own prefix"),
        "ecology/HexSnapshot.kt" to (3 to "class names when saving; the nanWatch diagnostic walks only the model's own classes"),
        "ecology/HexGeography.kt" to (1 to "a name for a landmark"),
        "world/FreeAir.kt" to (1 to "comment lines of a data file"),
        "world/WorldCaches.kt" to (6 to "class and file names for the world key"),
    ), "matching by text in ecology/ and world/", "Type the key", "ecology", "world")

    @Test
    fun `no new non-null assertions`() = check("""!!""", mapOf(
        "Profile.kt" to (1 to "the jar's own profile.jfc resource, which ships with the code"),
        "ecology/ResidentFeeding.kt" to (4 to "audit books set when the audit is on and tested just before"),
        "ecology/HexGeography.kt" to (1 to "the cover of a core, set while building"),
        "ecology/HexGroups.kt" to (3 to "the path and time of a group that chose to move"),
        "ecology/HexSmallLife.kt" to (1 to "the months a bird is present: set for the kinds that follow insects"),
        "learning/PpoTrainer.kt" to (1 to "a player is made for every world before the round"),
        "run/Nominal.kt" to (3 to "the kind or way of a series key already tested as that sort of key"),
        "tools/HexChoiceEffect.kt" to (1 to "a map entry tested just before"),
        "tools/fauna/CensusBands.kt" to (3 to "the band of a people group in a report"),
        "tools/fauna/Tallies.kt" to (5 to "the band of a people group in a report"),
        "ui/GroupControlWindow.kt" to (1 to "Map.merge of a non-null value"),
        "ui/WrapLayout.kt" to (1 to "Swing's parent chain"),
        "world/FreeAir.kt" to (1 to "a resource that ships in the jar"),
    ), "`!!`", "Make the type say it (a non-null field, a smart cast, a typed accessor)", ".")

    @Test
    fun `no casts in the model`() = check("""\bas\s+[A-Z]""", mapOf(
        "store/ObjectStore.kt" to (10 to "saves are by field name and runtime type: the one reflective store; hash maps and sets written in key order; an older save's shape ([FromOlderSave])"),
        "ui/HexHistoryPanel.kt" to (7 to "Swing's tree and component API"),
        "ui/HexViewer.kt" to (2 to "Swing's caret API"),
        "ui/WorldLock.kt" to (1 to "Swing's Graphics"),
        "world/WorldCaches.kt" to (1 to "the cache reader returns what it is asked for"),
    ), "casts", "Use a typed value or a sealed type", ".")

    @Test
    fun `no new Any`() = check("""(?::\s*Any\??\b|<Any\??>|vararg \w+: Any)""", mapOf(
        "Books.kt" to (4 to "the stock registry takes the tables it sums, of several array types, only for the audit"),
        "ecology/HexSnapshot.kt" to (2 to "the nanWatch diagnostic walks any saved object's fields by reflection"),
        "run/Nominal.kt" to (1 to "walks a part's tables by reflection"),
        "store/ObjectStore.kt" to (20 to "saves are by field name and runtime type; boxed value classes go as the value they wrap; hash map keys ordered as they come; an older save's shape ([FromOlderSave])"),
        "ui/GroupControlWindow.kt" to (1 to "Swing's table model"),
        "ui/PlanPanel.kt" to (1 to "Swing's table model"),
        "ui/HexHistoryPanel.kt" to (1 to "Swing's tree nodes"),
        "world/WorldCaches.kt" to (1 to "the cache reader"),
    ), "`Any`", "Give it a type", ".")

    @Test
    fun `no new reflection`() = check("""java\.lang\.reflect|::class\.java|getDeclaredField|\.declaredFields|Class\.forName|javaClass""", mapOf(
        "ecology/Catalogue.kt" to (1 to "the kinds' list, read from the file's own object"),
        "ecology/HexSnapshot.kt" to (34 to "saves are by field name: the order and roster checks, and the stateHashes/nanWatch diagnostics over the saved fields"),
        "run/Nominal.kt" to (4 to "lists a part's tables for the check"),
        "Profile.kt" to (6 to "profile=jfr registers the model's own event classes and reads the jar's profile.jfc"),
        "tools/ProfileReport.kt" to (4 to "finds the @Part labels by reflection over the program's own classes"),
        "store/ObjectStore.kt" to (56 to "saves are by field name and runtime type; boxed value classes are boxed again by the declared type; a hash map's keys sorted by their runtime class; a renamed field read by its old name ([WasNamed]); an older save's shape filled ([FromOlderSave])"),
        "world/FreeAir.kt" to (1 to "a resource that ships in the jar"),
        "world/WorldCaches.kt" to (2 to "the jar's resources and the cache reader"),
    ), "reflection", "Use a typed interface", ".")

    @Test
    fun `places are passed as Place, not as Int`() = check("""[(, ][pq]: Int\b""", mapOf(
        "ecology/HexFauna.kt" to (1 to "the resident flow tables are Int arrays: a neighbour's index and one way of a flow"),
        "ecology/GroupPlanner.kt" to (1 to "pathTo takes a candidate place from an Int list"),
        "ecology/trace/PlanTrace.kt" to (1 to "where() is a debug text"),
        "ecology/Kills.kt" to (2 to "the places a group swept, kept in an Int array of the week's sweep"),
        "world/Weather.kt" to (2 to "the weather serves the fine grid and the places: one index type would be wrong"),
        "world/HexHydrology.kt" to (2 to "the glacier flow's places in a hex's Int list"),
        "world/HexLand.kt" to (2 to "mean over a place's cells, used by the array initialisers"),
    ), "places as Int parameters", "Take a Place (world/Indices.kt)", "ecology", "world")

    @Test
    fun `hexes are passed as Hex, not as Int`() = check("""[(, ](h|hh|nh|h0|h1|here|home|\w*Hex): Int\b|\b(val|var) (\w*[hH]ex\w*|here|home)(: Int\b| = IntArray\b)""", mapOf(
        "ui/HexHistoryPanel.kt" to (2 to "a chart's width and height, not a hex"),
    ), "hexes as Int", "Take a Hex, or a HexArray for several (world/Indices.kt)", ".")

    @Test
    fun `hexes are made from Ints only where an index is turned into one`() = check("""\bHex\(""", mapOf(
        "world/Indices.kt" to (19 to "the index types themselves: iterators and arrays turn their ints into hexes"),
        "Par.kt" to (1 to "a parallel loop over the hexes turns each index into its hex"),
        "world/HexMap.kt" to (7 to "the map's own layout: a column and row, a point, and the per-hex builders"),
        "ecology/HexCulture.kt" to (1 to "the hexes a band knows are kept as bits"),
        "world/LeastEffort.kt" to (1 to "the least-effort search's heap packs effort and hex into one long"),
        "ecology/HexRoutes.kt" to (1 to "lake shares keyed by lake and hex in one long"),
        "tools/fauna/Tallies.kt" to (1 to "a per-hex table walked by its index"),
        "ui/HexViewer.kt" to (1 to "a layer's per-hex values walked by their index"),
    ), "Hex made from an Int", "Take the Hex from the map (HexMap.all, neighbour, owner, HexWorld.placeHex)", ".")

    /**
     * Slots that stand for named things are read by name, not by number (Olli 2026-12-01: "any arrays indexed by numbers is
     * also a red flag"; review/2026-12-01-numbered-slots.md): an array made at a small literal size, or read at a bare
     * constant, fails here. Key it by an enum over [EnumFloats], or list it with why its slots are numbers on purpose.
     */
    @Test
    fun `no new numbered slots`() = check("""\b(?:Float|Int|Double|Boolean|Long)Array\([2-9]\)|\[[A-Z][A-Z0-9_]*\]""", mapOf(
        "ecology/PlanDays.kt" to (27 to "the planning band's scored items as it had them before #804 (rate, ask and days by item), and KDoc references to constants; restored 2026-12-07; tools in lives 2026-12-26"),
        "ecology/PathWear.kt" to (2 to "a hex's six directions: map geometry stays Int"),
        "ecology/ResidentMoving.kt" to (2 to "a hex's six directions: map geometry stays Int"),
        "ecology/Spread.kt" to (1 to "HexRing's own array: home and the six directions"),
        "ecology/HexCulture.kt" to (1 to "AgeSpans' own array: the second and third spans"),
        "ecology/HexSmallLife.kt" to (1 to "a bird's place in the birds' list, as a kind's position"),
        "ecology/SmallLifeHunters.kt" to (1 to "a bird's place in the birds' list, as a kind's position"),
        "ecology/HexWater.kt" to (3 to "a sea creature's place in its list, as a kind's position; a flow's name in the books"),
        "learning/EcoCheck.kt" to (2 to "an arm of the check, keyed by its name"),
        "ecology/trace/DoomTrace.kt" to (1 to "report only: a running sum and count"),
        "ecology/trace/HexHistory.kt" to (1 to "report only: a running sum and count"),
        "world/Grid.kt" to (1 to "a cell's eight neighbours: grid geometry"),
        "world/Sunlight.kt" to (1 to "the two hemispheres' counts while building the table"),
        "world/Climate.kt" to (2 to "scratch pairs filled by one call: to type when next touched"),
        "world/Weather.kt" to (2 to "scratch pairs filled by one call: to type when next touched"),
        "world/HexHydrology.kt" to (2 to "a soil column's layers, top down"),
        "ecology/Encounter.kt" to (1 to "one per side of the encounter: to type when next touched"),
        "ecology/PeopleSpread.kt" to (2 to "food quartiles: positions, not names"),
    ), "numbered slots", "Key the slots by an enum over EnumFloats (EnumArrays.kt)", "ecology", "world", "learning")

    /**
     * The same slots by stride (review/2027-01-01-code-review.md, finding 1): an index made as a small literal times
     * something (`a[3 * p.i + 1]`), or kinds packed flat by a constant over an enum (`k * HUNT_PATCHES + q.ordinal`),
     * numbers named things as surely as a bare constant does. Keep them in a class that is read by name and enum (as
     * [inflation.ecology.PatchShares] and [inflation.ecology.KindPatches]), or list them here with why.
     */
    @Test
    fun `no new strided slots`() = check("""\[\s*[2-9]\s*\*|\*\s*[A-Z][A-Z0-9_]*\s*\+\s*\w+\.ordinal\b""", mapOf(
        "ecology/HuntPatches.kt" to (2 to "KindPatches' own flat store, read by kind and HuntPatch alone"),
        "ecology/ResidentFeeding.kt" to (4 to "dietMean: each place's three AnimalFood shares, flat: to type when next touched"),
        "ecology/ResidentLives.kt" to (3 to "sickBook: three sums a kind for the outbreak report: to type when next touched"),
        "ecology/ResidentPredation.kt" to (17 to "trace only (trv, seven numbers an offer for the hunt trace) and killsByHunter's grown/young pair: to type when next touched"),
        "learning/Evolution.kt" to (2 to "antithetic pairs of the evolution strategy: positions, not names"),
    ), "strided slots", "Keep the slots in a class read by name or enum (EnumArrays.kt, HuntPatches.kt)", "ecology", "world", "learning")

    /**
     * The calendar is 6-day weeks, 30-day months and 360-day years ([inflation.DAYS_PER_WEEK], [inflation.DAYS_PER_MONTH],
     * [inflation.DAYS_PER_YEAR]; #807): a 365, a 52 or a 7 by or over days in the model is a week or year of the old
     * calendar left behind (review/2027-01-01-code-review.md, finding 3). Reckon from the constants, or list it with why.
     */
    @Test
    fun `no calendar literals`() = check("""(?<![\w.])(?:365|52)(?:\.0+)?[fFL]?(?![\w.])|(?<![\w.])7(?:\.0+)?[fF]?\s*\*\s*\w*[dD]ay|[dD]ays?\w*\s*/\s*7(?:\.0+)?[fF]?(?![\w.])""", mapOf(
        "ecology/HexFauna.kt" to (1 to "USUAL_FOOD_WEEK: a memory of some 52 weeks, 0.87 of a year, as its KDoc says"),
        "world/HexPlants.kt" to (2 to "ash smothering plants by years x 52 weeks: an old-calendar week count, to check (changes output after eruptions)"),
        "world/Weather.kt" to (2 to "the eddies' 7-day decorrelation time: a physical time, not a week"),
    ), "calendar literals", "Reckon from DAYS_PER_WEEK, DAYS_PER_MONTH, DAYS_PER_YEAR (Calendar.kt)", "ecology", "world")

    /**
     * A doc comment followed by another with nothing between them documents nothing: code went in between a KDoc and its
     * declaration, or the KDoc lost its declaration (review/2027-01-01-code-review.md, finding 9: they misled). Counted per
     * file on the whole text, comments included; the ones listed were there on 2027-01-02, to sort when the file is next
     * touched (not world-key classes for this alone: a moved line there rebuilds the cached worlds).
     */
    @Test
    fun `no stacked doc comments`() {
        val stacked = Regex("""\*/[ \t]*\r?\n(?:[ \t]*\r?\n)*[ \t]*/\*\*""")
        val found = root.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .associate { f -> f.relativeTo(root).invariantSeparatorsPath to stacked.findAll(f.readText()).count() }.filterValues { it > 0 }
        val allowed = STACKED_DOCS
        val wrong = (found.keys + allowed.keys).filter { (found[it] ?: 0) != (allowed[it]?.first ?: 0) }.sorted()
        assertTrue(wrong.isEmpty(), "stacked doc comments: count changed in " + wrong.joinToString { "$it (found ${found[it] ?: 0}, listed ${allowed[it]?.first ?: 0})" } +
            ". Put each KDoc right above its own declaration (or lower the count here when you sort one out).")
    }

    @Test
    fun `key labels are each their own`() {
        fun unique(name: String, labels: List<String>) = assertEquals(labels.size, labels.toSet().size, "$name labels repeat: ${labels.groupBy { it }.filterValues { it.size > 1 }.keys}")
        unique("StockName", StockName.entries.map { it.label })
        unique("Config.Key", Config.Key.entries.map { it.key })
        unique("DeathCause", DeathCause.entries.map { it.label })
        unique("Met", Met.entries.map { it.label })
        unique("HuntStep", HuntStep.entries.map { it.label })
        unique("Tally.OfKind", Tally.OfKind.entries.map { it.label })
        unique("Tally.DietPart", Tally.DietPart.entries.map { it.label })
        unique("Tally.Bands", Tally.Bands.entries.map { it.label })
        unique("Tally.Cold", Tally.Cold.entries.map { it.label })
        unique("Tally.Clad", Tally.Clad.entries.map { it.label })
        unique("Tally.TimeTotal", Tally.TimeTotal.entries.map { it.label })
        unique("Tally.HideSource", Tally.HideSource.entries.map { it.label })
        unique("Tally.Squeeze", Tally.Squeeze.entries.map { it.label })
        unique("Tally.Spare", Tally.Spare.entries.map { it.label })
        unique("Tally.HerdKept", Tally.HerdKept.entries.map { it.label })
        unique("Tally.Warmed", Tally.Warmed.entries.map { it.label })
        unique("Tally.Hut", Tally.Hut.entries.map { it.label })
        unique("Tally.FoodTime", Tally.FoodTime.entries.map { it.label })
        unique("Tally.ClothesMade", Tally.ClothesMade.entries.map { it.label })
    }

    private companion object {
        const val STACKED_BEFORE = "there on 2027-01-02: sort when next touched"
        val STACKED_DOCS: Map<String, Pair<Int, String>> = mapOf(
            "Draws.kt" to (1 to STACKED_BEFORE),
            "Tuning.kt" to (3 to STACKED_BEFORE),
            "Units.kt" to (1 to STACKED_BEFORE),
            "ecology/Band.kt" to (3 to STACKED_BEFORE),
            "ecology/Boats.kt" to (1 to STACKED_BEFORE),
            "ecology/Ceremony.kt" to (1 to STACKED_BEFORE),
            "ecology/Contracts.kt" to (1 to STACKED_BEFORE),
            "ecology/CultureMeetings.kt" to (1 to STACKED_BEFORE),
            "ecology/Feeding.kt" to (1 to STACKED_BEFORE),
            "ecology/Foods.kt" to (1 to STACKED_BEFORE),
            "ecology/GroupFood.kt" to (2 to STACKED_BEFORE),
            "ecology/GroupHazards.kt" to (1 to STACKED_BEFORE),
            "ecology/GroupPlanner.kt" to (1 to STACKED_BEFORE),
            "ecology/GroupWorld.kt" to (1 to STACKED_BEFORE),
            "ecology/HexFauna.kt" to (3 to STACKED_BEFORE),
            "ecology/HexFood.kt" to (3 to STACKED_BEFORE),
            "ecology/HexGroups.kt" to (5 to STACKED_BEFORE),
            "ecology/HexLifeAndDeath.kt" to (1 to STACKED_BEFORE),
            "ecology/HexMeetings.kt" to (1 to STACKED_BEFORE),
            "ecology/HexPeople.kt" to (1 to STACKED_BEFORE),
            "ecology/HexWater.kt" to (3 to STACKED_BEFORE),
            "ecology/Lifeways.kt" to (1 to STACKED_BEFORE),
            "ecology/Movement.kt" to (1 to STACKED_BEFORE),
            "ecology/PeopleCrafts.kt" to (2 to STACKED_BEFORE),
            "ecology/PeopleFarming.kt" to (1 to STACKED_BEFORE),
            "ecology/PeopleSpread.kt" to (1 to STACKED_BEFORE),
            "ecology/Standing.kt" to (1 to STACKED_BEFORE),
            "ecology/TradeAsking.kt" to (1 to STACKED_BEFORE),
            "ecology/TradeFavours.kt" to (1 to STACKED_BEFORE),
            "ecology/TradeLabour.kt" to (1 to STACKED_BEFORE),
            "ecology/TradeWorth.kt" to (1 to STACKED_BEFORE),
            "learning/Evolution.kt" to (1 to STACKED_BEFORE),
            "learning/PpoTrainer.kt" to (1 to STACKED_BEFORE),
            "store/ObjectStore.kt" to (1 to STACKED_BEFORE),
            "tools/fauna/Census.kt" to (3 to STACKED_BEFORE),
            "tools/fauna/CensusBands.kt" to (3 to STACKED_BEFORE),
            "tools/fauna/CensusCountry.kt" to (1 to STACKED_BEFORE),
            "tools/fauna/CensusCulture.kt" to (1 to STACKED_BEFORE),
            "tools/fauna/Tallies.kt" to (1 to STACKED_BEFORE),
            "ui/HexViewer.kt" to (2 to STACKED_BEFORE),
            "world/Calendar.kt" to (1 to STACKED_BEFORE),
            "world/HexHydrology.kt" to (1 to STACKED_BEFORE),
            "world/HexLand.kt" to (1 to STACKED_BEFORE),
            "world/Weather.kt" to (1 to STACKED_BEFORE),
        )
    }
}
