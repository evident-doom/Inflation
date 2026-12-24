package inflation.ecology

import inflation.PlantFood
import inflation.ecology.HexFauna.Grazing
import inflation.world.Place
import inflation.world.get
import inflation.world.set
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Patchy food. A place's standing food (the grass, the browse, the fruit, the mast on the ground, the roots) is not spread
 * evenly: it lies thick in some spots and thin in others, and the animals' intake curves ([cropRate], [rootingMost],
 * [pickMost]) are taken over that spread, not at the place's mean: each patch gives its own rate at its own density, and the
 * place's rate is their average. No patch is "first": the patches are only the distribution the rate is averaged over, and
 * the animals take it as a rate, so any step length gives the same.
 *
 * The spread (the coefficient of variation of the patches' density) is [inflation.Tuning.patchSpread] at rest and grows
 * with how hard the place's food has been taken lately: [HexFauna.patchWorn], the share of the food on the ground the
 * residents took a week, run over [PATCH_TAU_DAYS], so a place eaten down is patchier (the rich spots go first, the rest
 * is thin and far between) and one left alone mends. Spread 0 is an even stand, as the model was.
 */
internal const val PATCH_TAU_DAYS = 90f

/** Days of handling a kg of food picked up off the ground (fruit, mast) takes, an estimate to tune: eating a kg of acorns is some hour or two. */
internal const val PICK_DAYS_PER_KG = 0.05f

/**
 * The mean of [f] over patches of density with mean [m] and spread [c] (the coefficient of variation of a lognormal), by a
 * three-point rule whose points are scaled to keep the mean at [m]. [f] of 0 is 0 for the rates used here.
 */
internal inline fun patchMean(m: Float, c: Float, f: (Float) -> Float): Float {
    if (!(m > 0f)) return 0f
    if (!(c > 0f)) return f(m)
    val e = sqrt(3f * ln(1f + c * c))
    val lo = exp(-e); val hi = exp(e)
    val norm = (lo + 4f + hi) / 6f
    return (f(m * lo / norm) + 4f * f(m / norm) + f(m * hi / norm)) / 6f
}

/**
 * The mean of [f] over the same three patches as [patchMean], where the animals spend their search by density: [f] takes the
 * patch's density and the factor its search is multiplied by ([pick]: the time on a patch goes with density to that power, the
 * total search over the place the same, so 0 gives [patchMean]).
 */
internal inline fun patchMeanSeeking(m: Float, c: Float, pick: Float, f: (Float, Float) -> Float): Float {
    if (!(m > 0f)) return 0f
    if (!(c > 0f) || !(pick > 0f)) return patchMean(m, c) { f(it, 1f) }
    val e = sqrt(3f * ln(1f + c * c))
    val lo = exp(-e); val hi = exp(e)
    val norm = (lo + 4f + hi) / 6f
    val d0 = lo / norm; val d1 = 1f / norm; val d2 = hi / norm
    val w0 = exp(pick * ln(d0)); val w1 = exp(pick * ln(d1)); val w2 = exp(pick * ln(d2))
    val mean = (w0 + 4f * w1 + w2) / 6f
    return (f(m * d0, w0 / mean) + 4f * f(m * d1, w1 / mean) + f(m * d2, w2 / mean)) / 6f
}

/** The spread of the patches of [food] at [p] now: at rest [inflation.Tuning.patchSpread] (the roots' own, [inflation.Tuning.rootsSpread]), more where the residents have taken much of it lately. */
internal fun HexFauna.patchSpread(food: PlantFood, p: Place): Float {
    val rest = if (food == PlantFood.ROOTS) tuning.rootsSpread else tuning.patchSpread
    return rest * (1f + tuning.patchWear * patchWorn[food.ordinal][p])
}

/**
 * The most of fruit or mast (or any food picked up where it lies) animals of [s] at [perKm2] a km² pick up in [days], kg per
 * m² of their place, where the standing stock is [stockKgM2] in patches of spread [spread]: each finds it as it searches its
 * ground ([searchM2] a day, as [rootingMost]) and spends [PICK_DAYS_PER_KG] a kg on it, a Holling disc per patch.
 */
internal fun pickMost(s: Species, perKm2: Float, stockKgM2: Float, days: Int, searchM2: Float, spread: Float): Float {
    if (!(perKm2 > 0f) || !(stockKgM2 > 0f)) return 0f
    val a = searchM2 * sqrt(sqrt((s.massKg / ROOTING_MASS_KG).let { it * it * it }))
    return patchMean(stockKgM2, spread) { r -> perKm2 * 1e-6f * days * a * r / (1f + a * PICK_DAYS_PER_KG * r) }
}

/** After a week's feeding at [p]: how hard each food was taken (what the residents ate over what they ate and left), into [HexFauna.patchWorn]. */
internal fun HexFauna.wearPatches(p: Place, z: Grazing) {
    val k = 1f - exp(-days / PATCH_TAU_DAYS)
    fun wear(food: PlantFood, eaten: Float, left: Float) {
        val all = eaten + max0(left)
        val u = if (all > 1e-9f) (eaten / all).coerceIn(0f, 1f) else 0f
        val w = patchWorn[food.ordinal]; w[p] += (u - w[p]) * k
    }
    wear(PlantFood.GRASS, z.eatG, spareGrass[p]); wear(PlantFood.BROWSE, z.eatB, spareBrowse[p]); wear(PlantFood.FRUIT, z.eatF, spareFruit[p])
    wear(PlantFood.MAST, z.eatM, spareMast[p]); wear(PlantFood.ROOTS, z.eatR, spareRoots[p])
    wear(PlantFood.SEED, z.eatS, spareSeed[p])
}

private fun max0(x: Float) = if (x > 0f) x else 0f
