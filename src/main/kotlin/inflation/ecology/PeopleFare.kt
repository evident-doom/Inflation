package inflation.ecology

import inflation.world.Biome
import inflation.world.Date
import inflation.world.Hex
import inflation.world.Place
import kotlin.math.min

/**
 * How people have fared in each kind of hex: what the people's lore holds of the land, "bands do well in Mediterranean woodland
 * by a river", not of a place, for a daughter band choosing its country ([findHome]). A kind is the hex's country (that of
 * most of its land), whether it has water to live by (a stream or river through it, a lake or the sea), and how closed its
 * canopy is ([FareCanopy]): [hexKinds]. For each kind, the people-years lived in hexes of that kind, their births less their
 * deaths and their deaths of hunger, each fading over [FARE_MEMORY_YEARS] ([fadeFare]).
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

/** Kinds of hex in each country: with or without water, by [FareCanopy]. */
internal val FARE_KINDS_PER_COUNTRY = 2 * FareCanopy.entries.size

/** The number of kinds of hex ([hexKinds]). */
internal val FARE_KINDS = Biome.entries.size * FARE_KINDS_PER_COUNTRY

/** The kind ([hexKinds]) of hex [h]: its country, water and canopy; -1 for a hex with no land. */
private fun HexGroups.kindOf(h: Hex): Int {
    val area = FloatArray(Biome.entries.size)
    var canopy = 0f; var land = 0f; var water = hw.riverKm[h.i] > 0f || hw.coast[h.i]
    for (pi in hw.placesOf(h)) {
        val p = Place(pi); val b = Biome.entries[biomeOfPlace[pi]]
        if (b == Biome.LAKE || b == Biome.SALT_LAKE) { water = true; continue }
        if (b == Biome.OCEAN) continue
        val a = this.land.areaKm2[pi]
        area[b.ordinal] += a; canopy += a * this.land.plants.canopy(p); land += a
    }
    if (land <= 0f) return -1
    var c = 0
    for (i in area.indices) if (area[i] > area[c]) c = i
    return c * FARE_KINDS_PER_COUNTRY + (if (water) FareCanopy.entries.size else 0) + FareCanopy.of(canopy / land).ordinal
}

/** The kind of each hex ([kindOf]), by its index: reckoned once a year, as canopies grow and fall ([HexGroups.hexKind]). */
internal fun HexGroups.hexKinds(): IntArray = hexKind ?: IntArray(hex.size).also { a -> for (h in hex.all) a[h.i] = kindOf(h); hexKind = a }

/** A kind of hex's name: its country, its water and its canopy. */
internal fun fareKindName(k: Int): String {
    val c = Biome.entries[k / FARE_KINDS_PER_COUNTRY]; val r = k % FARE_KINDS_PER_COUNTRY
    val water = if (r >= FareCanopy.entries.size) "water" else "dry"
    return "%s, %s, %s".format(c.name.lowercase().replace('_', ' '), water, FareCanopy.entries[r % FareCanopy.entries.size].label)
}

/** Books band [g]'s step ([Outcome] [o]) to the kind of hex it lives in: its people-years, births less deaths and hunger deaths. */
internal fun HexGroups.bookFare(g: HexGroup, o: Outcome) {
    val k = hexKinds()[hw.placeHex[g.place].i]
    if (k < 0) return
    farePeopleYears[k] += g.size * days.toFloat() / Date.DAYS_PER_YEAR
    fareNet[k] += (o.births - o.deaths).toFloat()
    for (d in o.causes) if (d.cause == DeathCause.HUNGER) fareHungry[k] += d.n.toFloat()
}

/** Once a year: the record fades by a [FARE_MEMORY_YEARS]th, and the kinds are reckoned afresh. */
internal fun HexGroups.fadeFare() {
    val keep = 1f - 1f / FARE_MEMORY_YEARS
    for (k in 0 until FARE_KINDS) { farePeopleYears[k] *= keep; fareNet[k] *= keep; fareHungry[k] *= keep }
    hexKind = null
}

/** People's births less deaths a year, a share of them, in hexes of kind [k] by the record, with [FARE_PRIOR_PEOPLE_YEARS] of holding steady. */
internal fun HexGroups.fareRate(k: Int) = if (k < 0) 0f else fareNet[k] / (farePeopleYears[k] + FARE_PRIOR_PEOPLE_YEARS)

/**
 * Whether a band of hex [from] shuns hex [q] as country to take up by the record of its kind ([fareRate]): where people of that
 * kind of hex grow fewer by more than [FARE_SHUN_MARGIN] a year, past how they grow fewer where it lives.
 */
internal fun HexGroups.fareShuns(from: Hex, q: Hex): Boolean {
    val kinds = hexKinds()
    return fareRate(kinds[q.i]) < min(0f, fareRate(kinds[from.i])) - FARE_SHUN_MARGIN
}

/**
 * How much faster than at home people must grow fewer in a kind of hex for a bud to shun it ([fareShuns]): 2 in 1000 a year,
 * past the weather's swing of a kind's record but well short of the sinks' 5-10 (sink1228). (A choice.)
 */
internal const val FARE_SHUN_MARGIN = 0.002f

/** For the census: the kinds of hex with at least 100 people-years remembered, by how people fared there, worst first. */
internal fun HexGroups.fareLine(): String = (0 until FARE_KINDS).filter { farePeopleYears[it] >= 100f }.sortedBy { fareRate(it) }
    .joinToString("; ") { k -> "%s %+.1f (hunger %.1f, %.0f)".format(fareKindName(k), 1000f * fareRate(k),
        1000f * fareHungry[k] / farePeopleYears[k], farePeopleYears[k]) }
