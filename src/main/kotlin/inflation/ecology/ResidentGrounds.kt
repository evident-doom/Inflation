package inflation.ecology

import inflation.Par
import inflation.world.Place
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

// The residents' grounds within a place: the dry slopes and the wet ground (seeps and the wet valley floor), the share of
// its grazing each plant-eater spends on each, and what it finds and meets there.

/**
 * Once a step, as the residents graze: each plant-eating kind's share of its grazing at each place on the wet ground
 * ([HexFauna.wetGrazed], [inflation.world.HexPlants.wetGround]) against the dry. Each ground is worth to it what its forage
 * there would meet of its need where it stands in plenty (the ground's greenness, [inflation.world.HexPlants.nourishmentAt],
 * as it picks it over, [Species.selected], and fills its gut, [gutFill]), times the share of it that would live a year
 * through the ground's sickness ([wetSickness]'s flukes and foot rot on the sodden ground) and floods ([calamities]); it
 * grazes each by its share of the place, times its worth against the better one's to the power [GROUND_CHOICE]. No sense
 * of its ground (no habitat label): a kind that bears the damp goes where the turf is green; one that sickens on it keeps
 * to the dry slopes while they are green, and wanders down when they brown, and pays for it. Where both are worth the same,
 * by their shares of the place, as before.
 */
internal fun HexFauna.chooseGrounds() {
    val pl = land.plants; val gutQ = inflation.Tuning.config.gutQRef
    for (k in kindIds) {
        val s = kinds[k]; val v = wetGrazed[k.i]
        if (s.carnivore || s.diet.grass + s.diet.browse <= 0f) { for (p in land.places) v[p.i] = pl.wetGround(p); continue }
        val bear = (1f - s.dampTolerance).coerceIn(0f, 1f); val waterBound = s.maxWaterKm.isFinite(); val f = fed[k]
        Par.forEachPlace("residents: grounds", n) { p ->
            val w = pl.wetGround(p)
            if (!(w > 0f && w < 1f)) { v[p.i] = w.coerceIn(0f, 1f); return@forEachPlace }
            fun met(g: Float): Float { val q = s.selected(pl.nourishmentAt(p, g)); return min(1f, gutFill(s, q) * q / gutQ) }
            // (Deaths a year on each ground: the sickness as wet as that ground is, the flood's step's toll over the year's steps.)
            val sick = HexFauna.WET_SICK * bear * (1f + HexFauna.MALNOURISHED * (1f - f[p.i]).coerceIn(0f, 1f))
            val flood = if (waterBound || land.hydro.flood[p.i] <= HexFauna.FLOOD_DROWN_M) 0f else HexFauna.FLOOD_ADULT / years
            val worthDry = met(pl.greenDryGround(p)) * exp(-(sick * dampOn(p, w, false) + flood * floodOn(p, w, false)))
            val worthWet = met(pl.greenWetGround(p)) * exp(-(sick * dampOn(p, w, true) + flood * floodOn(p, w, true)))
            val best = max(worthDry, worthWet)
            if (!(best > 0f)) { v[p.i] = w; return@forEachPlace }
            val a = (1f - w) * (worthDry / best).pow(GROUND_CHOICE); val b = w * (worthWet / best).pow(GROUND_CHOICE)
            v[p.i] = if (a + b > 0f) b / (a + b) else w
        }
    }
}

/**
 * [chooseGrounds]: how much more a plant-eater grazes the better of a place's grounds than its share of the place, by
 * how much better it is: at 10, a ground worth a tenth less is grazed some 2.9 times less a km². An estimate: they graze
 * where they fill their bellies and live, but not to the last bite (and the grass, one pool to the place, is not eaten out
 * ground by ground).
 */
internal const val GROUND_CHOICE = 10f

/** Kind [s]'s share of its grazing at place [p] on the wet ground ([HexFauna.wetGrazed]); the wet ground's share of the place for a kind that has none. */
internal fun HexFauna.wetShareOf(s: Species, p: Place): Float {
    val k = slots[s.index]; val w = land.plants.wetGround(p)
    if (k < 0) return w
    val v = wetGrazed[k][p.i]; return if (v.isNaN()) w else v
}

/**
 * How green the sward kind [s] grazes at place [p] is: the place's ([inflation.world.HexPlants.green]), shifted as far as
 * it keeps to the wet ground ([wetShareOf]) more or less than its share of the place.
 */
fun HexFauna.greenFor(s: Species, p: Place): Float {
    val pl = land.plants; val w = pl.wetGround(p); val v = wetShareOf(s, p)
    if (v == w) return pl.green[p.i]
    return (pl.green[p.i] + (v - w) * (pl.greenWetGround(p) - pl.greenDryGround(p))).coerceIn(0f, 1f)
}

/** What a kg of the forage kind [s] grazes at place [p] nourishes it, against fresh growth ([greenFor], [inflation.world.HexPlants.nourishmentAt]). */
fun HexFauna.forageQuality(s: Species, p: Place) = land.plants.nourishmentAt(p, greenFor(s, p))

/** How damp the ground kind [s] grazes at place [p] has been ([HexFauna.damp] on its grounds, [dampOn]), for [wetSickness]. */
internal fun HexFauna.dampFor(s: Species, p: Place): Float {
    val w = land.plants.wetGround(p); val v = wetShareOf(s, p)
    return v * dampOn(p, w, true) + (1f - v) * dampOn(p, w, false)
}

/**
 * The share of place [p]'s [wet] (or else dry) ground that has been sodden ([HexFauna.damp]), its wet ground [w] of the
 * place: the sodden ground lies on the wet ground first, the rest (marsh and bog beyond the valley floors) on the dry.
 */
private fun HexFauna.dampOn(p: Place, w: Float, wet: Boolean): Float {
    val d = damp[p.i]; if (!(d > 0f)) return 0f
    return if (wet) min(d, w) / w else if (w < 1f) (max(0f, d - w) / (1f - w)).coerceIn(0f, 1f) else 0f
}

/** The share of the ground kind [s] grazes at place [p] that is floodplain ([floodOn]), for [calamities]. */
internal fun HexFauna.floodplainFor(s: Species, p: Place): Float {
    val w = land.plants.wetGround(p); val v = wetShareOf(s, p)
    return v * floodOn(p, w, true) + (1f - v) * floodOn(p, w, false)
}

/** The share of place [p]'s [wet] (or else dry) ground, its wet ground [w] of the place, that is floodplain: all its wet valley floor, and the rest of the floodplain on the dry. */
private fun HexFauna.floodOn(p: Place, w: Float, wet: Boolean): Float {
    val fp = land.floodShare[p.i]; val floor = min(fp, land.hydro.wetFloor(p))
    return if (wet) floor / w else if (w < 1f) ((fp - floor) / (1f - w)).coerceIn(0f, 1f) else 0f
}
