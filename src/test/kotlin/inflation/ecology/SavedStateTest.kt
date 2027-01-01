package inflation.ecology

import inflation.store.fields
import inflation.world.World
import inflation.world.WorldConfig
import java.util.IdentityHashMap
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * What a save holds should change as the model runs: an array a year of running leaves as it was is most
 * likely worked out from the world (a slope, a normal, a river's course), and saving it would carry an
 * old version of it over a fix into a run carried on from a save. Such fields are @Transient; the ones
 * here only happen not to change on this small world in its first year.
 */
class SavedStateTest {
    private val cfg = WorldConfig(seed = 3, widthKm = 300, heightKm = 300, erosionSteps = 10, plates = 6, oceanMarginKm = 40.0)

    private fun hashes(roots: List<Pair<String, Any>>): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        val seen = IdentityHashMap<Any, Boolean>()
        fun walk(path: String, o: Any?) {
            if (o == null) return
            when (o) {
                is FloatArray -> { out[path] = o.contentHashCode(); return }
                is IntArray -> { out[path] = o.contentHashCode(); return }
                is DoubleArray -> { out[path] = o.contentHashCode(); return }
                is BooleanArray -> { out[path] = o.contentHashCode(); return }
                is ByteArray -> { out[path] = o.contentHashCode(); return }
                is LongArray -> { out[path] = o.contentHashCode(); return }
                is ShortArray -> { out[path] = o.contentHashCode(); return }
                is Array<*> -> { if (o.all { it is FloatArray || it is IntArray || it is DoubleArray || it is BooleanArray }) out[path] = o.contentDeepHashCode(); return }
            }
            val c = o.javaClass
            if (!HexSnapshot.saved(c) || c.isEnum) return
            if (seen.put(o, true) != null) return
            for (f in fields(c)) walk("$path.${f.name}", f.get(o))
        }
        for ((n, r) in roots) walk(n, r)
        return out
    }

    private val stillOnThisWorld = setOf(
        "weather.meltwater", "weather.meltSun", "weather.meltShade", "land.hydro.flood", "land.hydro.soak", "land.plants.cured",
        "land.plants.curedShade", "land.plants.ash", "land.fire.burning", "land.fire.burnt", "fauna.huntedByResidents", "fauna.small.locusts",
        "fauna.small.returning", "fauna.small.waiting", "fauna.small.away", "fauna.small.leaving", "fauna.small.newborn", "fauna.water.run", "fauna.water.penned",
        "fauna.water.runStock", "fauna.water.runWaiting", "fauna.water.runningAt", "fauna.food.cereal", "fauna.food.domestic", "fauna.food.field",
        "fauna.food.ripenedNow", "fauna.food.fieldFateNow", "fauna.food.fieldFateLastYear", "fauna.food.fieldGrain", "fauna.food.fieldDomestic", "fauna.food.fieldPulse", "fauna.food.ripePulse", "fauna.food.fieldHolder", "fauna.food.fieldDays", "fauna.food.fieldStress", "fauna.food.fieldSoil", "fauna.food.fieldWorn", "fauna.food.fieldCover", "fauna.food.cleared", "land.plants.opened", "fauna.food.croppedNow", "fauna.food.wildCover",
        // (A worn route forms from many crossings: on this small world a year may or may not see the first one, or a way along it.)
        "groups.routes.legWear", "groups.routes.onRoute", "groups.routes.way",
        // (Carrion the residents found as it lay is held only over steps of several ticks; the test steps weekly.)
        "fauna.small.residentCarrion",
        // (Plagues break out only where a kind is crowded past its usual numbers many times over ([outbreakDeaths]):
        // on this small world a year may see none.)
        "fauna.outbreak",
        // (Grave goods need a death in a band that owns ornaments: on this small world a year may or may not see one.)
        "land.graveGoods",
        // (Burials need a death in a band that keeps the burial tradition: on this small world a year may or may not see one.)
        "land.burials",
        // (A place grows holy only by a burial there or a rite held: on this small world a year may see neither.)
        "land.sanctity",
        // (Snow iced over by rain on it: the small test world may see no rain on lying snow in its year.)
        "land.drink.iced",
        // (Snow lies on this world's hills only some winter weeks, and the walk to water and residents' days without it
        // change only in a dry spell: the year may begin and end in April with no snow, the same water and none gone dry.)
        "weather.snowpack", "weather.snowSun", "weather.snowShade", "land.drink.snowWater", "land.drink.waterKm", "fauna.dry",
        // (Soil fertility moves only with ash from a fire or the wash off bare slopes: grazed at their settled numbers from
        // the start, this world's plants may give neither in its first year.)
        "land.plants.fertility",
        // (Tree seed is capped at what 5 kg/m² of trees give: where every wooded place is wooded past that, a year leaves it as it was.)
        "land.plants.treeSeed",
        // (Fires people have set wait here only from the end of one step to the plants phase of the next: at the year's edges nothing may be waiting.)
        "land.fire.lit",
        // (Grass seed ripens in early summer and is shed over the weeks after: a year from April to April may begin and end
        // with none lying, once the woods' dead herbs fall and rot under the crowns ([inflation.Tuning.shadeLitter]).)
        "fauna.food.seeds",
        // (Mast falls in the autumn and the boar, bears and deer eat it out over the winter: a year from April to April may
        // begin and end with none lying, as once the plagues of crowding broke out half as readily among the fed, bal9_1204.)
        "fauna.food.mast",
        // (The mast hangs from midsummer and falls in the autumn, all of it by the year's end: a year from April to April begins
        // and ends with none on the trees.)
        "fauna.food.mastHanging",
        // (The summer's warmth is summed over the summer and closed at the year's end; the mast follows two whole summers, so in
        // a first year from April to April the sums begin and end at none and the crops by the weather stay as they began.)
        "fauna.food.summerSum", "fauna.food.summerDays", "fauna.food.summerPrev", "fauna.food.mastWeather",
        // (Fruit ripens in late summer and falls within 30 days; the residents, rodents and songbirds eat what lies: a year from April
        // to April may begin and end with none lying, as the mast does.)
        "fauna.food.fruit",
        // (Seed shed onto the ground in summer sprouts with the autumn rains and is eaten: a year from April to April may begin
        // and end with none lying, as the seed on the stalk.)
        "fauna.food.fallenSeed",
        // (The wild stands' grain ripened and shed this year is counted from midwinter and read at its end: a year from April
        // to April on a world with few wild cereals may begin and end with the same, or none.)
        "fauna.food.wildRipeNow", "fauna.food.wildShedNow",
    )

    @Test
    fun `what is saved changes as the model runs`() {
        val sim = HexSim(World.generate(cfg)).withPeople()
        val before = hashes(HexSnapshot.roots(sim))
        repeat(52) { sim.step() }
        val after = hashes(HexSnapshot.roots(sim))
        val still = before.filter { (k, v) -> after[k] == v && k !in stillOnThisWorld }.keys
        assertTrue(still.isEmpty(), "saved, but a year leaves them as they were (worked out from the world? then @Transient): $still")
    }
}
