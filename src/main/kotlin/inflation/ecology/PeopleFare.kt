package inflation.ecology

import inflation.world.Biome
import inflation.world.Date
import inflation.world.Hex
import inflation.world.HexLand
import inflation.world.HexWorld
import inflation.world.Place
import kotlin.math.min

/**
 * How people have fared in each kind of hex: what the people's lore holds of the land, "bands do well in Mediterranean woodland
 * by a river", not of a place, for a daughter band choosing its country ([findHome]). A kind is the hex's country (that of
 * most of its land), whether it has water to live by (a stream or river through it, a lake or the sea), and how closed its
 * canopy is ([FareCanopy]): [FareKind], [FareLore.kinds]. For each kind, the people-years lived in hexes of that kind, their
 * births less their deaths and their deaths of hunger, each fading over [FARE_MEMORY_YEARS] ([FareLore.fade]). Held by
 * [HexGroups.fare].
 *
 * Why: a bud took the richest empty hex beside its parent's by the food its ground gives ([hexFood]), which counts the game
 * the grass feeds whether or not people can take it; in open country they mostly cannot, so the steppe, open woodland and
 * shrubland looked richer than they fed, and drew buds from the forest to die there (sink1228, 2026-12-28: births short of
 * deaths there by 0.5-1% a year, hunger deaths 4-6 times the forest's, the loss made up by buds and drifting homes). Foragers
 * judge country by how they and theirs fared in it, kept as lore over generations (Kelly 2013; Whallon 2006, from memory);
 * a cue that misleads makes an ecological trap (Schlaepfer et al. 2002). Olli 2026-12-29: generic knowledge of how people
 * fare in kinds of hex, historical, read by the budding.
 */
internal const val FARE_MEMORY_YEARS = 20f

/**
 * The people-years of record a kind of hex is judged as if it held besides its own, at a rate of births less deaths of none:
 * a kind little lived in counts as holding its people steady, so country new to people is still tried. (A choice: a few
 * bands' years.)
 */
internal const val FARE_PRIOR_PEOPLE_YEARS = 300f

/** How closed a hex's canopy is, by its land's mean [inflation.world.HexPlants.canopy]: under 0.25 open, under 0.6 mixed, else closed. */
internal enum class FareCanopy(val label: String, val below: Float) {
    OPEN("open", 0.25f), MIXED("mixed", 0.6f), CLOSED("closed", Float.POSITIVE_INFINITY);
    companion object { fun of(c: Float) = entries.first { c < it.below } }
}

/**
 * A kind of hex for how people fare in it: its country, whether it has water to live by, and how closed its canopy is. An
 * index into [FareLore]'s records, built and read only here, so that no rule reckons with the packing ([NONE] for a hex with
 * no land).
 */
@JvmInline
internal value class FareKind(val i: Int) {
    val none get() = i < 0
    val country get() = Biome.entries[i / PER_COUNTRY]
    val water get() = i % PER_COUNTRY >= FareCanopy.entries.size
    val canopy get() = FareCanopy.entries[i % PER_COUNTRY % FareCanopy.entries.size]
    /** Its name: its country, its water and its canopy. */
    val label get() = "%s, %s, %s".format(country.name.lowercase().replace('_', ' '), if (water) "water" else "dry", canopy.label)

    companion object {
        /** Kinds of hex in each country: with or without water, by [FareCanopy]. */
        private val PER_COUNTRY = 2 * FareCanopy.entries.size
        /** The number of kinds of hex. */
        val COUNT = Biome.entries.size * PER_COUNTRY
        val NONE = FareKind(-1)
        fun of(country: Biome, water: Boolean, canopy: FareCanopy) =
            FareKind(country.ordinal * PER_COUNTRY + (if (water) FareCanopy.entries.size else 0) + canopy.ordinal)
        val all get() = (0 until COUNT).map { FareKind(it) }
    }
}

/** The people's lore of how they fare in each kind of hex ([FareKind]); see the file's head. Saved, but for [fareHungry] and the kinds. */
class FareLore {
    /** People-years lived in hexes of each kind, fading ([fade]). */
    internal val farePeopleYears = FloatArray(FareKind.COUNT)
    /** Births less deaths in hexes of each kind, fading. */
    internal val fareNet = FloatArray(FareKind.COUNT)
    /** Hunger deaths in hexes of each kind, fading: for the census only (not saved). */
    @Transient internal val fareHungry = FloatArray(FareKind.COUNT)
    /** The kind of each hex, by its index ([kinds]); reckoned once a year. Not saved. */
    @Transient private var hexKind: IntArray? = null

    /** The kind of hex [h]: its country (that of most of its land), its water and its canopy; [FareKind.NONE] for a hex with no land. */
    private fun kindOf(hw: HexWorld, land: HexLand, h: Hex): FareKind {
        val area = FloatArray(Biome.entries.size)
        var canopy = 0f; var dry = 0f; var water = hw.riverKm[h.i] > 0f || hw.coast[h.i]
        for (pi in hw.placesOf(h)) {
            val p = Place(pi); val b = Biome.entries[land.country.kind[pi]]
            if (b == Biome.LAKE || b == Biome.SALT_LAKE) { water = true; continue }
            if (b == Biome.OCEAN) continue
            val a = land.areaKm2[pi]
            area[b.ordinal] += a; canopy += a * land.plants.canopy(p); dry += a
        }
        if (dry <= 0f) return FareKind.NONE
        var c = 0
        for (i in area.indices) if (area[i] > area[c]) c = i
        return FareKind.of(Biome.entries[c], water, FareCanopy.of(canopy / dry))
    }

    /** The kind of each hex ([kindOf]), by its index: reckoned once a year, as canopies grow and fall. */
    private fun kinds(hw: HexWorld, land: HexLand): IntArray =
        hexKind ?: IntArray(hw.hex.size).also { a -> for (h in hw.hex.all) a[h.i] = kindOf(hw, land, h).i; hexKind = a }

    /** The kind of hex [h] ([kinds]). */
    internal fun kindAt(hw: HexWorld, land: HexLand, h: Hex) = FareKind(kinds(hw, land)[h.i])

    /** Books a band of [people] living [days] in hex [h] with its step's [Outcome] [o]: its people-years, births less deaths and hunger deaths. */
    internal fun book(hw: HexWorld, land: HexLand, h: Hex, people: Int, days: Int, o: Outcome) {
        val k = kindAt(hw, land, h)
        if (k.none) return
        farePeopleYears[k.i] += people * days.toFloat() / Date.DAYS_PER_YEAR
        fareNet[k.i] += (o.births - o.deaths).toFloat()
        for (d in o.causes) if (d.cause == DeathCause.HUNGER) fareHungry[k.i] += d.n.toFloat()
    }

    /** Once a year: the record fades by a [FARE_MEMORY_YEARS]th, and the kinds are reckoned afresh. */
    internal fun fade() {
        val keep = 1f - 1f / FARE_MEMORY_YEARS
        for (k in 0 until FareKind.COUNT) { farePeopleYears[k] *= keep; fareNet[k] *= keep; fareHungry[k] *= keep }
        hexKind = null
    }

    /** People's births less deaths a year, a share of them, in hexes of kind [k] by the record, with [FARE_PRIOR_PEOPLE_YEARS] of holding steady. */
    internal fun rate(k: FareKind) = if (k.none) 0f else fareNet[k.i] / (farePeopleYears[k.i] + FARE_PRIOR_PEOPLE_YEARS)

    /**
     * Whether a band of hex [from] shuns hex [q] as country to take up by the record of its kind ([rate]): where people of that
     * kind of hex grow fewer by more than [FARE_SHUN_MARGIN] a year, past how they grow fewer where it lives.
     */
    internal fun shuns(hw: HexWorld, land: HexLand, from: Hex, q: Hex): Boolean =
        rate(kindAt(hw, land, q)) < min(0f, rate(kindAt(hw, land, from))) - FARE_SHUN_MARGIN

    /** For the census: the kinds of hex with at least 100 people-years remembered, by how people fared there, worst first. */
    internal fun line(): String = FareKind.all.filter { farePeopleYears[it.i] >= 100f }.sortedBy { rate(it) }
        .joinToString("; ") { k -> "%s %+.1f (hunger %.1f, %.0f)".format(k.label, 1000f * rate(k),
            1000f * fareHungry[k.i] / farePeopleYears[k.i], farePeopleYears[k.i]) }
}

/**
 * How much faster than at home people must grow fewer in a kind of hex for a bud to shun it ([FareLore.shuns]): 2 in 1000 a
 * year, past the weather's swing of a kind's record but well short of the sinks' 5-10 (sink1228). (A choice.)
 */
internal const val FARE_SHUN_MARGIN = 0.002f

