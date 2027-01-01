package inflation.ecology

import inflation.world.Biome
import inflation.world.StepClock
import inflation.Par
import inflation.world.Place
import inflation.world.perPlace
import inflation.world.get
import inflation.world.set

import inflation.StockName
import inflation.ecology.HexSmallLife.DeadPool
import inflation.Books
import inflation.Stocks
import inflation.KgM2
import inflation.EnumFloats
import inflation.enumTables
import inflation.world.HexDrinkingWater
import inflation.world.HexLand
import inflation.world.LifeForm
import inflation.world.MastTrees
import inflation.world.Weather
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.exp
import inflation.world.Date

/**
 * The plant food that is not simply the standing green: stocks that build up and are eaten down, in
 * kg/m² of each place, as in the 1 km model.
 *
 * - Fruit, berries, seeds and nuts on shrubs and trees: ripen from midsummer to autumn, as many as
 *   the spring's flowers were pollinated for; what is not eaten falls and rots into the litter.
 * - Bulbs and roots that rooting animals and people dig up, from the herbs, slow to replace: none to be had while the
 *   ground is frozen.
 * - Mast: the trees' fruit (acorns, nuts) fallen in autumn, lying on the ground through the winter, picked up, not dug.
 *
 * (The standing dead grass is not one of them: it is the cured grass, grazed as the grass is, see [HexPlants.nourishment].)
 *
 * Each stock comes off the plants that bear it as it grows, and what is not eaten falls into the litter.
 */
class HexFood(private val land: HexLand, private val small: HexSmallLife, @Transient private val clock: StepClock) {
    /** Days the step covers ([StepClock]). */
    private val days get() = clock.days

    /**
     * What a stock of [stock] loses over the step, losing [perTick] of itself a tick ([lossShare] of a tick's days) while
     * [inflow] comes in evenly over the step: as the ticks one after another would have it. At one tick a step, [perTick] of it.
     */
    private fun lostOver(stock: Float, inflow: Float, perTick: Float): Float {
        if (clock.ticks == 1) return stock * perTick
        val n = clock.ticks; val a = perTick.coerceIn(0f, 1f); val keep = (1f - a).pow(n)
        val end = keep * stock + (if (a > 0f) inflow / n * (1f - keep) / a else inflow)
        return max(0f, stock + inflow - end)
    }
    /** The share of its stock a store that loses [days]/[lifeDays] of itself loses in a tick, at most all of it. */
    private fun lossShare(lifeDays: Float) = min(1f, clock.tickDays / lifeDays)
    /** The share lost over the step of a stock losing [perTick] a tick with nothing coming in: [perTick] at one tick a step. */
    private fun overTicks(perTick: Float) = clock.share(perTick)
    val n = land.n
    /** Wild cereals do best on broken hill country: the mean over each place's ground (see [HexLand.overGround]). */
    @Transient private val cerealGround = land.overGround { (0.5f + it).coerceAtMost(1f) }
    val fruit = FloatArray(n)
    /** Ripe grass seed (wild cereals and other grasses), kg/m²: early summer, shed and gone by autumn. People gather it. */
    val seeds = FloatArray(n)
    /**
     * Seed lying on the ground, kg/m²: grass seed shed from the stalk ([seeds]) and grain shed by shattering ears ([grain],
     * [fieldGrain]). It lies through the dry season, eaten by the seed-eaters ([Diet.seed], rodents, ground birds), lost
     * slowly to ants and rot ([SEED_LIE_DAYS]), and sprouts as the soil turns wet ([SEED_SPROUT_DAYS]): the first autumn
     * rains empty the bank within weeks. What sprouts or rots goes to the litter. (Before, the seed went to the litter as it
     * was shed, and no large animal could eat seed: docs/design/seed-eating.md.)
     */
    val fallenSeed = FloatArray(n)
    /**
     * What becomes of the fallen seed, for the census: kg since the census last read it, by fate and kind of country
     * ([seedLedger], at [seedAt]); the residents' by kind in [HexFauna.fedFrom] ([inflation.ecology.Fed.SEED_KG]).
     */
    enum class SeedFate { FELL, ANIMALS, RODENTS, BIRDS, SPROUTED, ROTTED }
    @Transient val seedLedger = Array(SeedFate.entries.size * Biome.entries.size) { java.util.concurrent.atomic.DoubleAdder() }
    /** The [seedLedger] entry of [fate] in [p]'s kind of country. */
    fun seedAt(fate: SeedFate, p: Place) = seedLedger[fate.ordinal * Biome.entries.size + land.country.kind[p.i]]
    /** Takes fallen seed at [p] as [take] does, booked to [by] in [seedLedger]. */
    fun takeFallen(by: SeedFate, p: Place, want: KgM2): KgM2 =
        take(fallenSeed, p, want).also { seedAt(by, p).add(it.v.toDouble() * land.areaM2[p.i]) }
    /**
     * Small finds people gather in season, kg/m²: honey where bees work the flowers (late spring), desert
     * truffles after winter rain (spring), birds' eggs (spring), snails on damp ground (winter and spring).
     * They come off the plants (and the birds' brood) they grow from, and spoil if not taken.
     */
    val finds = FloatArray(n)
    /**
     * Of [finds], the birds' eggs and the snails, kg/m² ([eggsIn], [snailsIn]): spoiling with the rest, and taken with the
     * rest in their share of it ([takeFinds]), the eggs off the birds' young and the snails off the snails living ([snailsLive]).
     */
    val eggsIn = FloatArray(n); val snailsIn = FloatArray(n)
    /**
     * The snails living at each place, as a share of what its damp herbs hold, 0..1: what is found in their season is that
     * share of the full finding ([SNAILS]); those gathered come off it, at [SNAIL_STAND_DAYS] days' full finding to the
     * whole of them; and they breed back from those left ([snailsRegrowth]). Gathered hard, as the shell middens of the
     * Mesolithic were, a place's snails run down for years. They start at [SNAILS_START], as under a people that have
     * gathered them a while.
     */
    val snailsLive = FloatArray(n) { SNAILS_START }
    /**
     * The months of each place's year that are dry and warm, by the usual weather: Gaussen's rule, rain (mm) under twice the
     * warmth (°C), and the warmth above 5 °C so that a dry winter does not count; up to [DRY_MONTHS_FULL] ([bulbClimate]).
     */
    @Transient private val dryMonths = FloatArray(n) { p ->
        var k = 0f
        for (m in 0 until Date.MONTHS_PER_YEAR) { val t = land.hw.placeTemp(Place(p), m); if (t > 5f && land.rainNormal[m][p] < 2f * t) k += 1f }
        k
    }
    val roots = perPlace(n) { p -> ROOTS_STAND * rootsCap(p) * 0.7f }
    /**
     * The ceiling the bulbs and roots at each place grow toward ([rootsRegrowth]), kg/m²: [rootsCap] as the herbs above
     * have stood over about the last year ([ROOTS_DAYS]), not as they stand this week. Bulbs are the herbs' store through
     * the dry season and the winter; with the week's herbs, the ceiling fell each spring and winter with the green, and
     * what stood above it rotted just when the bands lived on it (up0101: hunger in the lean months came in the years
     * the mast failed, with the roots down 40% in 20 years in a land nearly empty of people).
     */
    val rootsCeiling = perPlace(n) { p -> ROOTS_STAND * rootsCap(p) }
    /** Fallen mast, kg/m²: acorns and nuts on the ground, the trees' crop as it drops ([fruit] is the shrubs' alone); sprouts or rots within weeks ([MAST_DAYS]). */
    val mast = FloatArray(n)
    /**
     * The sound mast still on the trees, kg/m²: acorns and nuts ripen on the bough through the fruit season and fall only
     * after it, over some weeks of autumn ([MAST_DROP_DAYS]), not week by week as they swell; till then no animal or person
     * can gather them. What is left at the year's end falls then.
     */
    val mastHanging = FloatArray(n)
    /**
     * Each place's summer, °C against its usual, as the trees bear by it ([mastWeather]): the summer so far this year (warmth
     * above the usual times days, and the days, over the place's warmest months, [SUMMER_WINDOW_C]), and the last two whole
     * summers.
     */
    val summerSum = FloatArray(n); val summerDays = FloatArray(n); val summerLast = FloatArray(n); val summerPrev = FloatArray(n)
    /**
     * This year's mast crop at each place against an average year, by its weather: oaks, beech and hazel set a big crop the year
     * after a summer warmer than the one before, and a poor one after a cooler, the temperature-difference rule of masting (Kelly
     * et al. 2013, Ecol Lett 16:90: across 26 data sets of 15 genera, seed crops went with the difference between the last two
     * summers; Vacchiano et al. 2017 for European beech). So the mast years go with the weather's own patterns, over hundreds of
     * km, not the whole land at once; and a big year is followed by a poor one, the warm summer behind it now the one before.
     * exp([MAST_DT] x the difference), divided by its mean for summers that differ by [SUMMER_DT_SD]; the tree groups' own
     * draws ([inflation.world.Weather.mastCrop]) swing all their land together besides. 1 until the first whole summer is known.
     */
    val mastWeather = FloatArray(n) { 1f }
    /** Whether each month is in each place's summer: its usual warmth within [SUMMER_WINDOW_C] of its warmest month's. */
    @Transient private val summerMonth = Array(Date.MONTHS_PER_YEAR) { m -> BooleanArray(n) { p ->
        val warmest = (0 until Date.MONTHS_PER_YEAR).maxOf { land.hw.placeTemp(Place(p), it) }
        land.hw.placeTemp(Place(p), m) >= warmest - SUMMER_WINDOW_C
    } }
    /**
     * What each place grows a year of the shrubs' fruit ([fruitMade]), the trees' mast ([mastMade]) and the roots and bulbs
     * a digger can get at ([rootsMade], at [digShare]: what the ground gives back a year dug to half its ceiling, the most
     * it gives for long, [rootsRegrowth]), kg/m² a year, over about the last year, as
     * [inflation.world.HexPlants.grassMade] (a plain mean over the first year, [madeYears], then a year's memory).
     */
    val fruitMade = FloatArray(n); val mastMade = FloatArray(n); val rootsMade = FloatArray(n)
    /** What falls of seed each place a year ([fallenSeed]), as [fruitMade]. */
    val seedMade = FloatArray(n)
    /** The years [fruitMade], [mastMade] and [rootsMade] have gathered, up to 2. */
    var madeYears = 0f; private set
    /**
     * This week, whether the ground at each place is frozen too hard to dig: a week's mean air below [HexDrinkingWater.THAW_C],
     * the rule a soak in a dry bed goes by. Bulbs and roots cannot be had then; the mast lying on it can.
     */
    @Transient private val frozen = BooleanArray(n)
    /**
     * The bulbs and roots at [p] that can be dug this week, kg/m²: none while the ground is frozen, and only part where it
     * is baked dry ([softness]).
     */
    fun diggable(p: Place) = roots[p] * digShare(p)
    /** The share of the ground at [p] a snout gets into this week: none while it is frozen, else its [softness]. */
    fun digShare(p: Place) = if (frozen[p]) 0f else softness(p)
    /**
     * How much of a place's ground a snout or a digging stick gets into this week, 0..1: all where the soil holds
     * [SOFT_SOIL] of the water it can or more, less as it dries. A summer-baked crust keeps boar to the damp spots by the
     * water and the shaded slopes; bulbs are dug in the wet season, when the ground gives (from memory of the record).
     */
    fun softness(p: Place): Float {
        val cap = land.hydro.soilCap[p]
        return if (cap > 0f) (land.hydro.soil[p] / cap / SOFT_SOIL).coerceIn(0f, 1f) else 1f
    }
    /** What rooting animals find under the trees and in the ground at [p] this week, kg/m²: the roots they can dig and the mast. */
    fun underground(p: Place) = diggable(p) + mast[p]
    /** Takes up to [want] of what is [underground] at [p], from the roots and the mast as each makes of it; returns what was taken. */
    fun takeUnderground(p: Place, want: KgM2): KgM2 {
        val all = underground(p); if (all <= 0f || want.v <= 0f) return KgM2(0f)
        val w = min(want.v, all); val fromRoots = w * diggable(p) / all
        return KgM2(take(roots, p, KgM2(fromRoots)).v + takeMast(MastFate.ANIMALS, p, KgM2(w - fromRoots)).v)
    }
    /** What becomes of the mast, for the census: kg over all the land since the census last read it ([mastLedger]). */
    enum class MastFate { FELL, PEOPLE, ANIMALS, SMALL_LIFE, BIRDS, ROTTED }
    /** (Adders: the places' weekly step and the eaters book into it from parallel loops.) */
    @Transient val mastLedger = Array(MastFate.entries.size) { java.util.concurrent.atomic.DoubleAdder() }
    /** Takes mast at [p] as [take] does, booked to [by] in [mastLedger]. */
    fun takeMast(by: MastFate, p: Place, want: KgM2): KgM2 {
        // (People find only what lies open: the rodents' caches are hidden from them, not from boar, bears and other rodents.)
        val w = if (by == MastFate.PEOPLE) KgM2(min(want.v, peopleMast(p))) else want
        return take(mast, p, w).also { mastLedger[by.ordinal].add(it.v.toDouble() * land.areaM2[p.i]) }
    }
    /** The share of the lying mast at [p] in the rodents' caches ([RODENT_CACHE]): it keeps longer, and people do not find it. */
    fun cachedShare(p: Place, lying: Float = mast[p]): Float = (RODENT_CACHE * small.rodents[p] * 1e-6f / max(lying, 1e-9f)).coerceIn(0f, 1f)
    /** The lying mast at [p] people can find, kg/m²: what is not in the rodents' caches ([cachedShare]). */
    fun peopleMast(p: Place): Float = mast[p] * (1f - cachedShare(p))
    /**
     * Wild cereals: large-seeded annual grasses (wild wheat and barley here), as a share of a place's
     * grass, where winters are wet, summers dry and the ground broken (the hilly flanks). Their ripe
     * grain, kg/m², is shed within weeks by ears that shatter; [domestic] is the share of the stand
     * whose ears hold their grain (0 wild: rare mutants, [MUTANT]), which drifts back there where the
     * stand seeds itself. [field] is grain sown here this year, kg/m², which ripens to
     * [yieldPerKg] times as much into [fieldGrain], a crop of its own: the share of its ears that hold their grain is
     * [fieldDomestic], what was sown, not the wild stand's about it (a sown plot is reaped as a plot, not as a share of the
     * hillside's stand).
     */
    val cereal = perPlace(n) { p -> cerealShare(p) }
    val grain = FloatArray(n)
    val domestic = FloatArray(n) { p -> if (cereal[p] > 0f) MUTANT else 0f }
    val field = FloatArray(n)
    val fieldGrain = FloatArray(n)
    val fieldDomestic = FloatArray(n)
    /**
     * Of the seed sown at each place this year ([field]), the share that is pulses (lentil, pea, bitter vetch: one kind here), sown on
     * the worn ground first ([PULSE_YIELD], [wearGround]); and of the ripe crop standing ([fieldGrain]), the share that is pulses.
     */
    val fieldPulse = FloatArray(n)
    val ripePulse = FloatArray(n)
    /** The group that last sowed each place's field (-1 none): it and the bands housed in the hex hold the crop ([mayReap]). */
    val fieldHolder = IntArray(n) { -1 }
    /**
     * How short of water a sown field has been since midwinter: the days it has stood ([fieldDays]) and the sum over
     * them of its water stress ([waterStress]), so that a dry season ripens less of it.
     */
    val fieldDays = FloatArray(n)
    val fieldStress = FloatArray(n)
    /**
     * The ground worn by cropping at each place: [fieldWorn] the share of the place's land worn, [fieldSoil] how well that ground
     * bears against rested ground, 0..1. Ground cropped again wears further ([CROP_WEAR], toward [CROPPED_FLOOR]); worn ground
     * left to rest mends ([REST_MEND]) and, mended, is rested ground again. A field is sown on cleared ground first, the mended
     * ground of it before the worn, so a band that clears no more ground crops worn ground again ([cerealOnWorn], [cropSoil]).
     */
    val fieldWorn = FloatArray(n)
    val fieldSoil = FloatArray(n) { 1f }
    /**
     * The share of each place's land under its sown field, as last sown ([sow]): kept after the year's sowing is struck off,
     * so that the ripe crop still standing is reaped as a plot of its own, as thick as it stands there ([fieldStand]).
     */
    val fieldCover = FloatArray(n)
    /**
     * The share of each place's land cleared of its trees and scrub for fields ([sow] keeps it at least what is sown), and of it
     * the share cropped this year ([croppedNow]): cleared ground not cropped in a year grows back by [REGROW_YEARS] (and must
     * be cleared again, [clearDaysPerHa]).
     */
    val cleared = FloatArray(n)
    private val croppedNow = FloatArray(n)
    /**
     * The share of each place's land under this year's wild cereal patches: wild cereals grow as dense stands, not spread
     * thin through the grass, so the grain that ripens at a place stands on [WILD_STAND_GRAIN] kg/m² of patch (up to the
     * place's whole [cereal] share). Grown as the grain ripens, struck off at the year's turn. Shedding and reaping thin the
     * patch's grain, not its ground, as a reaped field's ([fieldCover]) is.
     */
    val wildCover = FloatArray(n)
    /** The share of [p]'s land still to clear to sow [kg] more there, kg/m² of the place: beyond what is cleared already. */
    fun toClear(p: Place, kg: KgM2): Float = max(0f, min(1f, (field[p] + max(0f, kg.v)) / SEED_RATE) - cleared[p])
    /** The kg/m² of the place that can be sown at [p] on ground cleared already. */
    fun sowableCleared(p: Place): Float = max(0f, cleared[p] * SEED_RATE - field[p])
    /**
     * Person-days to clear a hectare at [p] of what stands there: felling and burning off its trees and scrub, [FELL_DAYS_PER_HA]
     * for each kg/m² of them (the place's own stand: the land a field is cleared on is the place's land, not its mean).
     */
    fun clearDaysPerHa(p: Place): Float = FELL_DAYS_PER_HA * (land.plants.tree[p] + land.plants.shrub[p])
    /**
     * The ripe grain as it stands in the wild cereal at [p], kg/m² of the stand: the place's grain over the ground of its
     * patches this year ([wildCover]); before any ripens this year, over the share of its grass that is wild cereal ([cereal]),
     * as thin as last year's leavings stand. A reaper cuts the stand, not the place ([reapDaysPerKg]).
     */
    fun wildStand(p: Place): Float = if (wildCover[p] > 0f) grain[p] / wildCover[p] else if (cereal[p] > 0f) grain[p] / cereal[p] else grain[p]
    /**
     * The ripe grain as it stands in the sown field at [p], kg/m² of the field: the place's field grain over the share of its
     * land sown ([fieldCover]); where that is not known (a save from before it was kept), a field as it would ripen in full.
     */
    fun fieldStand(p: Place): Float = if (fieldCover[p] > 0f) fieldGrain[p] / fieldCover[p] else yieldPerKg(0f) * SEED_RATE
    /**
     * Whether the sown field at [p] is still ripening: sown, and its season ([SEED_FROM] to [SEED_TO] of the year's warmth) not
     * yet over. A sown field is one sowing on one ground and ripens as one stand, not patch by patch as the wild cereals of a
     * place do: its grain fills over the season, sheds none before it is ripe, and is reaped once it is ([HexFood] week,
     * [inflation.ecology.cropRipe]). (Before, its grain was reaped and shed week by week as it filled, and a field reaped as
     * it filled was cut whole for each week's sixth of its grain: some six times the cutting a kilo, sow719 2026-11-12.)
     */
    fun fieldRipening(p: Place): Boolean {
        if (field[p] <= 0f) return false
        val season = land.plants.gdd[p] / land.plants.annualGdd[p].coerceAtLeast(1f)
        return season >= SEED_FROM && season < SEED_TO
    }
    /**
     * Reaps [want] of the sown grain at [p]: the reapers cut the ground they take it from, so the field's sown ground
     * ([fieldCover]) goes with its grain and what stands on the rest stands as thick as before. Shedding thins the stand, not
     * the ground. (Before, reaping thinned the stand as shedding does, so each kilo reaped made the next dearer to cut.)
     */
    fun reapField(p: Place, want: KgM2): KgM2 {
        val before = fieldGrain[p]
        val t = take(fieldGrain, p, want)
        if (before > 0f) fieldCover[p] *= fieldGrain[p] / before
        return t
    }
    /** The share wild cereals would make of a place's grass in its climate, colder by [dT] and with [rainShare] of its rain. */
    private fun cerealShare(p: Place, dT: Float = 0f, rainShare: Float = 1f): Float {
        val h = land.hw.placeHex[p]
        val rain = rainShare * (0 until 12).sumOf { land.hw.precip[it][h].toDouble() }.toFloat()
        val winter = rainShare * ((0..2).sumOf { land.hw.precip[it][h].toDouble() }.toFloat() + land.hw.precip[11][h])
        val summer = rainShare * (5..7).sumOf { land.hw.precip[it][h].toDouble() }.toFloat()
        val warmth = dT + (0 until 12).map { land.hw.placeTemp(p, it) }.average().toFloat()
        // Winter rain and summer drought, 250-800 mm, mild; best on broken hill country.
        val climate = (if (rain in 250f..800f) 1f else 0f) * ((winter - summer) / rain.coerceAtLeast(1f) * 2f).coerceIn(0f, 1f) *
            (if (warmth in 10f..22f) 1f else 0f)
        return CEREAL_MAX * climate * cerealGround[p]
    }

    /**
     * The share of [p]'s trees that bear food (oaks, beech, hazel, wild fruit trees), by the climate of its cells ([foodTreesOf]),
     * for each group of trees whose crops go together ([MastTrees]). (Fixed by the world, so not taken from a saved run.)
     */
    /**
     * Where a crop can be sown at all, wild cereals or not ([canCrop]): [CROP_RAIN_MM] of rain a year and [CROP_GDD] degree-days
     * above 5 °C; and where winters are too cold for an autumn-sown crop to live through ([SPRING_BELOW_C]), so it is sown in
     * spring ([springSown]: [SPRING_YIELD]). (Fixed by the world's climate, so not taken from a saved run.)
     */
    @Transient private var cropClimate: BooleanArray? = null
    @Transient private var springCold: BooleanArray? = null
    private fun cropClimate(): BooleanArray = cropClimate ?: BooleanArray(n) { p ->
        val h = land.hw.placeHex[p]
        (0 until 12).sumOf { land.hw.precip[it][h].toDouble() } >= CROP_RAIN_MM && land.plants.annualGdd[p] >= CROP_GDD
    }.also { cropClimate = it }
    /** Whether [p]'s winters are too cold for an autumn-sown crop, so it is sown in spring ([SPRING_BELOW_C]). */
    fun springSown(p: Place): Boolean = (springCold ?: BooleanArray(n) { q -> (0 until 12).minOf { land.hw.placeTemp(Place(q), it) } < SPRING_BELOW_C }
        .also { springCold = it })[p.i]
    /** Whether a crop can be sown at [p]: where wild cereals grow, or where the climate lets a crop ripen ([cropClimate]). */
    fun canCrop(p: Place) = cereal[p] > 0f || cropClimate()[p.i]
    /** What [p]'s crop bears for its season: [SPRING_YIELD] where it is sown in spring ([springSown]), else all. */
    fun seasonYield(p: Place) = if (springSown(p)) SPRING_YIELD else 1f

    @Transient private val foodTrees = enumTables<MastTrees>(n).also { by ->
        val world = land.hw.world
        for (p in 0 until n) {
            val cells = land.hw.placeCells[p]
            for (i in cells) { val (t, bears) = foodTreesOf(world.climate, i) ?: continue; by[t][p] += bears / cells.size }
        }
    }
    /** The year's turn of the summers: the summer just past becomes the last, and the mast follows their difference ([mastWeather]). */
    private fun newSummer() {
        // (exp(k x) of a normal x of spread [SUMMER_DT_SD] averages exp((k sd)²/2): divided by it, the crop averages one.)
        val mean = exp((MAST_DT * SUMMER_DT_SD).let { it * it } / 2f)
        for (p in 0 until n) {
            val s = if (summerDays[p] > 0f) summerSum[p] / summerDays[p] else summerLast[p]
            val known = summerDays[p] > 0f && summerLast[p] != 0f
            summerPrev[p] = summerLast[p]; summerLast[p] = s; summerSum[p] = 0f; summerDays[p] = 0f
            mastWeather[p] = if (known) exp(MAST_DT * (summerLast[p] - summerPrev[p]).coerceIn(-SUMMER_DT_MOST, SUMMER_DT_MOST)) / mean else 1f
        }
    }
    /** The fruiting share of [p]'s trees this year, kg/m²: the food-bearing trees ([foodTrees]) of each group in its year's mast crop ([Weather.mastCrop]). */
    private fun treeBearing(p: Place, crop: EnumFloats<MastTrees>): Float {
        var s = 0f
        for (t in crop.a.indices) s += foodTrees.a[t][p] * crop.a[t]
        s *= mastWeather[p]
        // (By the ground under the crowns, not the wood in the stand: an open oak with a wide crown bears much for its trunk;
        // and each crown the more, the more open the stand, as its crown is in light all round ([OPEN_CROWN]).)
        val crowns = land.plants.treeLight(p)
        return TREE_BEARING * s * crowns * (1f + OPEN_CROWN * (1f - crowns / (1f - inflation.world.HexPlants.GAP_SHARE)))
    }
    /** The fruit-bearing share of [p]'s shrubs, kg/m²: the edible share of them ([HexLand.palatable]), by [SHRUB_BEARING]. */
    private fun shrubBearing(p: Place) = SHRUB_BEARING * land.palatable[p] * land.plants.shrub[p] * inLight(p, FRUIT_SHADE)
    /** The share of [p]'s ground open to the sky, out from under the trees' crowns (0 under a closed canopy, 1 with no trees). */
    private fun openSky(p: Place) = (1f - land.plants.treeLight(p) / (1f - inflation.world.HexPlants.GAP_SHARE)).coerceIn(0f, 1f)
    /**
     * How much of a light-hungry plant food [p] bears against open ground: in full where [OPEN_FULL] of the ground or more
     * is open to the sky ([openSky]), less as the crowns close, down to [shade] under a closed canopy. Wild cereals are
     * annuals of open, sunny ground; fruiting shrubs (bramble, sloe, hazel, rose) flower and fruit in gaps and on edges and
     * hardly at all in deep shade: mature temperate understory bears 0.5-2 kg/ha of fleshy fruit, young or open stands 5-20
     * times that ([SHRUB_BEARING]'s sources). (2026-12-31 fc1231: forest bands took 41-68% of their wild grain under the
     * trees and their fruit stood at 240-380 kg/km² a year, more than open country's.)
     */
    private fun inLight(p: Place, shade: Float) = min(1f, shade + (1f - shade) * openSky(p) / OPEN_FULL)
    private fun rootsCap(p: Place) = inflation.Tuning.config.rootsShare * bulbClimate(p) * land.palatable[p] * land.plants.herb[p] + REED_ROOTS * land.waterlogged[p]
    /**
     * How rich in bulbs and tubers [p]'s herbs are against the flat share ([inflation.Tuning.rootsShare]): geophytes are a
     * way through a dry season underground, richest where summers are dry and the ground open, Mediterranean-climate lands
     * and steppes (a fifth of Anatolian steppe plants have a storage organ below ground; the Cape, a winter-rain land, is the
     * world's geophyte capital), and few on a shaded, moist forest floor. 1 + [BULB_DRY_OPEN] x the share of a dry season
     * ([dryMonths] of [DRY_MONTHS_FULL]) x the ground open to the sky. With the flat share doubled and quadrupled, forest
     * people rose as much as steppe ones (flee1230 ab3), against the record's 1-3 a 100 km² in closed forest.
     */
    /**
     * The bulbs and roots a day that grow back into [stock] kg/m² standing under a ceiling of [cap] ([rootsCap]), at
     * [pace] of the growing season's rate: logistic, at [ROOTS_GROWTH] a year, from the stock left and a trickle of seed
     * and offsets from round about ([ROOTS_SEED] of the ceiling). What is dug is gone, and ground dug hard gives less
     * each year after: geophytes replace themselves from their own bulblets and seed over years, not from the herbs
     * above in a season. Nothing grows where the stock stands at its ceiling or above.
     */
    internal fun rootsRegrowth(stock: Float, cap: Float, pace: Float): Float {
        if (cap <= 0f || stock >= cap) return 0f
        return ROOTS_GROWTH / Date.DAYS_PER_YEAR * pace * (stock + ROOTS_SEED * cap) * (1f - stock / cap)
    }

    /** The share of their full number [live] snails breed back by in a day ([snailsLive]): logistic, at [SNAIL_GROWTH] a year, from those left and a few from round about ([SNAIL_SEED]). */
    internal fun snailsRegrowth(live: Float): Float =
        if (live >= 1f) 0f else SNAIL_GROWTH / Date.DAYS_PER_YEAR * (live + SNAIL_SEED) * (1f - live)

    /** The wild stand's share of its climate's next year by the seed it shed this year ([wildShedNow] of [wildRipeNow]): all of it at [WILD_SEED_NEED] of the ripe grain or more. */
    internal fun wildReseed(ripe: Float, shed: Float): Float = if (ripe > 0f) (shed / ripe / WILD_SEED_NEED).coerceIn(0f, 1f) else 1f

    /**
     * Takes up to [want] small finds at [p] ([finds]), the eggs and snails in their share ([eggsIn], [snailsIn]): the eggs
     * taken come off the birds' young to be ([HexSmallLife.eggsTaken]), the snails off those living ([snailsLive]).
     */
    fun takeFinds(p: Place, want: KgM2): KgM2 {
        val before = finds[p]
        val t = take(finds, p, want)
        if (before > 0f && t.v > 0f) {
            val share = t.v / before
            val eggs = eggsIn[p] * share; val sn = snailsIn[p] * share
            eggsIn[p] -= eggs; snailsIn[p] -= sn
            if (eggs > 0f) small.eggsTaken(p, KgM2(eggs))
            val full = SNAILS * land.plants.herb[p] * SNAIL_STAND_DAYS
            if (sn > 0f && full > 0f) snailsLive[p] = max(0f, snailsLive[p] - sn / full)
        }
        return t
    }

    private fun bulbClimate(p: Place): Float {
        val dry = (dryMonths[p] / DRY_MONTHS_FULL).coerceIn(0f, 1f)
        return 1f + BULB_DRY_OPEN * dry * openSky(p)
    }

    private var standYear = -1
    /** Grain ripened at each place so far this year, kg/m², and over all the land in the last whole year, t. */
    private val ripenedNow = FloatArray(n)
    /**
     * This year so far, kg/m², the grain the wild stands ripened and the grain they shed to the ground ([wildReseed]):
     * what was reaped or eaten off the ears before it fell is not there to sow next year's stand. A year that saw no
     * ripening leaves the stand to its climate. (Saved: unsaved, a world loaded after the year's ripening re-sowed its stands
     * in full at the year's end, and parted from the one that ran on; review 2027-01-01, finding 7.)
     */
    private val wildRipeNow = FloatArray(n); private val wildShedNow = FloatArray(n)
    var grainRipenedLastYear = 0.0; private set
    /**
     * Where the sown fields' grain went, kg/m² so far this year at each place ([FieldFate]), and over all the land in the last
     * whole year, t: for the census only.
     */
    /**
     * For the census: fruit borne at each place over the year so far, kg/m², off the shrubs and off the trees (the trees'
     * falls as mast), and over the last whole year. Not saved: a loaded world counts from its first new year.
     */
    @Transient private val shrubFruitNow = FloatArray(n)
    @Transient private val treeFruitNow = FloatArray(n)
    @Transient val shrubFruitLastYear = FloatArray(n)
    @Transient val treeFruitLastYear = FloatArray(n)
    @Transient var fruitYears = 0; private set
    private val fieldFateNow = Array(FieldFate.entries.size) { FloatArray(n) }
    val fieldFateLastYear = DoubleArray(FieldFate.entries.size)
    /** What becomes of a sown field's grain in a year: the seed whose crop is spent, what it would ripen to in full, what its water and ground let it ripen to, what ripened, what was shed. */
    enum class FieldFate { SEED, FULL, EXPECTED, RIPENED, SHED }
    fun step(weather: Weather) {
        // Once a year the wild cereal stands follow the climate: they spread where it suits them and
        // die back where it no longer does, over decades (a long cold, dry spell shrinks them).
        val year = (weather.date.absoluteDay / Date.DAYS_PER_YEAR).toInt()
        if (year != standYear) {
            val first = standYear < 0; standYear = year
            if (!first) grainRipenedLastYear = (0 until n).sumOf { (ripenedNow[it] * land.areaKm2[it] * 1e6f).toDouble() } / 1000
            ripenedNow.fill(0f)
            if (!first) { shrubFruitNow.copyInto(shrubFruitLastYear); treeFruitNow.copyInto(treeFruitLastYear); fruitYears++ }
            shrubFruitNow.fill(0f); treeFruitNow.fill(0f)
            if (!first) for (p in 0 until n) if (mastHanging[p] > 0f) {
                mastLedger[MastFate.FELL.ordinal].add(mastHanging[p].toDouble() * land.areaM2[p]); mast[p] += mastHanging[p]
            }
            mastHanging.fill(0f)
            if (!first) newSummer()
            wildCover.fill(0f)
            // (Cleared ground not cropped in the year grows back toward the place's woods and scrub.)
            if (!first) for (p in 0 until n) { cleared[p] = croppedNow[p] + max(0f, cleared[p] - croppedNow[p]) * (1f - 1f / REGROW_YEARS); keepOpen(Place(p)) }
            croppedNow.fill(0f)
            for (k in FieldFate.entries.indices) {
                if (!first) fieldFateLastYear[k] = (0 until n).sumOf { (fieldFateNow[k][it] * land.areaKm2[it] * 1e6f).toDouble() } / 1000
                fieldFateNow[k].fill(0f)
            }
            if (!first) { val (dT, rain) = weather.shock()
                Par.forEachPlace("food: cereal stands", n) { p -> cereal[p] += STAND_SHIFT * (cerealShare(p, dT, rain) * wildReseed(wildRipeNow[p], wildShedNow[p]) - cereal[p]) } }
            wildRipeNow.fill(0f); wildShedNow.fill(0f)
        }
        val years = Date.years(days)
        val madeWeight = years / min(1f, madeYears + years)
        madeYears = min(2f, madeYears + years)
        Par.forEachPlace("food: week", n) { p ->
            // The season as the plants feel it: the share of a normal year's warmth they have had since
            // midwinter. Seed ripens early, fruit from midsummer to autumn, roots and bulbs fill as the
            // plants die back; a warm year brings all of it on earlier, high ground later.
            val season = land.plants.gdd[p] / land.plants.annualGdd[p].coerceAtLeast(1f)
            // (The summer as the trees will bear by it next year: [mastWeather].)
            if (summerMonth[weather.date.month][p]) { summerSum[p] += (weather.temperature[p] - weather.usualTemperature(weather.date.month, p)) * days; summerDays[p] += days }
            frozen[p] = weather.temperature[p] <= HexDrinkingWater.THAW_C
            // Fruit ripens from midsummer to autumn, as much as the spring was wet enough to fill, the shrubs'
            // as many as their flowers were pollinated for (the oaks, beeches and hazels shed their pollen on the
            // wind); then it falls: the shrubs' berries rot, the trees' acorns and nuts lie on the ground as mast
            // for rooting animals through the winter.
            val ripe = if (season in FRUIT_FROM..FRUIT_TO) FRUIT_SHARE * min(1f, land.plants.moisture[p] / 0.5f) / FRUIT_DAYS else 0f
            // (It grows on the shrubs and trees that bear it, and comes off them.)
            val newShrub = days * ripe * shrubBearing(p) * small.fruitSet(p)
            val newTree = days * ripe * treeBearing(p, weather.mastCrop)
            val shrubIn = if (newShrub > 0f) land.plants.consume(p, LifeForm.SHRUB, KgM2(newShrub)).v else 0f
            val treeCrop = if (newTree > 0f) land.plants.consume(p, LifeForm.TREE, KgM2(newTree)).v else 0f
            shrubFruitNow[p] += shrubIn; treeFruitNow[p] += treeCrop
            // (The trees' crop, acorns and nuts, is mast from the start: gathered as it drops and shelled, its bitter share
            // leached, never picked off the bough as berries are. It was counted as fruit while it hung and picked at the
            // berry rate with no leaching: some 95% of the "fruit" at the places bands live, bears 2026-11-10.)
            // (Of the trees' crop only [inflation.Tuning.mastKept] reaches the ground stock; the rest is what weevils, rodents and jays
            // take or the crop that fails to set, and goes to the litter as it would have rotted. 1 = as before.)
            // (Some of the trees' crop is soft fruit, not nuts: rowan, wild cherry, hawthorn, juniper, pear, olive. It falls as the
            // shrubs' berries do, [inflation.Tuning.treeFruitShare].)
            // (The soft fruit of trees is set by insects, as the shrubs' berries are ([HexSmallLife.fruitSet]); what is not goes to the litter. The nuts are
            // wind-pollinated, oak, beech and hazel.)
            val softFruit = treeCrop * inflation.Tuning.config.treeFruitShare
            val treeFruit = softFruit * small.fruitSet(p)
            if (softFruit > treeFruit) small.deposit(DeadPool.LITTER, p, KgM2(softFruit - treeFruit))
            val nutCrop = treeCrop - softFruit; val treeIn = nutCrop * inflation.Tuning.config.mastKept
            if (nutCrop > treeIn) small.deposit(DeadPool.LITTER, p, KgM2(nutCrop - treeIn))
            val fruitIn = shrubIn + treeFruit
            val fallen = lostOver(fruit[p], fruitIn, lossShare(FRUIT_DAYS))
            fruit[p] = max(0f, fruit[p] + fruitIn - fallen)
            small.deposit(DeadPool.LITTER, p, KgM2(fallen))
            // Grass seed ripens in early summer as the grass dries, and is shed over the following weeks.
            val ripeSeed = if (season in SEED_FROM..SEED_TO) SEED_SHARE * land.palatable[p] * land.plants.herb[p] / SEED_DAYS else 0f
            val seedIn = land.plants.consume(p, LifeForm.HERB, KgM2(days * ripeSeed)).v
            val shed = lostOver(seeds[p], seedIn, lossShare(SEED_DAYS))
            seeds[p] = max(0f, seeds[p] + seedIn - shed)
            // (What is shed falls to the ground: [fallenSeed], below, with the grain the ears shed.)
            var fell = shed
            // (Roots and bulbs grow back from those left in the ground: the bulblets and offsets beside them, and seed from
            // the plants round about, [ROOTS_SEED]. Ground dug bare fills again slowly, ground left alone stands full at
            // [rootsCap], and what more there is than the herbs above can hold now rots into the litter: [rootsRegrowth].)
            rootsCeiling[p] += (ROOTS_STAND * rootsCap(p) - rootsCeiling[p]) * min(1f, days / ROOTS_DAYS)
            val k = rootsCeiling[p]
            val pace = if (season >= ROOTS_FROM) 1f else ROOTS_OFF_SEASON
            val want = days * rootsRegrowth(roots[p], k, pace)
            val rootsIn = if (want > 0f) land.plants.consume(p, LifeForm.HERB, KgM2(want)).v else 0f
            val rotted = if (roots[p] > k) (roots[p] - k) * overTicks(lossShare(ROOTS_DAYS)) else 0f
            roots[p] = max(0f, roots[p] + rootsIn - rotted)
            // (The crop hangs till the fruit season is over, then falls over [MAST_DROP_DAYS]: [mastHanging].)
            mastHanging[p] += treeIn
            val drop = if (season >= FRUIT_TO) mastHanging[p] * overTicks(lossShare(MAST_DROP_DAYS)) else 0f
            mastHanging[p] -= drop
            // (Of what lies, the rodents' caches keep: [RODENT_CACHE] their weight buried, rotting over [CACHED_MAST_DAYS].)
            val cached = cachedShare(p, mast[p] + drop)
            val mastRotted = lostOver(mast[p], drop, lossShare(MAST_DAYS) * (1f - cached) + lossShare(CACHED_MAST_DAYS) * cached)
            mastLedger[MastFate.FELL.ordinal].add(drop.toDouble() * land.areaM2[p]); mastLedger[MastFate.ROTTED.ordinal].add(mastRotted.toDouble() * land.areaM2[p])
            mast[p] = max(0f, mast[p] + drop - mastRotted)
            fruitMade[p] += (shrubIn / years - fruitMade[p]) * madeWeight
            mastMade[p] += (treeIn / years - mastMade[p]) * madeWeight
            rootsMade[p] += (days * rootsRegrowth(0.5f * k, k, pace) * digShare(p) / years - rootsMade[p]) * madeWeight
            small.deposit(DeadPool.LITTER, p, KgM2(rotted + mastRotted))
            // Wild cereals ripen with the other grasses; ears that shatter shed their grain within weeks,
            // those that hold it keep it for months. Sown fields ripen with them.
            // (A sown field counts the water it is short of, week by week, till it ripens.)
            if (field[p] > 0f && season < SEED_TO) { fieldDays[p] += days; fieldStress[p] += waterStress(p) * days }
            if (cereal[p] > 0f || field[p] > 0f || fieldGrain[p] > 0f) {
                // (As the season advances: a cold year that never reaches its full warmth ripens only part of its grain.)
                val advance = max(0f, weather.temperature[p] - 5f) * days / land.plants.annualGdd[p].coerceAtLeast(1f)
                val inWindow = (min(season, SEED_TO) - max(season - advance, SEED_FROM)).coerceAtLeast(0f)
                if (inWindow > 0f) {
                    val share = inWindow / (SEED_TO - SEED_FROM)
                    val ripe = land.plants.consume(p, LifeForm.HERB, KgM2(GRAIN_SHARE * cereal[p] * land.plants.herb[p] * inLight(p, 0f) * share)).v
                    val expected = fieldExpect(p) * field[p] * share
                    val sownRipe = land.plants.consume(p, LifeForm.HERB, KgM2(expected)).v
                    if (sownRipe > 0f) ripePulse[p] = (ripePulse[p] * fieldGrain[p] + pulseOfRipe(p) * sownRipe) / (fieldGrain[p] + sownRipe)
                    grain[p] += ripe; fieldGrain[p] += sownRipe
                    wildCover[p] = min(cereal[p], wildCover[p] + ripe / WILD_STAND_GRAIN)
                    ripenedNow[p] += ripe + sownRipe; wildRipeNow[p] += ripe
                    fieldFateNow[FieldFate.FULL.ordinal][p] += yieldPerKg(fieldDomestic[p]) * seasonYield(p) * (1f - fieldPulse[p] * (1f - PULSE_YIELD)) * field[p] * share
                    fieldFateNow[FieldFate.EXPECTED.ordinal][p] += expected
                    fieldFateNow[FieldFate.RIPENED.ordinal][p] += sownRipe
                }
                val lost = grain[p] * shedShare(domestic[p])
                grain[p] = max(0f, grain[p] - lost); fell += lost; wildShedNow[p] += lost
                val fieldLost = if (fieldRipening(p)) 0f else fieldGrain[p] * shedShare(fieldDomestic[p])
                fieldGrain[p] = max(0f, fieldGrain[p] - fieldLost); fell += fieldLost
                fieldFateNow[FieldFate.SHED.ordinal][p] += fieldLost
                // After the year's ripening, the sown crop is spent, and a stand that seeded itself
                // drifts back toward the wild (ears that hold their grain cannot sow themselves). A crop that has begun
                // to ripen and then stops growing for the cold, before it is ripe, has failed: its own place's autumn
                // ends it, in the year's own weather, not a month of the calendar. (Not one sown in autumn, standing
                // dormant through its first winter: it has stood no growing days yet ([fieldDays] counts from midwinter
                // only while the season is short of [SEED_TO]), and in spring it is short of [SEED_FROM].)
                val frozeUnripe = field[p] > 0f && fieldDays[p] > 0f && season >= SEED_FROM && advance <= 0f
                if ((season > SEED_TO && season - advance <= SEED_TO) || frozeUnripe) {
                    wearGround(p)
                    fieldFateNow[FieldFate.SEED.ordinal][p] += field[p]
                    field[p] = 0f; fieldDays[p] = 0f; fieldStress[p] = 0f; fieldPulse[p] = 0f
                    domestic[p] = MUTANT + (domestic[p] - MUTANT) * (1f - WILD_DRIFT)
                }
            }
            // The fallen seed: lost slowly to ants and rot while the ground is dry, sprouting as the soil turns wet (not while frozen).
            run {
                val wet = if (frozen[p]) 0f else softness(p)
                val sproutRate = wet / SEED_SPROUT_DAYS; val rotRate = 1f / SEED_LIE_DAYS
                val gone = lostOver(fallenSeed[p], fell, min(1f, clock.tickDays * (sproutRate + rotRate)))
                fallenSeed[p] = max(0f, fallenSeed[p] + fell - gone)
                small.deposit(DeadPool.LITTER, p, KgM2(gone))
                val m2 = land.areaM2[p].toDouble(); val sproutShare = sproutRate / (sproutRate + rotRate)
                seedAt(SeedFate.FELL, p).add(fell * m2); seedAt(SeedFate.SPROUTED, p).add(gone * sproutShare * m2)
                seedAt(SeedFate.ROTTED, p).add(gone * (1f - sproutShare) * m2)
                seedMade[p] += (fell / years - seedMade[p]) * madeWeight
            }
            // Small finds in season.
            // (By the place's own seasons: [inflation.world.HexLand.localMonth].)
            val month = land.localMonth(p, weather.date.month)
            val honey = if (month in 3..5) HONEY * small.pollination[p] * (land.plants.shrub[p] + 0.1f * land.plants.tree[p]) else 0f
            val truffles = if (month in 2..4) TRUFFLES * land.plants.herb[p] * (1f - land.plants.moisture[p]).coerceIn(0f, 1f) * land.plants.green[p] else 0f
            val eggs = if (month in 3..5) EGGS * small.birds[p] / 1e6f else 0f
            // (The snails breed back from those left; as many are out on damp ground in their season as are living.)
            snailsLive[p] = min(1f, snailsLive[p] + days * snailsRegrowth(snailsLive[p]))
            val snailsOut = if (month in 0..4) SNAILS * land.plants.herb[p] * land.plants.moisture[p] * snailsLive[p] else 0f
            val offHerbs = land.plants.consume(p, LifeForm.HERB, KgM2((honey + truffles + snailsOut) * days)).v
            val out = if (honey + truffles + snailsOut > 0f) offHerbs * snailsOut / (honey + truffles + snailsOut) else 0f
            val grown = offHerbs + eggs * days
            if (eggs > 0f) land.books?.leak(Books.Stuff.MATTER, "eggs, as the birds lay them", (eggs * days * land.areaM2[p]).toDouble())
            val spoilt = lostOver(finds[p], grown, lossShare(FINDS_DAYS))
            small.deposit(DeadPool.LITTER, p, KgM2(spoilt))
            val keep = if (finds[p] + grown > 0f) 1f - spoilt / (finds[p] + grown) else 0f
            eggsIn[p] = max(0f, (eggsIn[p] + eggs * days) * keep); snailsIn[p] = max(0f, (snailsIn[p] + out) * keep)
            finds[p] = max(0f, finds[p] + grown - spoilt)

        }
    }

    /**
     * Sows [kg] of seed at [p], of which [domestic] are of ears that hold their grain and [pulse] are pulses: the field's crop takes
     * after what was sown in it.
     */
    fun sow(p: Place, kg: KgM2, domestic: Float, pulse: Float = 0f, by: Int = -1) {
        val add = max(0f, kg.v)
        if (add <= 0f) return
        fieldHolder[p] = by
        fieldDomestic[p] = (fieldDomestic[p] * field[p] + domestic * add) / (field[p] + add)
        fieldPulse[p] = (fieldPulse[p] * field[p] + pulse * add) / (field[p] + add)
        field[p] += add
        fieldCover[p] = sownShare(p)
        cleared[p] = max(cleared[p], fieldCover[p]); croppedNow[p] = max(croppedNow[p], fieldCover[p])
        keepOpen(p)
    }

    /** The plants keep [p]'s cleared ground open of shrubs and trees ([HexPlants.keepOpen]); what is cut there is left as litter. */
    private fun keepOpen(p: Place) {
        val cut = land.plants.keepOpen(p, cleared[p])
        if (cut.v > 0f) small.deposit(DeadPool.LITTER, p, cut)
    }

    /**
     * What a kilo sown at [p] ripens to as its field stands now: [yieldPerKg] of the strain sown, less as the field has gone short of water since
     * midwinter ([waterStress]); its cereal by the place's soil ([inflation.world.HexPlants.soil], as the plants' growth has it: the
     * first fields were on the fertile alluvium of fans and spring-fed basins) and by how worn the field is ([cropSoil]), its pulses
     * [PULSE_YIELD] of that on any ground (they feed themselves nitrogen).
     */
    fun fieldExpect(p: Place): Float = yieldPerKg(fieldDomestic[p]) * seasonYield(p) * (if (fieldDays[p] > 0f) fieldStress[p] / fieldDays[p] else 1f) * sownMix(p)

    /** What a kilo of [p]'s sown seed bears against cereal on the best rested ground: its cereal by the soil and [cropSoil], its pulses [PULSE_YIELD]. */
    private fun sownMix(p: Place) = (1f - fieldPulse[p]) * land.plants.soil(p) * cropSoil(p) + fieldPulse[p] * PULSE_YIELD

    /** Of what [p]'s field ripens now, the share that is pulses ([sownMix]). */
    private fun pulseOfRipe(p: Place): Float { val m = sownMix(p); return if (m > 0f) fieldPulse[p] * PULSE_YIELD / m else 0f }

    /** The share of [p]'s land under this year's field: grain sown at [SEED_RATE] (thicker sowing covers no more than the place). */
    private fun sownShare(p: Place) = min(1f, field[p] / SEED_RATE)

    /**
     * Dung spread on [p]'s worn ground ([fieldWorn]) enough to mend [share] of the place's land: that much of it is rested ground
     * again, still cleared ([MANURE_M2_PER_HEAD]).
     */
    fun manure(p: Place, share: Float) { fieldWorn[p] = max(0f, fieldWorn[p] - max(0f, share)) }

    /**
     * How well this year's cereal at [p] bears against rested ground: the worn ground of it ([cerealOnWorn]) as worn ground
     * bears ([fieldSoil]), the rest as rested ground.
     */
    fun cropSoil(p: Place): Float {
        val s = sownShare(p) * (1f - fieldPulse[p])
        if (s <= 0f) return 1f
        val again = cerealOnWorn(p)
        return (s - again + again * fieldSoil[p]) / s
    }

    /**
     * The share of [p]'s land under this year's cereal that is worn ground cropped again. A field is sown on cleared ground first
     * ([cleared]: what costs no clearing, [sowableCleared]), and cleared ground is the worn ground ([fieldWorn]) and the ground
     * mended from it, still clear; the pulses take the worn ground first ([fieldPulse]), the cereal the mended ground, then what
     * worn ground is left, then ground cleared afresh.
     */
    private fun cerealOnWorn(p: Place): Float {
        val sown = sownShare(p); val worn = fieldWorn[p]
        val s = sown * (1f - fieldPulse[p]); val pulses = min(sown * fieldPulse[p], worn)
        val mended = max(cleared[p], worn) - worn
        return min(max(0f, s - mended), worn - pulses)
    }

    /**
     * After the year's crop at [p]: rested ground its cereal was sown on ([cerealOnWorn]) is worn now, worn ground cropped again with cereal wears
     * further, worn ground sown with pulses is rested ground again ([PULSE_MEND]), and worn ground left to rest mends, the mended
     * part rested ground again (its loss shrinks as [REST_MEND] says either way).
     */
    private fun wearGround(p: Place) {
        val sown = sownShare(p); val worn = fieldWorn[p]
        val s = sown * (1f - fieldPulse[p]); val onWorn = min(sown * fieldPulse[p], worn) * PULSE_MEND
        val again = cerealOnWorn(p); val fresh = s - again; val rested = max(0f, worn - onWorn - again) * (1f - REST_MEND)
        val freshSoil = CROPPED_FLOOR + (1f - CROPPED_FLOOR) * (1f - CROP_WEAR)
        val againSoil = CROPPED_FLOOR + (fieldSoil[p] - CROPPED_FLOOR) * (1f - CROP_WEAR)
        val w = fresh + again + rested
        fieldSoil[p] = if (w > 0f) (fresh * freshSoil + again * againSoil + rested * fieldSoil[p]) / w else 1f
        fieldWorn[p] = w
    }

    /**
     * How fully a crop at [p] can draw water this week, 0..1: all it needs while the soil holds more than [CROP_DEPLETION]
     * of the water it can give plants up, then less in proportion to what is left (FAO-56 water-stress coefficient Ks, with
     * the depletion fraction of wheat; a grain crop's yield falls about as its water use does, Ky about 1).
     */
    private fun waterStress(p: Place): Float {
        val cap = land.hydro.soilCap[p]
        return if (cap <= 0f) 0f else (land.hydro.soil[p] / ((1f - CROP_DEPLETION) * cap)).coerceIn(0f, 1f)
    }

    /** The share of ripe grain shed this week by a stand whose ears hold their grain as [domestic] (0 wild) of them. */
    private fun shedShare(domestic: Float) = overTicks((1f - domestic) * lossShare(SEED_DAYS) + domestic * lossShare(GRAIN_HOLD_DAYS))

    /** Names the food stocks: fruit, grass seed, small finds, roots, mast, mast still on the trees, grain, sown seed and the grain of sown fields. */
    internal fun listStocks(stocks: Stocks) {
        for ((name, a) in listOf(StockName.FRUIT to fruit, StockName.GRASS_SEED to seeds, StockName.SMALL_FINDS to finds, StockName.ROOTS to roots, StockName.MAST to mast, StockName.MAST_HANGING to mastHanging, StockName.GRAIN to grain, StockName.SOWN_SEED to field,
            StockName.FIELD_GRAIN to fieldGrain, StockName.FALLEN_SEED to fallenSeed))
            stocks.perM2(name, a, land.areaM2)
    }

    /**
     * Takes up to [want] from [stock] (kg/m² by place) at [p]; returns what was taken.
     */
    fun take(stock: FloatArray, p: Place, want: KgM2): KgM2 {
        val t = min(stock[p], max(0f, want.v))
        val before = stock[p]
        stock[p] -= t
        land.books?.leak(Books.Stuff.MATTER, Books.ROUNDING, (t - (before - stock[p]).toDouble()) * land.areaM2[p])
        // (Each stock already came off the plants as it grew.)
        return KgM2(t)
    }

    companion object {
        /** Ripe fruit at the season's peak, per kg/m² of fruit-bearing plants; days it lasts before it falls. */
        const val FRUIT_SHARE = 0.0008f
        /**
         * The fruit-bearing share of the edible shrubs ([shrubBearing]). Scrub (shrubs over 0.8 kg/m²) bears some 11 kg/ha dry
         * of fleshy fruit a year, the woods' understory some 2.6: Mediterranean scrub bears 6-100 kg/ha (Herrera 1995, Annu. Rev.
         * Ecol. Syst. 26:705), mature temperate understory 0.5-2 and young or open stands 5-20 times that (USDA Forest Service,
         * Appalachian stands). (At 0.5, carried over from the 1 km model, scrub bore 3.6 and the woods 0.86.) The trees' mast
         * goes by [TREE_BEARING].
         */
        const val SHRUB_BEARING = 1.5f
        /** The ground open to the sky at which light-hungry plant foods bear in full ([inLight]): half, as in open woodland. */
        const val OPEN_FULL = 0.5f
        /** What fruiting shrubs bear under a closed canopy against in the open ([inLight]): a fifth. */
        const val FRUIT_SHADE = 0.2f
        const val FRUIT_DAYS = 30f
        /** When each ripens, as the share of a normal year's warmth (degree-days above 5 °C since midwinter) had so far. */
        const val SEED_FROM = 0.25f; const val SEED_TO = 0.45f
        const val FRUIT_FROM = 0.5f; const val FRUIT_TO = 0.9f
        const val ROOTS_FROM = 0.8f
        /** Ripe grass seed at its peak, per kg/m² of herbs (a rich wild-cereal stand gives far more); days it stays on the stalk. */
        const val SEED_SHARE = 0.01f
        /** Wild cereals: most of a place's grass they make up; days ears that hold their grain keep it;
         * yearly drift back to wild where a stand seeds itself; a sown field's yield per kg sown. */
        const val CEREAL_MAX = 0.2f
        /** Yearly share of the way wild cereal stands move toward what the climate suits. */
        const val STAND_SHIFT = 0.1f
        /**
         * Ripe grain per kg of the wild-cereal grass standing at ripening: 0.25, a harvest index (grain over grain and straw)
         * of 0.2. Wild einkorn, emmer and barley grown as dense stands had harvest indices of 0.17-0.22 (Preece et al. 2018,
         * Journal of Ecology 106(3), progenitor means from raw data and by species), against 0.33 as lone plants; other wild
         * grasses 0.11-0.12. Those were fertilised pot stands, so wild field stands may sit lower. It was 0.1 (index 0.09).
         */
        const val GRAIN_SHARE = 0.25f
        /**
         * Grain a dense wild cereal patch ripens, kg/m² of the patch ([wildCover]): 0.1, 1 t/ha.
         * - Harlan reaped wild einkorn at Karacadağ at some 2 kg an hour stripping by hand and some 2.5 with a flint sickle
         *   (Harlan 1967, Archaeology 20:197, as told in JSTOR Daily, "Einkorn, the new it wheat"); at the sickle's some 25 m²
         *   an hour ([CUT_M2_PER_HOUR] with [SICKLE_GAIN]) that is about 0.1 kg/m² standing.
         * - Grain yields of wild emmer and wild barley of 1-1.5 t/ha "were feasible" 10,000 years ago (Araus et al. 2007, as
         *   cited by Jaradat 2011, AJCS 5(9):1072): an estimate, not a measured stand.
         * - Natural stands of 500-800 kg/ha (Zohary 1969, from memory, unchecked).
         * Harlan's rate is the grain standing when he reaped, after some shedding, so the ripened patch may be thicker than this.
         * The place's grain is as before ([GRAIN_SHARE] of its cereal grass); only the ground it stands on is less. It stood spread
         * through the place's whole [cereal] share before, some 20-30 kg/ha where bands reaped ([REF_STAND_KG_M2]).
         */
        const val WILD_STAND_GRAIN = 0.1f
        const val GRAIN_HOLD_DAYS = 120f
        const val WILD_DRIFT = 0.3f
        /**
         * What a kilo sown ripens to on rested ground: [FIELD_YIELD] for a domestic strain (ears that hold their grain), wild
         * grain sown [WILD_SOWN_SHARE] of that, the strains between by their share ([yieldPerKg]).
         * - Domestic: Broadbalk's unmanured wheat after a two-year break gave about 2.6 t/ha (the record behind
         *   [CROPPED_FLOOR]), about 22 times [SEED_RATE]'s 120 kg/ha. Hulled wheats sown at 120 kg/ha gave 1.8-5 t/ha on burned
         *   plots at Forchtenberg, winter emmer about 80% and einkorn 60% of an old bread wheat (Rösch et al. 2017, Land 6(1):11);
         *   autumn-sown emmer at Butser gave 1:52 on its seed unmanured (Reynolds, "Mediaeval cereal yields: an empirical
         *   challenge"). 20, a hulled wheat a little under Broadbalk. It was 6 (unsourced), under every plot above.
         * - Wild grain sown: spring-sown wild emmer at Forchtenberg gave about 30% of the old bread wheat, the domestic hulled
         *   wheats sown in spring 30-40% (same source): about 0.75-1 of a domestic strain sown alike. 0.8. What wild grain
         *   loses beyond that is its shedding ([SEED_DAYS] against [GRAIN_HOLD_DAYS]).
         */
        const val FIELD_YIELD = 20f
        const val WILD_SOWN_SHARE = 0.8f
        /** What a kilo sown ripens to on rested ground, of a strain whose ears hold their grain as [domestic] of them (0 wild). */
        fun yieldPerKg(domestic: Float) = FIELD_YIELD * (WILD_SOWN_SHARE + (1f - WILD_SOWN_SHARE) * domestic)
        /**
         * Share of the water a soil can give plants that a grain crop draws down before it goes short: 0.55 for wheat (Allen,
         * Pereira, Raes & Smith 1998, FAO Irrigation and Drainage Paper 56, table 22); yield falls about one for one with the
         * water use lost (Ky 1.0 for wheat: Doorenbos & Kassam 1979, FAO Paper 33). Both figures from memory, unchecked.
         */
        const val CROP_DEPLETION = 0.55f
        /**
         * How a plot cropped year after year bears against rested ground, and how fast it wears and mends. Broadbalk's unmanured
         * plot gives about 1.2 t/ha of grain in continuous wheat and 2.6 t/ha after a two-year break (Rothamsted guide 1991,
         * e-RA guide1991-10-16), so cropping wears a plot to about 0.45 of rested ground and two years' rest mend most of it (0.7
         * a year leaves a tenth of the loss after two). How fast it wears is not in that record: half the way a year is a guess.
         */
        const val CROPPED_FLOOR = 0.45f
        const val CROP_WEAR = 0.5f
        const val REST_MEND = 0.7f
        /**
         * What a kilo of pulses sown bears against a kilo of cereal on rested ground ([yieldPerKg]), by weight (a kilo of dry pulse
         * feeds about as a kilo of grain: lentils some 350 kcal/100 g, wheat 340, USDA SR from memory). Lentils yield some 1.1 t/ha
         * on the world's mean (FAO 2010) and 1.1-2.9 t/ha in trials (Najah's review of lentil cultivation), against the
         * cereal's 2.4 t/ha here ([FIELD_YIELD] at [SEED_RATE]); sown about as thick as cereal (from memory, unchecked): 0.45.
         * Pulses fix their own nitrogen, so they bear as well on worn ground as on rested.
         */
        const val PULSE_YIELD = 0.45f
        /**
         * The share of the worn ground under pulses that is rested ground again after their year. At Butser, spring emmer after
         * legumes gave 3.13 t/ha against 2.57 after fallow and 1.77 unmanured (Reynolds, "Mediaeval cereal yields: an empirical
         * challenge"): a pulse year mends more than a year's rest ([REST_MEND]); lentils fix some 46-192 kg N/ha (Najah), a 5 t/ha
         * wheat crop takes about 90 (Rösch et al. 2017). So all of it.
         */
        const val PULSE_MEND = 1f
        /**
         * The worn field a penned head's dung mends in a year, m² ([manure]). A sheep or goat drops some 0.3-0.5 t of dung a year
         * (from memory, unchecked), half of it in the pen at night; manuring at some 10-30 t/ha (from memory; Bogaard's
         * intensive manuring of the first farmers' plots) spreads that on some 100-250 m². At Butser, emmer and barley gave
         * 32% more manured than unmanured (Reynolds), about what mends worn ground back to rested ([CROPPED_FLOOR]). 150.
         */
        const val MANURE_M2_PER_HEAD = 150f
        /**
         * Spring sowing ([springSown]): where the coldest month is below [SPRING_BELOW_C] mean, an autumn-sown wheat or barley does
         * not live through the winter (winter cereals stand some -10 to -20 °C at the crown, under snow more; from memory,
         * unchecked), so the crop is sown in spring, barley-like, at [SPRING_YIELD] of an autumn crop: at Butser spring-sown
         * emmer and barley gave 0.55-0.6 of autumn-sown (Reynolds), at Forchtenberg spring barley near winter levels and spring
         * wheats 0.3-0.4 of winter bread wheat (Rösch et al. 2017).
         */
        const val SPRING_BELOW_C = -5f
        const val SPRING_YIELD = 0.6f
        /**
         * The least rain a year, mm, and warmth, degree-days above 5 °C, a crop is sown in beyond the wild cereals' ground ([canCrop]):
         * dry farming of barley goes down to some 250-300 mm (from memory), and barley ripens in some 1,000-1,300 degree-days
         * above 0 °C (from memory), some 800 above 5. Both unchecked; the field's water ([fieldStress]) and the season's warmth
         * ([fieldExpect], the ripening window) do the rest.
         */
        const val CROP_RAIN_MM = 280f
        const val CROP_GDD = 800f
        /**
         * Grain sown per m² of field: about 120 kg/ha, after Columella's 4-5 modii of wheat to the iugerum (about 110-135 kg/ha)
         * and medieval English seed rates of about 2 bushels an acre (both from memory, unchecked).
         */
        const val SEED_RATE = 0.012f
        /**
         * Clearing: person-days (of 6 hours) to fell and burn off a hectare, for each kg/m² of trees and scrub standing on it.
         * Felling a 15-year stand at Forchtenberg took 4.9 eight-hour days per 0.1 ha and a 50-year stand 14.6 (Rösch et al.
         * 2017, Land 6(1):11: time went with the trunks' cross-section, little with the axe or the worker); such stands hold
         * some 4-6 and 15-20 kg/m² (from memory, not checked: that paper gives no biomass), about 8-10 eight-hour days, or
         * 11-13 of six hours, a hectare per kg/m² either way. 12.
         */
        const val FELL_DAYS_PER_HA = 12f
        /**
         * Years cleared ground left uncropped takes to grow back (the share left cleared falls by 1/[REGROW_YEARS] a year):
         * at Forchtenberg the fallow had grown wood enough to burn again after about 12 years (Rösch et al. 2017).
         */
        const val REGROW_YEARS = 12f
        /** Share of a wild stand whose ears hold their grain (rare mutants, kept down by their failing to sow themselves). */
        const val MUTANT = 0.003f
        const val SEED_DAYS = 40f
        /**
         * Fallen seed ([fallenSeed]): days a day's sprouting takes, on soil wet enough to dig ([softness] 1), so half of it sprouts
         * in two weeks of the first rains; and days it lies on dry ground, lost to harvester ants, rodents not counted and rot.
         * Estimates: annual grassland seed banks are emptied mostly by the autumn rains (from memory, not checked).
         */
        const val SEED_SPROUT_DAYS = 20f
        const val SEED_LIE_DAYS = 180f
        /**
         * Fruit-bearing weight of the trees per share of the ground under their crowns ([inflation.world.HexPlants.treeLight]),
         * kg/m²: the crop comes off the crowns, which close at a few kg/m² of trees, so it levels off where the wood does not.
         * At 13.7, with [OPEN_CROWN], a closed forest of 10 kg/m² bears as it did by its mass (some 200 kg/ha of mast where
         * every tree bears, before the year and the water; oak stands in Moravia bore 182-667 kg/ha of acorns, dry, in 2013:
         * Zeman et al. 2016, Acta Univ. Agric. Silvic. Mendel. Brun. 64:579).
         */
        const val TREE_BEARING = 13.7f
        /**
         * How much more an open-grown crown bears than one in closed forest, for the ground it covers: each crown bears
         * 1 + [OPEN_CROWN] x the share of the stand's most crown cover still open (1 - cover / (1 - GAP_SHARE)). Its crown
         * is in light all round and crops far more for its size. At 2.8 open woodland of 1.5 kg/m² of trees (cover some
         * 0.35) bears about what closed forest of 10 kg/m² does a hectare, as Spanish holm oak dehesas, managed, bore
         * 250-700 kg/ha (Gea-Izquierdo et al. 2006) against the Moravian stands' 182-667; an open crown about 2.5 times a
         * closed one. An estimate (docs/design/open-mast.md); 1.4 is the fallback if woodland boar run too high.
         */
        const val OPEN_CROWN = 2.8f
        /**
         * The share of the trees that bear food people and beasts eat on fine cell [i], by its climate on the lines world-gen
         * draws its kinds of country by, not by their labels (Olli 2026-11-18); null for none (an estimate, by the trees that
         * make them up; no measured shares were found): oak, beech, hazel and wild fruit in broadleaved and Mediterranean
         * woods and in open oak woodland; oak, elm and wild fruit among the alder, willow, ash and poplar of floodplain forest;
         * pistachio, wild almond and oak scattered on steppe and in scrub; little in conifer forest (a few stone pines and
         * hazel), none in alder swamp, mangrove or bog. Spruce, fir and larch seed feeds no one here. Each kind of country's
         * trees go with one group whose crops boom and bust together ([MastTrees]). Broadleaved and open woods at 0.3: in
         * Białowieża's strict reserve, the nearest to a natural lowland forest left in Central Europe, oak is 2-5% of the stems
         * among hornbeam, lime and spruce (Ann. For. Sci. 2018, doi 10.1007/s13595-018-0767-x, table 1); oak's larger
         * trees and the mid-Holocene's oak, hazel and later beech put the bearing share higher, a guess. Broadleaved woods at
         * 0.12 (was 0.3, 2026-12-30): with [TREE_BEARING] fitted to managed Moravian oak stands in a good year, 0.3 had the
         * temperate forest drop some 107 kg/ha of mast a year over all of it, where natural oak stands in Ukraine bore 23-54 kg/ha
         * in two years of counts, some 70% of it damaged (Forestry Studies 2023, doi 10.2478/fsmu-2023-0002). The Mediterranean
         * and dry oaks keep theirs: their acorns carried the record's densest foragers.
         */
        /** The share of the broadleaved woods' trees that bear mast or fruit ([foodTreesOf]). */
        const val TEMPERATE_BEARING = 0.12f
        fun foodTreesOf(climate: inflation.world.Climate, i: Int): Pair<MastTrees, Float>? {
            val ai = climate.aridity(i); val warm = climate.warmestMonthTemp(i); val cold = climate.coldestMonthTemp(i)
            return when {
                warm < 0f -> null
                warm < 10f -> MastTrees.CONIFER to 0.1f
                ai < 0.2f -> MastTrees.DRY to 0.3f
                ai < 0.45f -> MastTrees.DRY to 0.5f
                ai < 0.75f -> if (cold < 2f) MastTrees.TEMPERATE to TEMPERATE_BEARING else MastTrees.DRY to 1f
                cold < -6f -> MastTrees.CONIFER to 0.1f
                else -> MastTrees.TEMPERATE to TEMPERATE_BEARING
            }
        }
        /*
         * ([inflation.Tuning.rootsShare], 0.03.) Bulbs, corms, tubers and rhizomes to be dug, per kg/m² of herbs; days to replace them.
         * Edible underground storage organs in the southern Cape's shrublands, sampled at random, came to
         * 52-160 kg/ha fresh by kind of country (Singels 2013, thesis, Stellenbosch University), at 41-228 kcal/100 g fresh,
         * most of them corms at 170-230 (Singels et al. 2015, PeerJ PrePrints 3:e1573), some 1.9 kcal/g: 10-30 kcal/m². Counted
         * by their energy in kg of roots ([Nourishment.ROOTS], 2.5 kcal/g), 4-12 g/m² under 0.15-0.3 kg/m² of herbs, as
         * [ROOT_SEARCH_M2_PER_DAY] was fitted to the same ground. The Cape is among the
         * richest in bulbs there is, so this is a high mean; the plots are patchy (most under 200 kg/ha, hotspots over 3,000).
         */
        /** [softness]: the share of what it can hold the soil holds of water at which the ground is soft to dig, an estimate. */
        const val SOFT_SOIL = 0.3f
        /** Days the roots and bulbs beyond their ceiling ([rootsCeiling]) take to rot away, as a mean life; and the days over which the ceiling follows the herbs above. */
        const val ROOTS_DAYS = 180f
        /**
         * How fast bulbs and roots grow back, a year at the growing season's pace ([rootsRegrowth]): with the slow rest of
         * the year ([ROOTS_OFF_SEASON]) a patch dug down to little grows back about threefold a year and stands full again
         * in two or three. Corms and bulbs reach digging size in two to four years from seed or offset (from memory of the
         * record; no measured rate found). Ground left alone holds its ceiling and adds nothing: about a third of the
         * ceiling can be dug a year for long, at half of it standing, where the old fixed inflow gave some three ceilings a
         * year whatever was dug (mp0101: Mediterranean people ate a few percent of the roots made even at 8 times the
         * start). Fitted (rg0101 on w1202-1, 10 y): at 1, people fell 57% and roots left the bands' diet (1% of it); at 3,
         * 27%, roots 31%; fresh worlds started at 1 and 8 times the people came within 2-3 times of each other in 30 years,
         * from 8, the 1 times holding Mediterranean 140-190 a 1000 km², steppe 40-50, temperate forest 7-17.
         */
        const val ROOTS_GROWTH = 3f
        /** What ground left alone holds of bulbs and roots against [rootsCap]'s Cape-fitted share: the ceiling [rootsRegrowth] grows toward. */
        const val ROOTS_STAND = 1f
        /** Of the growing season's pace ([ROOTS_GROWTH]), the rest of the year's: as the old inflow's 0.5 against 3. */
        const val ROOTS_OFF_SEASON = 1f / 6f
        /** Seed and offsets from the plants round about, as a share of the ceiling added to the stock left ([rootsRegrowth]): a patch dug bare is not bare for good. */
        const val ROOTS_SEED = 0.05f
        /**
         * Days fallen mast lies on the ground before it sprouts or rots, as a mean life ([mast]). The oaks of the Near East and the
         * Mediterranean (holm, kermes, Tabor and cork oak), like the white oaks, have no dormancy: their acorns sprout with the
         * first rains after they fall, and a sprouted acorn's starch goes into its root. What the mice and jays do not take is so
         * mostly gone by midwinter: of holm oak acorns rodents handled, 1.3% were alive the next spring (Gómez, Puerta-Piñero and
         * Schupp 2008, Oecologia 155:529). Hazel and beech nuts keep longer on the ground. 50 is an estimate for that mix, no
         * measured mean life found; it was [ROOTS_DAYS] (180), which left mast lying through the spring. What a band gathers
         * in autumn and stores keeps as seed does ([Store.SEED]).
         */
        const val MAST_DAYS = 50f
        /** Dry, warm months ([dryMonths]) that make a full dry season for the bulbs ([bulbClimate]): a Mediterranean summer's three. */
        const val DRY_MONTHS_FULL = 3f
        /** How many times more bulbs open ground with a full dry season holds than the flat share ([bulbClimate]): fitted, so up to 7x on dry open steppe (flee1230 ab4: steppe people 4.5-15 -> 22-33 a 1000 km², forest unchanged). */
        const val BULB_DRY_OPEN = 6f
        /**
         * The fallen mast the rodents can cache, kg for each kg of rodents ([HexSmallLife.rodents]): wood mice and bank voles
         * carry acorns and beech nuts into burrows and larders through the autumn, a mouse of 25 g some hundreds of acorns of
         * a few grams (Jensen 1982 and later, from memory), so some 40 times its weight; an estimate. The share of the lying
         * mast within it keeps as the caches do ([CACHED_MAST_DAYS]), the rest rots over [MAST_DAYS]: there is no store of its
         * own: boar, bears and other rodents still eat the cached share (they dig up the caches), people do not find it
         * ([peopleMast]).
         */
        const val RODENT_CACHE = 40f
        /** Days, as a mean, the mast in the rodents' caches keeps: buried, dry and cool, much of it into the spring; an estimate. */
        const val CACHED_MAST_DAYS = 200f
        /**
         * Days, as a mean, the ripe mast takes to fall once the fruit season is over ([mastHanging]): oak, beech and hazel shed
         * their crop over some six to eight weeks of autumn, most of it in three or four (from memory, an estimate). Until
         * 2026-12-30 the mast fell as it grew, from midsummer on.
         */
        const val MAST_DROP_DAYS = 20f
        /** How far, °C, below its warmest month's usual warmth a month counts as a place's summer ([mastWeather]): about three months. */
        const val SUMMER_WINDOW_C = 2.5f
        /**
         * How strongly the mast follows the difference between the last two summers ([mastWeather]): the crop times e to this for
         * each °C. Set so the weather gives about half the crop's swing from year to year, the tree groups' draws the rest
         * ([inflation.world.Weather.MAST_CV]): at 1 the places' crops spread 0.75-1.13 in their log on w1202-1 and -3 (the
         * summers' difference some 0.9 °C), so 0.75 gives some 0.7, half the log variance of a stand's swing of 1.3 (mw1230); an
         * estimate (Kelly et al. 2013 give no one slope across genera).
         */
        const val MAST_DT = 0.75f
        /** The usual spread of the difference between two summers, °C (mw1230: 0.75-1.13 at [MAST_DT] 1, some 0.9). */
        const val SUMMER_DT_SD = 0.9f
        /** The most difference between two summers, °C, the mast follows ([mastWeather]): beyond it the crop is as at it. */
        const val SUMMER_DT_MOST = 3f
        /** Small finds a day in season: honey per kg/m² of shrubs (and trees) at full pollination, truffles and snails per kg/m² of herbs,
         * eggs per kg of birds; days they keep. */
        const val HONEY = 7e-8f
        const val TRUFFLES = 6e-5f
        const val SNAILS = 1.2e-6f
        const val EGGS = 0.01f
        /**
         * How fast snails breed back, a year ([snailsLive]): land snails lay tens to a hundred eggs a year and live two to
         * five, so a hard-gathered patch fills again in a few years (from memory of the record; no measured rate found).
         */
        const val SNAIL_GROWTH = 1f
        /** Snails from round about, as a share of the full number added to those left ([snailsRegrowth]): a patch gathered bare is not bare for good. */
        const val SNAIL_SEED = 0.05f
        /** The snails living at a place at their full number, in days of their full finding ([SNAILS], [snailsLive]): a year's, of which a season's are found. */
        const val SNAIL_STAND_DAYS = inflation.DAYS_PER_YEAR * 1f
        /** The share of their full number snails start at ([snailsLive]). */
        const val SNAILS_START = 0.7f
        /**
         * The share of its ripe grain a wild cereal stand must shed to sow next year's in full ([wildReseed]): wild wheat and
         * barley shatter, and a dense stand sheds far more than it needs, so only reaping most of it thins the next year's;
         * an estimate (no measured figure found). Next year's stand moves toward the climate's at [STAND_SHIFT] a year.
         */
        const val WILD_SEED_NEED = 0.2f
        const val FINDS_DAYS = 30f
        /** Starchy rhizomes of reed and reedmace in a marsh, kg/m² at their peak. */
        const val REED_ROOTS = 0.01f
        /**
         * Share of a place's food [s] can get at, given the share of it that is crag (slopes over 45%):
         * the crags keep all but the climbers off, which is what leaves the ibex its cliffs; the
         * meadows, plateaus and gentler slopes between them are open to any grazer. (It was reckoned
         * from a place's ruggedness, which in the mountains is high even where the pasture is good,
         * and kept grazers off two thirds of the uplands.)
         */
        fun access(s: Species, crag: Float): Float {
            val climber = s.climbing
            return 1f - (1f - min(1f, climber)) * crag.coerceIn(0f, 1f)
        }
    }
}

