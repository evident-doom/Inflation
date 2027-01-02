package inflation.world

import inflation.DAYS_PER_MONTH
import inflation.weeksIn
import inflation.Books
import inflation.Par
import inflation.StockName
import inflation.Stocks
import inflation.KgM2
import inflation.Tuning

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Plant life forms tracked on each place ([HexPlants]). Food, fodder, fuel and materials are drawn from these.
 * They grow by the water they transpire; the stands and ramps here only set where a new world's plants start
 * ([HexPlants.ceiling]) and the scales of cover and canopy.
 */
enum class LifeForm(
    /** A full stand in the best conditions, kg dry matter per m² (the scale of [HexPlants.canopy] and [HexPlants.groundCover]). */
    val maxBiomass: Float,
    /** Long-term soil moisture (0..1) below which the form cannot persist, and where it thrives. */
    val moistureMin: Float,
    val moistureFull: Float,
    /** Growing-season temperature (warmest month, °C) below which it cannot persist, and where it thrives. */
    val warmthMin: Float,
    val warmthFull: Float,
    /** Air temperature that kills it outright, °C. */
    val frostKill: Float,
) {
    HERB(0.6f, 0.05f, 0.35f, 4f, 12f, -45f),
    SHRUB(3f, 0.12f, 0.45f, 6f, 14f, -30f),
    TREE(25f, 0.3f, 0.7f, 10f, 16f, -25f),
}

/**
 * The plants of the places of [HexLand], on the averages of each place's cells:
 * herbs, shrubs and trees grow by the water they transpire ([HexHydrology.transpired]) and shed leaves and twigs as they
 * go, each taking its share of the light (trees first, then shrubs, then herbs) and of the soil water its roots reach;
 * seed comes from the place itself and its neighbours (the other half of its hex, the places
 * in the hexes around); frost, floods, ash and fire set them back. Grazing, browsing, rooting, trampling and
 * seed carried by animals are set by the ecology.
 */
class HexPlants(land: HexLand) : HexLandPart(land) {
    /** Degree-days above 5 °C a place has in a normal year, and so far this year (from the winter solstice). */
    @Transient val annualGdd = FloatArray(n) { p -> (0 until 12).sumOf { m -> (max(0f, hw.placeTemp(Place(p), m) - 5f) * Date.DAYS_PER_MONTH).toDouble() }.toFloat() }
    val gdd = FloatArray(n) { p -> degreeDaysBefore(Place(p), 5f) }
    /** Degree-days above [base] °C a place has had by the day the run starts on ([inflation.Tuning.startDay]), from the winter solstice, at its usual monthly warmth. */
    private fun degreeDaysBefore(place: Place, base: Float): Float {
        val start = tuning.startDay
        var sum = 0.0
        for (m in 0 until Date.MONTHS_PER_YEAR) {
            val days = min(Date.DAYS_PER_MONTH, start - m * Date.DAYS_PER_MONTH)
            if (days <= 0) break
            sum += (max(0f, hw.placeTemp(place, m) - base) * days).toDouble()
        }
        return sum.toFloat()
    }
    val herb = FloatArray(n); val shrub = FloatArray(n); val tree = FloatArray(n)
    val moisture = FloatArray(n) { p -> (mean(p) { world.climate.aridity(it) } / 1.5f).coerceIn(0f, 1f) }
    private val warmth = FloatArray(n) { p -> mean(p) { world.climate.warmestMonthTemp(it) } }
    val fertility = land.soilFertility.copyOf()
    val organicFertility = FloatArray(n)
    val litterfall = FloatArray(n)
    /**
     * Browse within an animal's reach at each place, kg/m² of the edible part: the leaves and shoots
     * the shrubs and trees put out (their growth and the leaves and twigs they renew each year), not
     * yet eaten or shed. Shoots last about a year, as the yearly renewal they come from.
     */
    val shrubShoots = FloatArray(n); val treeShoots = FloatArray(n)
    /** Whether the shoots have been set; a world saved before they were kept gets a year's worth from its plants. */
    private var shootsSet = false
    /**
     * What each place grows that plant-eaters eat, kg/m² a year, over about the last year: herbs at their palatable share
     * ([grassMade]), and the shoots put out in browsers' reach ([browseMade]). A plain mean of the steps since the run (or a
     * world saved before these were kept) began until [madeYears] reaches a year, then running at a year's memory. For the
     * plant-eaters' usual numbers ([inflation.ecology.HexFauna.foodScale]): how much food grows at a place, not how much stands.
     */
    val grassMade = FloatArray(n); val browseMade = FloatArray(n)
    /** The years [grassMade] and [browseMade] have gathered, up to 2. */
    var madeYears = 0f; private set
    /** Set by the ecology: browsing, grazing and rooting lately, kg/km²/day; seed carried by animals, 0..1; trampling. */
    val browsing = FloatArray(n); val grazing = FloatArray(n); val rooting = FloatArray(n); val animalSeed = FloatArray(n)
    private val trampling = FloatArray(n)
    /**
     * The share of each place people keep open of shrubs and trees ([keepOpen]: the ground cleared for their fields, set by
     * the ecology): no shrub or tree seedling takes there, so they come back on it only as it is let go.
     */
    val opened = FloatArray(n)
    /**
     * Weeks each place's shrubs and trees have gone short of water lately: a growing week in which the soil gave a form
     * under [DROUGHT_SUPPLY] of what the air took from its leaves counts one up, any other week counts [DROUGHT_RECOVERY]
     * down. Past [DROUGHT_WEEKS] the form dies back ([DROUGHT_DEATH_SHRUB], [DROUGHT_DEATH_TREE]).
     */
    val droughtShrub = FloatArray(n); val droughtTree = FloatArray(n)
    /**
     * Weeks of each place's ordinary dry season: the months of the normal year warm enough to grow (over 10 °C) with rain under
     * half the demand. The trees of a place are its own climate's, deep-rooted and shutting down through the summer drought it
     * always has (the oaks and pines of summer-dry country); they die back only of drought beyond it ([shortOfWater]).
     */
    @Transient val usualDryWeeks = FloatArray(n) { p -> mean(p) { i -> val c = world.climate
        (0 until 12).count { m -> c.monthlyTemp[m][i] > 10f && c.monthlyPrecip[m][i] < 0.5f * c.monthlyPet[m][i] }.toFloat() } * weeksIn(DAYS_PER_MONTH) }
    /**
     * Ground stepped on at each place, m² (see [tread]): the seedlings of shrubs and trees it kills. Trodden in the week's grazing
     * and counted, then cleared, in the next week's plant step (the plants grow before the animals feed).
     */
    private val trodden = FloatArray(n)
    /**
     * How green each place's forage is this week, 0..1: young growth in warm, moist weeks; dry or
     * dormant stuff in drought, heat and cold. Grazers get full nourishment from green forage and a
     * fraction from the rest (see [nourishment]).
     */
    val green = FloatArray(n)
    /**
     * The cured grass weathering where it stands: how much of the stand has fallen into the litter since
     * it last grew, kg/m² (new growth makes it good again), and how fresh the cured part still is, 0..1: 1 just cured, 0 leached to straw (see [inflation.Tuning.hayWeathering]).
     */
    val hayFallen = FloatArray(n); val hayFresh = FloatArray(n) { 1f }
    /**
     * The sward's leaf grazed at each place and not yet grown again, kg/m² ([grazeLeaf]): grazers bite the leaf first, the
     * best of the sward, and leave the stems; what grows next is leaf again. It thins the leaf they find ([leafLeft]), so the
     * more of them there are, the more of their diet is stem and the worse they are fed. (Without it what a kg of forage
     * was worth went by the season alone, and they left all of a week's grass and were as fed at three times their usual
     * numbers as at a third: bal14_1204, fed-limits.)
     */
    val leafGrazed = FloatArray(n)
    /**
     * Each place's warmest month, °C (normal); and from it how plants there are adapted: the warmth at which they start to grow
     * and over which they reach full growth, °C, and the share of the sward that is perennial.
     */
    @Transient private val warmest = FloatArray(n) { p -> (0 until 12).maxOf { hw.placeTemp(Place(p), it) } }
    @Transient private val growFrom = FloatArray(n) { p -> (warmest[p] - 20f).coerceIn(-2f, tuning.growFromC) }
    @Transient private val growSpan = FloatArray(n) { p -> (warmest[p] - 6f).coerceIn(6f, tuning.growSpanC) }
    @Transient val perennialShare = FloatArray(n) { p -> ((PERENNIAL_FULL_C + 4f - warmest[p]) / 4f).coerceIn(0f, 1f) }
    /**
     * Each place's coldest month, °C (normal): its plants stand frost down to [FROST_MARGIN] below it, as they grow by its
     * warmest ([frostKillC]).
     */
    @Transient private val coldest = FloatArray(n) { p -> (0 until 12).minOf { hw.placeTemp(Place(p), it) } }
    /**
     * The tick's mean warmth, °C, that kills [form] at place [p] outright: the form's own [LifeForm.frostKill], or colder where
     * the place's winters are, by [FROST_MARGIN] below its coldest month: larch and the steppe's perennial grasses stand winters
     * that would kill the trees and grass of a milder country.
     */
    private fun frostKillC(form: LifeForm, p: Place) = min(form.frostKill, coldest[p] - FROST_MARGIN)
    /** How far the warmth [t], °C, lets the plants of place [p] grow, 0..1, as they are adapted to it. */
    fun growthWarmth(p: Place, t: Float) = ((t - growFrom[p]) / growSpan[p]).coerceIn(0f, 1f) * if (t > 38f) 0.3f else 1f
    /**
     * How fast the grass of place [p] grows, 0..1, at warmth [season] (see [growthWarmth]) with the soil
     * [wet] (its water against what it holds), the annuals of it [cured] or not: the annuals grow with the
     * soil's water to where plants take it unstressed and not at all once cured; the perennials, by their
     * deep roots, until the soil is a quarter full; mixed as the place's sward is.
     */
    fun herbGrowth(p: Place, season: Float, wet: Float, cured: Boolean): Float {
        val annual = if (cured) 0f else season * (wet / HexHydrology.UNSTRESSED).coerceIn(0f, 1f)
        val perennial = season * (wet / PERENNIAL_UNSTRESSED).coerceIn(0f, 1f)
        return (1f - perennialShare[p]) * annual + perennialShare[p] * perennial
    }
    /** The grass has dried out and cured this season (it waits for rain to sprout again). */
    val cured = BooleanArray(n)
    /**
     * How green the open ground is, and the seeps: the hollows and stream sides ([HexHydrology.seepShare] of each place)
     * where the ground water comes out and keeps the turf wet while it flows, through a dry summer.
     * [green] is the two together.
     */
    private val greenOpen = FloatArray(n); val greenSeep = FloatArray(n)
    /** How green the turf of the wet valley floor is (see [HexHydrology.wetFloor]). */
    val greenWet = FloatArray(n)
    /** The same for the grass of the shaded slopes: how green it is, and whether it has cured. */
    val greenShade = FloatArray(n); private val curedShade = BooleanArray(n)

    /**
     * How far the grass of each place has grown on from leaf to stem and seed this year: degree-days above 0 °C it has
     * grown through since the winter solstice, or since it sprouted again after curing. Grasses run up to flower only
     * once a year, on lengthening days, so a sward that sprouts after midsummer stays leafy; one that has begun to run
     * up ripens on. Grazing and fire keep a sward leafy: what is eaten or burnt grows back as new leaf.
     */
    val grassAge = FloatArray(n) { p -> degreeDaysBefore(Place(p), 0f) }
    /** How ripe the grass of place [p] is, 0..1: leafy at 0, gone to stem and seed at 1 (see [grassAge]). */
    fun maturity(p: Place) = ((grassAge[p] - LEAFY_DD) / (RIPE_DD - LEAFY_DD)).coerceIn(0f, 1f)
    /**
     * How much of the forage in place [p] is fresh, leafy growth, 0..1: the part of the sward in leaf ([inLeaf]), or growing
     * ([green]), less as it ripens. A sward in leaf is green leaf however slowly it grows: young grass in a cool spring is as
     * digestible as in a warm one (above 80%, Ball et al. 2001, from memory). (It was [green] alone, how fast the sward
     * grows, so that slow spring growth read as stale forage and plant-eaters picked forage of 0.64-0.80 of fresh in
     * April-June: birth-limits, 2026-11-19.)
     */
    fun leafy(p: Place): Float { val w = wetGround(p); return w * leafyOn(p, true) + (1f - w) * leafyOn(p, false) }
    /**
     * [leafy] on place [p]'s wet ground ([wetGround]), or else on its dry slopes: as green as that ground's turf, as ripe as
     * the place's grass ([maturity]), but on the wet ground [WET_RIPENESS] as ripe.
     */
    fun leafyOn(p: Place, wet: Boolean): Float = leafyStanding(p, wet) * leafLeft(p)
    /** [leafyOn] as the season leaves the sward, before the grazers' bites ([leafGrazed]). */
    private fun leafyStanding(p: Place, wet: Boolean): Float {
        val g = if (wet) greenWetGround(p) else greenDryGround(p)
        return max(g, inLeaf(p)) * (1f - maturity(p) * (if (wet) WET_RIPENESS else 1f))
    }
    /** The leaf of place [p]'s sward as the season leaves it, kg/m²: its herbs as leafy as they stand ([leafyStanding]). */
    private fun leafMass(p: Place): Float { val w = wetGround(p); return herb[p] * (w * leafyStanding(p, true) + (1f - w) * leafyStanding(p, false)) }
    /** The share of place [p]'s sward's leaf the grazers have left ([leafGrazed]), 0..1. */
    fun leafLeft(p: Place): Float { val g = leafGrazed[p]; if (!(g > 0f)) return 1f; val m = leafMass(p); return if (m > 1e-6f) (1f - g / m).coerceIn(0f, 1f) else 0f }
    /** Grazers took [kgM2] of place [p]'s herbs: of its leaf first, as far as there is leaf ([leafGrazed]). */
    fun grazeLeaf(p: Place, kgM2: Float) { if (kgM2 > 0f) leafGrazed[p] = min(leafMass(p), leafGrazed[p] + kgM2) }
    /** [nourishment] of forage as leafy as [leafy] ([leafyOn]). */
    fun nourishmentOf(p: Place, leafy: Float): Float { val dry = dryNourishment(p); return dry + (1f - dry) * leafy }
    /** The share of place [p] that is wet ground, its seeps and its wet valley floor, where the turf greens on ground water. */
    fun wetGround(p: Place) = hydro.seepShare[p] + hydro.wetFloor(p)
    /** How green the wet ground's turf is ([wetGround]): the seeps' and the wet floor's together. */
    fun greenWetGround(p: Place): Float {
        val wf = hydro.wetFloor(p); return (hydro.seepShare[p] * greenSeep[p] + wf * greenWet[p]) / (hydro.seepShare[p] + wf)
    }
    /** How green the dry ground's grass is, the sunny and the shaded slopes' together ([green] is it and [greenWetGround] by their shares). */
    fun greenDryGround(p: Place): Float { val s = land.slopeShade[p]; return (1 - s) * greenOpen[p] + s * greenShade[p] }

    /**
     * Nourishment per kg of forage in place [p] this week, against fresh growth: about two thirds when just dry, dormant or
     * ripe, falling toward straw's as the cured grass weathers ([hayFresh]): the lean end of a dry season or a winter.
     */
    fun nourishment(p: Place): Float = nourishmentOf(p, leafy(p))
    /** [nourishment] with no leafy growth in it: the cured forage's, by how weathered it is ([hayFresh]). */
    fun dryNourishment(p: Place) = tuning.strawValue + (tuning.dryValue - tuning.strawValue) * hayFresh[p]

    /** Volcanic ash lying on each place, mm (set from the eruptions each week). */
    val ash = FloatArray(n)

    /** Share of each place worn by paths, 0..1. */
    val trails = FloatArray(n)
    private var treeSeed = FloatArray(n); private var shrubSeed = FloatArray(n)
    internal var stepCount = 0

    init {
        for (p in land.places) {
            herb[p] = ceiling(LifeForm.HERB, p) * 0.8f
            shrub[p] = ceiling(LifeForm.SHRUB, p) * 0.8f
            tree[p] = ceiling(LifeForm.TREE, p) * 0.8f
        }
        seedSources()
    }

    /**
     * Share of each place's ground in glades, 0..1: of its ground open to the sky between the trees' crowns ([treeLight]), the
     * part gathered into openings wide enough to lie in full sun; the rest lies scattered between the crowns, in their shade
     * much of the day. It is how unevenly the woods stand: none, an even, thin wood; all the open ground, groves and open
     * glades. Fire opens glades where it kills trees ([HexFires.burn]), and so do trees that fall where hooves and browsers
     * keep their saplings down; new crowns close the open ground where its light is, the glades as far as their seedlings
     * come through the herds that feed there ([closeGlades]); it never falls below the gaps old trees leave as they fall,
     * or the crags ([gladeFloor]). A new world's glades are as dry country has them ([startGlade]). One number
     * for a place's mosaic, which keeps the plants one stock each: the rules that bend sharply on cover read the place as its
     * glades and its wood ([understoryLight], [HexFires], [overCover]).
     */
    val glade = FloatArray(n) { p -> startGlade(Place(p)) }
    /**
     * What opened and closed each place's glades over the last step, shares of its ground a year, for the reports: trees fallen
     * whose gaps the herds kept open, fire, and crowns closing them ([closeGlades], [burntOpen]).
     */
    @Transient val gladeFell = FloatArray(n); @Transient val gladeBurnt = FloatArray(n); @Transient val gladeClosed = FloatArray(n)
    @Transient private var stepYears = 1f
    /** Whether the glades have been set; a world saved before they were kept gets its first guess on its own trees ([startGlade]) at its first step. */
    private var gladeSet = false
    /**
     * Place [p]'s glades in a new world, with no history of fire or herds to have shaped them: of its open ground, as much as
     * its climate is dry ([moisture]; none where it is wet through). Dry woods stand in clumps and groves with open grass between
     * (the tree-grass mosaics of savanna and steppe woodland, Scholes and Archer 1997, from memory); wet ones close evenly.
     * A first guess the fires and herds then work on, at least the [gladeFloor].
     */
    private fun startGlade(p: Place): Float {
        val crowns = treeLight(p)
        return max(gladeFloor(p, crowns), (1f - crowns) * (1f - moisture[p]).coerceIn(0f, 1f))
    }
    /**
     * The least of place [p]'s ground in glades where the trees' crowns cover [crowns] of it: the gaps fallen trees open in a
     * stand, [GAP_SHARE] of its own ground, and the crags (slopes over 45%, [HexLand.crag]) as far as they lie open; never more
     * than the open ground.
     */
    fun gladeFloor(p: Place, crowns: Float): Float =
        min(1f - crowns, max(crowns * GAP_SHARE / (1f - GAP_SHARE), land.crag[p] * (1f - crowns)))
    /**
     * Opens and closes place [p]'s glades over a step of [years], as its crowns spread or thin from [before] to [after] (shares
     * of its ground), under herds that trod [trodRate] of the ground in a seedling's [SEEDLING_YEARS] and browsed [browsed]
     * of the shoots ([step]). The herds walk where they feed, on the herbs and shrubs, so they tread the glades as much more
     * than the ground at large as the understory there is thicker ([gladeUnderstory]); the browsers take the same share of
     * every shoot wherever it stands. A seedling comes through where hoof and mouth spare it ([seedlingsLive]), and better
     * in the scrub of the glades ([NURSE]), where hooves do not go and browsers reach it through the thorns only in part.
     * - Old trees fall, [GAP_FALL] of the crowns a year: a gap is open, lit ground like a glade, and fills again from the
     *   saplings in it as far as they come through; the rest is left open and joins the glades.
     * - New crowns take the open ground where its light is, the glades by their share of the light reaching it
     *   ([understoryLight]), as far as seedlings come through there; the rest spreads into the openings between crowns.
     *   Thinning (drought, frost) opens the ground between crowns and leaves the glades as they were.
     * - The crowns cannot stand in glades the herds hold open: where these leave too little ground, the trees are cut back to
     *   the rest ([crownsAt]), what dies falling to the litter. Then the glades are kept within their floor and the open ground.
     * Without herds the glades close to their floor; under them they open as far as the trees' falling and the seedlings that
     * come through balance, and close again as scrub grows up in them and shelters the young trees, unless the browsers
     * keep the scrub down too: the herds' hold on the shape of the woods (the shifting mosaics of grazed wood pasture, Olff et al.
     * 1999, Vera 2000, from memory; how far it held in Europe's prehistoric woods is disputed).
     */
    private fun closeGlades(p: Place, before: Float, after: Float, years: Float, trodRate: Float, browsed: Float) {
        val g = gladeArea(p); val m = gladeUnderstory(p)
        val scrub = if (g > 1e-6f) min(1f, shrub[p] * m / g / 2f) else 0f
        val live = (1f - scrub) * seedlingsLive(trodRate * (if (g > 1e-6f) m / g else 1f), browsed) + scrub * seedlingsLive(0f, browsed * (1f - NURSE))
        val fell = before * GAP_FALL * years * (1f - live)
        val g0 = glade[p] + fell
        glade[p] = g0; gladeFell[p] = fell / years; gladeBurnt[p] = 0f
        if (after > before) {
            val lit = understoryLight(p, before)
            if (lit > 1e-6f) glade[p] -= (after - before) * min(glade[p], 1f - before) / lit * live
        }
        glade[p] = max(glade[p], gladeFloor(p, after)).coerceAtMost(1f)
        if (after > 1f - glade[p]) { tree[p] = min(tree[p], crownsAt(1f - glade[p])); glade[p] = max(glade[p], gladeFloor(p, treeLight(p))) }
        glade[p] = glade[p].coerceAtMost(1f - treeLight(p))
        gladeClosed[p] = max(0f, g0 - glade[p]) / years
    }
    /** Share of tree and shrub seedlings that live where [trodRate] of the ground is trodden over their growing years and [browsed] of the shoots eaten ([step]). */
    private fun seedlingsLive(trodRate: Float, browsed: Float) = exp(-trodRate) * (1f - 0.9f * min(1f, browsed))
    /** The tree biomass, kg/m², whose crowns cover [share] of the ground ([treeLight]); any where it is beyond their reach. */
    private fun crownsAt(share: Float): Float =
        if (share >= 1f - GAP_SHARE) Float.MAX_VALUE else -TREE_CLOSED_KG * ln(1f - max(0f, share) / (1f - GAP_SHARE))
    /** Share of place [p]'s ground in glades ([glade], within its open ground). */
    fun gladeArea(p: Place) = gladeArea(p, treeLight(p))
    /** [gladeArea], given the crowns' share [trees] ([treeLight]) at [p]: for a reader that has it already. */
    fun gladeArea(p: Place, trees: Float) = min(glade[p], 1f - trees)
    /** Share of place [p]'s shrubs and herbs that grow in its glades: they grow where the light is ([understoryLight]). */
    fun gladeUnderstory(p: Place): Float = gladeUnderstory(p, treeLight(p))
    /** [gladeUnderstory], given the crowns' share [trees] ([treeLight]) at [p]. */
    fun gladeUnderstory(p: Place, trees: Float): Float { val lit = understoryLight(p, trees); return if (lit > 1e-6f) min(1f, gladeArea(p, trees) / lit) else 0f }
    /**
     * The mean of [f] of the cover over place [p] read as its glades and its wood, for a rule that bends sharply on cover
     * (a kind's liking for thickets or the open, say): the trees stand in the wood, the shrubs lie where they grow
     * ([gladeUnderstory]). An even wood gives [f] of [cover]; groves and glades each their own.
     */
    inline fun overCover(p: Place, f: (Float) -> Float): Float {
        val t = treeLight(p); val g = gladeArea(p, t); val m = gladeUnderstory(p, t); val w = 1f - g
        val inGlades = if (g > 0f) min(1f, shrub[p] * m / g / 2f) else 0f
        val inWood = if (w > 0f) min(1f, (t + shrub[p] * (1f - m) / 2f) / w) else 0f
        return g * f(inGlades) + w * f(inWood)
    }
    /** Fire at place [p] killed trees whose crowns covered [before] of it: the ground it opened is glade. */
    internal fun burntOpen(p: Place, before: Float) {
        val after = treeLight(p); val g0 = glade[p]
        glade[p] = (glade[p] + max(0f, before - after)).coerceIn(gladeFloor(p, after), 1f - after)
        gladeBurnt[p] += max(0f, glade[p] - g0) / stepYears
    }

    fun biomass(p: Place) = herb[p] + shrub[p] + tree[p]
    /**
     * The share of place [p]'s ground under the trees' crowns, as the labels, the cover and the animals read it: the crowns
     * the light reads ([treeLight]). (It was the trees' mass against 10 kg/m², a second measure of the same crowns: a stand
     * of 2 kg/m² was a fifth canopy to the labels and over two fifths crowns to the light, so that a sixth of the land with
     * crowns over 0.15 was called steppe: steppe-trees, 2026-11-20.)
     */
    fun canopy(p: Place) = treeLight(p)
    /**
     * The share of the light at place [p] the trees' leaves take, which is the share of its ground under their crowns (the
     * crowns let little through; the rest of the ground is open to the sky): a stand's leaf mass levels off once its crowns
     * close, so the light it takes grows with its mass only while it is young ([TREE_CLOSED_KG]); the wood it lays on after
     * does not add to it.
     */
    fun treeLight(p: Place) = (1f - GAP_SHARE) * (1f - exp(-tree[p] / TREE_CLOSED_KG))
    /**
     * The shares of the light at place [p] taken by the leaves of its herbs, shrubs and trees, into [out] in that order (the
     * rest falls on bare ground): the trees' crowns first ([treeLight]), then the shrubs on the ground open to the sky between
     * them, standing over the herbs, then the herbs in leaf in what light is left, each by Beer's law on its leaf area
     * ([LIGHT_K]). The shrubs and herbs grow where the light is, so their leaf area is that of their mass on the open ground,
     * not spread over the ground the crowns shade. (Spread under the crowns as dim light, a sparse understory's few leaves
     * took a ninth of what they take in the open, and closed forest's shrubs starved to 0.03 kg/m²: plants-final-ab3.) What each takes
     * is its share of the water the place gives to the air ([HexHydrology.step]). (With shrubs and herbs as one layer split by
     * leaf area, a sparse shrub stand's few leaves lost to the sward's many and shrubs died out everywhere: plants-final-ab.)
     */
    fun lightShares(p: Place, out: FloatArray) {
        val trees = treeLight(p)
        out[0] = herbLight(p, trees); out[1] = shrubLight(p, trees); out[2] = treeShade(p, trees)
    }
    /**
     * The light reaching the ground open between the crowns at place [p] where they cover [trees] of it: full in its glades
     * ([glade]); in the openings scattered between crowns, as much as the wood about them is open (a clumped stand takes less
     * of the light than an even one of the same crowns: the clumping of canopy radiation models, Nilson 1971, from memory).
     */
    internal fun understoryLight(p: Place, trees: Float): Float { val open = 1f - trees; val g = min(glade[p], open); return g + (open - g) * open }
    /** The light the trees' crowns take at [p] where they cover [trees] of it: their own ground's, and the side light they keep off the openings between them. */
    private fun treeShade(p: Place, trees: Float) = 1f - understoryLight(p, trees)
    /**
     * Leaf area of place [p]'s shrubs, and of its herbs in leaf ([inLeaf]), on the [open] share of its ground they stand on:
     * the herbs on at least [HERB_SWARD] kg/m² of it (see there).
     */
    private fun shrubLeaf(p: Place, open: Float) = SHRUB_LAI_MAX * (1f - exp(-shrub[p] / open / SHRUB_CLOSED_KG))
    private fun herbLeaf(p: Place, open: Float) = HERB_LAI_PER_KG * max(herb[p] / open, HERB_SWARD) * max(green[p], inLeaf(p))
    /**
     * The share of place [p]'s sward in leaf, 0..1: all of it in growing weather, but for the annuals that have cured (their
     * perennials stay in leaf). [green] says how fast the sward grows; this, how much of it has leaves out to take the light,
     * however slowly it grows in the cool of spring.
     */
    private fun inLeaf(p: Place): Float {
        if (growthWarmth(p, warmth[p]) <= 0f) return 0f
        val shaded = land.slopeShade[p]
        return (1 - shaded) * (if (cured[p]) perennialShare[p] else 1f) + shaded * (if (curedShade[p]) perennialShare[p] else 1f)
    }
    /**
     * How far place [p]'s sward draws the top soil's water under the bare gaps between its tufts ([HexHydrology]'s layers):
     * as far as it is in leaf ([inLeaf]), where any herbs stand.
     */
    internal fun swardActive(p: Place): Float = if (herb[p] > 0f) inLeaf(p) else 0f
    /** The light the shrubs take on the ground open between the trees' crowns (their [trees] share), and the herbs under the shrubs. */
    private fun shrubLight(p: Place, trees: Float) = understoryLight(p, trees) * (1f - exp(-LIGHT_K * shrubLeaf(p, 1f - trees)))
    private fun herbLight(p: Place, trees: Float) = (understoryLight(p, trees) - shrubLight(p, trees)) * (1f - exp(-LIGHT_K * herbLeaf(p, 1f - trees)))
    /**
     * Cover to hide in at place [p], 0..1: scrub and forest, the mean of its glades' and its wood's ([overCover]), each full at
     * most. (One reading of the whole place filled the glades with the wood's cover: a wood with a fifth of it glade was
     * cover through and through once its crowns closed.) The rules that read it bend evenly on it (sight, going, a chase's
     * room, wind), so the mean is theirs; one that bends sharply reads [overCover] itself.
     */
    fun cover(p: Place) = overCover(p) { it }
    /**
     * Cover on the ground at place [p], 0..1, that small game hides in: standing grass and herbs (full at their most) and scrub,
     * the mean of its glades' and its wood's as for [cover]; fire and grazing take it off.
     */
    fun groundCover(p: Place): Float {
        val t = treeLight(p); val g = gladeArea(p, t); val m = gladeUnderstory(p, t); val w = 1f - g
        val under = herb[p] / LifeForm.HERB.maxBiomass + shrub[p] / 2f
        return (if (g > 0f) g * min(1f, under * m / g) else 0f) + (if (w > 0f) w * min(1f, under * (1f - m) / w) else 0f)
    }

    /**
     * The stand of [form] place [p]'s climate and soil would once have carried: only where a new world's plants start
     * from, and for the diagnostics; the plants grow by their water, not toward it.
     */
    fun ceiling(form: LifeForm, p: Place): Float {
        val m = ((moisture[p] - form.moistureMin) / (form.moistureFull - form.moistureMin)).coerceIn(0f, 1f)
        val t = ((warmth[p] - form.warmthMin) / (form.warmthFull - form.warmthMin)).coerceIn(0f, 1f)
        val soilF = soilOpen(p)
        val wetFactor = when (form) {
            LifeForm.HERB -> 1f
            LifeForm.SHRUB -> 1f - 0.6f * land.waterlogged[p]
            LifeForm.TREE -> 1f - 0.95f * land.waterlogged[p]
        }
        // (Shrubs and trees grow only off the ground kept open: [opened].)
        val woody = if (form == LifeForm.HERB) 1f else 1f - opened[p]
        val open = form.maxBiomass * m * t * soilF * wetFactor * woody
        // The wet valley floor grows on its own soil: moist from the water table and as fertile as its alluvium.
        val wf = hydro.wetFloor(p); if (wf <= 0f) return open
        val floor = form.maxBiomass * t * soilFloor(p)
        if (form == LifeForm.HERB) return (1f - wf) * open + wf * floor
        // Woody plants root down to the water table there (the poplar, willow and tamarisk of the gallery
        // forests along rivers in dry country), except where it stands so near the surface that the soil is
        // sodden: there they drown and the floor is wet meadow and reed.
        val rooted = max(0f, wf - hydro.saturatedFloor(p))
        return (1f - wf) * open + rooted * floor * wetFactor * woody
    }

    /**
     * People keep [share] of place [p] open of shrubs and trees ([opened]): ground newly cleared, beyond what was open, has
     * its shrubs and trees cut, and their shoots with them, as their share of the woody ground left. Returns what was cut,
     * kg/m², for the caller to leave lying (felled and burnt or left to rot where it fell, as clearing for the first
     * fields was). Less open than before cuts nothing: the woods come back by their own growth.
     */
    fun keepOpen(p: Place, share: Float): KgM2 {
        val was = opened[p]; opened[p] = share.coerceIn(0f, 1f)
        if (opened[p] <= was) return KgM2.ZERO
        val f = (opened[p] - was) / (1f - was).coerceAtLeast(1e-6f)
        shrubShoots[p] *= 1f - f; treeShoots[p] *= 1f - f
        return consume(p, LifeForm.SHRUB, KgM2(f * shrub[p]), ShrubPart.CLEARED) + consume(p, LifeForm.TREE, KgM2(f * tree[p]))
    }

    /** How much the soil of place [p]'s open ground lets plants grow, 0.3 to 1: its fertility and its organic matter's ([ceiling]). */
    private fun soilOpen(p: Place) = 0.3f + 0.7f * min(1f, fertility[p] + organicFertility[p])
    /** The same on its wet valley floor, of its alluvium ([HexLand.floorFertility]). */
    private fun soilFloor(p: Place) = 0.3f + 0.7f * min(1f, land.floorFertility[p] + organicFertility[p])
    /**
     * How much place [p]'s soil lets what is sown there grow, 0.3 to 1: its open ground's and its wet valley floor's ([soilOpen],
     * [soilFloor]) by their shares, as the plants' ceilings have them. The one soil the plants and the fields both grow on.
     */
    fun soil(p: Place): Float { val wf = hydro.wetFloor(p); return (1f - wf) * soilOpen(p) + wf * soilFloor(p) }

    /** Takes up to [want] of the plants of [form] at [p]; returns what was taken. */
    fun consume(p: Place, form: LifeForm, want: KgM2, shrubPart: ShrubPart = ShrubPart.TAKEN_OTHERWISE): KgM2 {
        val b = when (form) { LifeForm.HERB -> herb; LifeForm.SHRUB -> shrub; LifeForm.TREE -> tree }
        val taken = min(b[p], max(0f, want.v)); val before = b[p]; b[p] -= taken
        if (form == LifeForm.SHRUB) shrubNote(shrubPart, p, before)
        // (A bite under half a float's step off a big stand leaves it as it was: food made from nothing, for the books.)
        land.books?.leak(Books.Stuff.MATTER, Books.ROUNDING, (taken - (before - b[p]).toDouble()) * land.areaM2[p])
        return KgM2(taken)
    }

    fun trample(p: Place, intensity: Float) { trampling[p] += intensity }

    /**
     * Records [km] walked at place [p] by [heads] animals of [massKg] each: the ground their feet come down on, m². Each
     * stride sets all four feet down once, on as much ground as carries the animal's weight at a hoof's usual pressure
     * on the ground ([HOOF_KPA]); strides lengthen with size as legs do ([STRIDE_M] at 50 kg, as the cube root of mass).
     * (Grown shrubs and trees stand above the hooves and are walked round: only their seedlings are trodden, see [step].)
     */
    fun tread(p: Place, heads: Float, massKg: Float, km: Float) {
        if (heads <= 0f || km <= 0f) return
        val feetM2 = massKg * 9.81f / (HOOF_KPA * 1000f)
        val strideM = STRIDE_M * Math.cbrt(massKg / 50.0).toFloat()
        val m2 = heads * km * 1000f / strideM * feetM2
        trodden[p] += m2
        shrubBook?.let { it[ShrubPart.entries.size].add(m2.toDouble()) }
    }

    /** Browse at [p], kg/m². (Never below nothing: worlds saved before [eatBrowse] kept its floor may hold shoots a rounding below it.) */
    fun browse(p: Place) = max(0f, shrubShoots[p]) + max(0f, treeShoots[p])

    /**
     * For shrubDiag=true (a report): the shrubs' kg gained or lost by each process ([SHRUB_PARTS]) since it was last read,
     * summed over the map.
     */
    @delegate:Transient val shrubBook: Array<java.util.concurrent.atomic.DoubleAdder>? by lazy {
        if (land.diagnostics.shrubDiag) Array(ShrubPart.entries.size + 1) { java.util.concurrent.atomic.DoubleAdder() } else null }
    private fun shrubNote(part: ShrubPart, p: Place, before: Float) { shrubBook?.let { it[part.ordinal].add(((shrub[p] - before) * land.areaM2[p]).toDouble()) } }

    /** Eats up to [want] of the browse at [p], shrubs and trees alike; what was eaten comes off the plants too. */
    fun eatBrowse(p: Place, want: KgM2): KgM2 {
        val all = browse(p)
        if (all <= 0f || want.v <= 0f) return KgM2.ZERO
        val x = min(want.v, all)
        val s = x * max(0f, shrubShoots[p]) / all; val t = x - s
        // (Eaten bare, the shares' rounding can take a hair more than is there: bare is nothing.)
        shrubShoots[p] = max(0f, shrubShoots[p] - s); treeShoots[p] = max(0f, treeShoots[p] - t)
        return consume(p, LifeForm.SHRUB, KgM2(s), shrubPart = ShrubPart.BROWSED) + consume(p, LifeForm.TREE, KgM2(t))
    }

    /**
     * The step's terms for every place ([step]): its length in years ([years]), the moisture's memory over it ([memory]), the
     * share of the shoots it keeps ([shootsKept]), its weight in [grassMade] and [browseMade] ([madeWeight]), its length
     * against [SET_AT_DAYS] ([perSet]) with the plants' warming over it ([warmUp]) and what frost leaves ([frostKept]), whether
     * the days are lengthening, and with the audit on, the [books] of what grew, burnt and fell into the litter.
     */
    private class StepTerms(
        val years: Float, val memory: Float, val shootsKept: Float, val madeWeight: Float,
        val perSet: Float, val warmUp: Float, val frostKept: Float, val lengthening: Boolean, val books: StepBooks?,
    )

    /** The audit's books of what the plants grew, what burnt and what fell into the litter, kg ([Books]). */
    private class StepBooks(books: Books) {
        val grew = books.adder(Books.Stuff.MATTER, "plants grew")
        val burnt = books.adder(Books.Stuff.MATTER, "burnt")
        val fell = books.adder(Books.Stuff.MATTER, "litterfall (to the litter)")
    }

    /** A step of the plants: the season's warmth summed, the step's terms ([stepTerms]), the fires spread, then each place grows ([growPlace]). */
    internal fun step(weather: Weather) {
        for (p in land.places) {
            if (weather.date.month == 0 && weather.date.dayOfMonth <= days) { gdd[p] = 0f; grassAge[p] = 0f }
            gdd[p] += max(0f, weather.temperature[p] - 5f) * days
        }
        val k = stepTerms(weather)
        fire.spread(weather, k.years)
        Par.forEach("plants: step", n) { i -> growPlace(Place(i), weather, k) }
    }

    /** The step's [StepTerms]; with the seed sources renewed when due, and the shoots and glades of a world saved before they were kept set. */
    private fun stepTerms(weather: Weather): StepTerms {
        val years = Date.years(days); stepYears = years
        val memory = 1 - exp(-days / 360f)
        // (Seed sources afresh every [SEED_SOURCE_DAYS], at any tick length.)
        if (stepCount++ % max(1, (SEED_SOURCE_DAYS / days).toInt()) == 0) seedSources()
        if (!shootsSet) {
            for (p in land.places) {
                shrubShoots[p] = land.palatable[p] * SHRUB_IN_REACH * SHRUB_BROWSE * SHRUB_RENEWAL * shrub[p]
                treeShoots[p] = land.palatable[p] * TREE_IN_REACH * TREE_RENEWAL * tree[p]
            }
            shootsSet = true
        }
        if (!gladeSet) { for (p in land.places) glade[p] = startGlade(p); gladeSet = true }
        val shootsKept = exp(-years)
        // (The weight of this step in [grassMade] and [browseMade]: a plain mean over their first year, then a year's memory.)
        val madeWeight = years / min(1f, madeYears + years)
        madeYears = min(2f, madeYears + years)
        // (The rules set as a share a tick at [SET_AT_DAYS] a tick, as a rate a day: the same at that tick, and as much in
        // a month at any other. The plants' warmth rises halfway to a warmer tick's in one; frost and floods take their share.)
        val perSet = days / SET_AT_DAYS
        val warmUp = 1f - 0.5f.pow(perSet)
        val frostKept = 0.3f.pow(perSet)
        val lengthening = weather.date.dayOfYear < Date.DAYS_PER_YEAR / 2
        return StepTerms(years, memory, shootsKept, madeWeight, perSet, warmUp, frostKept, lengthening, land.books?.let { StepBooks(it) })
    }

    /**
     * Place [p]'s step: its moisture and warmth follow the weather, its grass cures and greens ([greenUp]), its shrubs and trees
     * ([growWoody]) and herbs ([growHerbs]) grow, ash, frost, floods and the rain on bare ground take their toll ([weatherSoil]),
     * and what burnt, fell and was trampled is booked ([shedAndBurn]).
     */
    private fun growPlace(p: Place, weather: Weather, k: StepTerms) {
        val before = biomass(p)
        val t = weather.temperature[p]
        val wet = hydro.soil[p] / hydro.soilCap[p]
        moisture[p] += (((1 - land.slopeShade[p]) * hydro.soil[p] + land.slopeShade[p] * hydro.soilShade[p]) / hydro.soilCap[p] - moisture[p]) * k.memory
        warmth[p] = if (t > warmth[p]) warmth[p] + (t - warmth[p]) * k.warmUp else warmth[p] + (t - warmth[p]) * k.memory * 0.1f
        // Plants are adapted to their place: where summers are cool they grow fully at less warmth (alpine
        // grasses at 5-10 °C); where summers are hot they need the usual warmth.
        val season = growthWarmth(p, t)
        val soaked = weather.rain(p.i) >= GERMINATION_MM
        // The seeps grow as long as the ground water flows, whatever the weather brings.
        val seepGrowth = season * hydro.seeping(p)
        // So does the turf of the wet valley floor, as far as the water table under it lies within its roots' reach:
        // when the river falls in a drought, the table under the floodplain falls with it and the meadows brown.
        val wetShare = hydro.wetFloor(p)
        val wetGrowth = season * (1f - hydro.floorTableM(p) / HexHydrology.TURF_REACH_M).coerceIn(0f, 1f)
        val sprout = greenUp(p, t, wet, season, weather.rain(p.i) > 0f, soaked, wetShare, seepGrowth, wetGrowth, k.lengthening)
        val rooted = 1f - exp(-rooting[p] / ROOT_SCALE)
        // (The light each form's leaves take, under the crowns as they stood before this step's growth.)
        val crowns = treeLight(p); val herbs = herbLight(p, crowns)
        var grew = growWoody(p, t, season, soaked, wetShare, rooted, crowns, k)
        grew += growHerbs(p, season, wetShare, seepGrowth, wetGrowth, rooted, herbs, k)
        weatherSoil(p, t, weather, k)
        shedAndBurn(p, before, grew, sprout, k)
    }

    /**
     * Place [p]'s grass cures and greens again with the weather ([t] °C, the soil [wet], growing [season], whether it [rained]
     * or [soaked]), on its sunny and shady slopes, its seeps ([seepGrowth]) and its wet valley floor ([wetShare], [wetGrowth]);
     * its age is counted while the days are [lengthening] or it is past leafy. Returns its growth sprouted fresh on moist soil
     * (for the young growth of a burn, [shedAndBurn]).
     */
    private fun greenUp(p: Place, t: Float, wet: Float, season: Float, rained: Boolean, soaked: Boolean, wetShare: Float,
                        seepGrowth: Float, wetGrowth: Float, lengthening: Boolean): Float {
        val water0 = (wet / HexHydrology.UNSTRESSED).coerceIn(0f, 1f)
        val waterShade = (hydro.soilShade[p] / hydro.soilCap[p] / HexHydrology.UNSTRESSED).coerceIn(0f, 1f)
        // Grass that dries out in growing weather sets seed and cures to straw where it stands; it greens
        // again when rain wets the soil enough to sprout it: a soaking rain ([GERMINATION_MM] in the week), or any
        // rain on soil moist enough to keep the seedlings (as moist as the grass cured at). So do the annual grasses
        // of hot, dry summers. Where summers are cool the sward is perennial: deep roots keep it growing until the
        // soil is a quarter full, it browns as the soil dries further and greens again with the next rain, without
        // curing for the year.
        val wasCured = cured[p]
        if (season > 0f && water0 < 0.5f) cured[p] = true else if ((rained && water0 >= 0.5f) || soaked) cured[p] = false
        if (wasCured && !cured[p]) grassAge[p] = 0f
        else if (!cured[p] && (lengthening || grassAge[p] >= LEAFY_DD)) grassAge[p] += max(0f, t) * days
        // (Grazing, kg/km² a day, against the grass standing, kg/m².)
        if (herb[p] > 0f) grassAge[p] *= 1f - (grazing[p] * days * 1e-6f / herb[p]).coerceIn(0f, 1f)
        if (season > 0f && waterShade < 0.5f) curedShade[p] = true else if ((rained && waterShade >= 0.5f) || soaked) curedShade[p] = false
        val shaded = land.slopeShade[p]
        val sunnyGrowth = herbGrowth(p, season, wet, cured[p])
        val shadyGrowth = herbGrowth(p, season, hydro.soilShade[p] / hydro.soilCap[p], curedShade[p])
        val openShare = 1f - hydro.seepShare[p] - wetShare
        // Greenness follows growth, with a lag: a flush takes some weeks to come and to cure.
        // After a fire the burn greens up with young growth, rich forage, when the soil is moist enough to sprout
        // it (the burnt straw no longer holds it back): a burn in the dry season stays black until the rain.
        val sprout = herbGrowth(p, season, wet, false)
        val sproutShade = herbGrowth(p, season, hydro.soilShade[p] / hydro.soilCap[p], false)
        greenOpen[p] += (min(1f, sunnyGrowth + FLUSH * fire.burnt[p] * sprout) - greenOpen[p]) * GREEN_RATE
        greenShade[p] += (min(1f, shadyGrowth + FLUSH * fire.burnt[p] * sproutShade) - greenShade[p]) * GREEN_RATE
        greenSeep[p] += (seepGrowth - greenSeep[p]) * GREEN_RATE
        greenWet[p] += (wetGrowth - greenWet[p]) * GREEN_RATE
        green[p] = openShare * ((1 - shaded) * greenOpen[p] + shaded * greenShade[p]) + hydro.seepShare[p] * greenSeep[p] + wetShare * greenWet[p]
        return sprout
    }

    /**
     * Place [p]'s shrubs and trees grow by the water they transpired, and take as seedlings in a soaking rain ([soaked]) where
     * hooves and browsers spare them, die back in drought, and put out the shoots the browsers eat; in the cold ([t] °C out of
     * [season]) the deciduous leaves fall. [crowns]: the light the trees' crowns took before they grew. Returns what they grew, kg/m².
     */
    private fun growWoody(p: Place, t: Float, season: Float, soaked: Boolean, wetShare: Float, rooted: Float, crowns: Float, k: StepTerms): Float {
        val years = k.years
        // The share of the shoots in reach the browsers take, of all that befalls them (eaten, or shed in their time,
        // [shootsKept]): where the browsers eat most of what grows, the saplings' leaders and the seedlings go with it;
        // where a lush wood grows more than they can eat, most come through. (It was a fixed kg/km² a day, saturated at
        // a deer or so a km², so that any browsers at all held the woods' young back as hard as many: 2026-11-19.)
        val eatenB = browsing[p] * days * 1e-6f
        val browsed = if (eatenB > 0f) eatenB / (eatenB + browse(p) * (1f - k.shootsKept)) else 0f
        val young = 1f - min(1f, tree[p] / YOUNG_STAND_KG)
        val treeSeedHere = max(treeSeed[p], 0.5f * animalSeed[p]) * (1f + 1.5f * rooted)
        val shrubSeedHere = max(shrubSeed[p], animalSeed[p]) * (1f + 1.5f * rooted)
        // Hooves kill the seedlings they come down on: a seedling lives if no hoof falls on its spot in the years it
        // takes to grow up out of their way, the share of the ground stepped on in a year being last week's at its rate.
        val trodRate = (trodden[p] / land.areaM2[p] / years * SEEDLING_YEARS).let { if (it.isNaN()) 0f else it }
        val trod = exp(-trodRate)
        // (The residents' treading is a tick's walking, set once a step: it falls again each tick of the step, [HexLand.lastTick].)
        if (land.lastTick) trodden[p] = 0f
        // The plants grow by the water they transpired ([HexHydrology.transpired]), at [WUE_KG_PER_MM], in growing weather
        // and as the soil feeds them: no ceiling but the light their leaves take and the water. (The warmth is in the
        // water already: the air takes more of it the warmer it is. Below the plants' growing warmth they grow nothing.)
        val trees = treeShade(p, crowns); val shrubs = shrubLight(p, crowns)
        val growing = if (season > 0f) 1f else 0f
        val made = WUE_KG_PER_MM * growing * soil(p)
        // Woody roots reach the water table under the wet valley floor where it is not sodden: there the shrubs and
        // trees transpire as much as the air takes, whatever the weather (the gallery forests of dry country).
        val table = hydro.demandMm[p] * max(0f, wetShare - hydro.saturatedFloor(p))
        val woody = 1f - opened[p]
        // Seedlings of shrubs and trees take only in a soaking rain in growing weather on a wet top soil, and live through
        // their first dry season as far as the deep soil holds water for their roots, and hooves and browsers spare them:
        // a stand comes up in the wet years.
        val topFill = hydro.soilTop[p] / hydro.topCap(p)
        val deepFill = (hydro.soil[p] - hydro.soilTop[p]) / (hydro.soilCap[p] - hydro.topCap(p))
        val sprouting = if (season > 0f && soaked && topFill >= HexHydrology.UNSTRESSED)
            season * (deepFill / HexHydrology.UNSTRESSED).coerceIn(0f, 1f) * woody * trod else 0f
        var grew = 0f
        val gTree = made * (hydro.transpired[LifeForm.TREE.ordinal][p] + table * trees) * (1f - 0.95f * land.waterlogged[p]) * (1 - 0.8f * browsed * young) +
            ESTABLISH_TREE * sprouting * treeSeedHere * (1 - 0.9f * browsed)
        val treeShort = shortOfWater(droughtTree, p, trees, hydro.transpired[LifeForm.TREE.ordinal][p] + table * trees, season, days, usualDryWeeks[p])
        grew += growBy(tree, p, gTree, TREE_RENEWAL * years)
        tree[p] *= 1f - treeShort * DROUGHT_DEATH_TREE * weeksIn(days)
        closeGlades(p, crowns, treeLight(p), years, trodRate, browsed)
        val sGrow = shrub[p]
        // (What the browsers eat of a grown stand comes off it ([eatBrowse]), and with it the leaves it would have grown on.)
        val gShrub = made * (hydro.transpired[LifeForm.SHRUB.ordinal][p] + table * shrubs) * (1f - 0.6f * land.waterlogged[p]) +
            ESTABLISH_SHRUB * sprouting * shrubSeedHere * (1 - 0.8f * browsed)
        val shrubShort = shortOfWater(droughtShrub, p, shrubs, hydro.transpired[LifeForm.SHRUB.ordinal][p] + table * shrubs, season, days)
        grew += growBy(shrub, p, gShrub, SHRUB_RENEWAL * years)
        shrubNote(if (shrub[p] >= sGrow) ShrubPart.GREW else ShrubPart.DIED_BACK, p, sGrow)
        val sDry = shrub[p]; shrub[p] *= 1f - shrubShort * DROUGHT_DEATH_SHRUB * weeksIn(days); shrubNote(ShrubPart.DROUGHT, p, sDry)
        // New shoots: what the woody plants grew (their new leaves and twigs, which the old ones are shed against).
        shrubShoots[p] = shrubShoots[p] * k.shootsKept + land.palatable[p] * SHRUB_IN_REACH * SHRUB_BROWSE * gShrub
        treeShoots[p] = treeShoots[p] * k.shootsKept + land.palatable[p] * TREE_IN_REACH * gTree
        browseMade[p] += (land.palatable[p] * (SHRUB_IN_REACH * SHRUB_BROWSE * gShrub + TREE_IN_REACH * gTree) / years - browseMade[p]) * k.madeWeight
        // In the cold the deciduous leaves fall: through the winter only twigs and buds are left to browse.
        // (Where winters are mild enough to grow on, the leaves stay, as on the evergreen scrub of the south.)
        if (tuning.leafFall > 0f && season <= 0f && t < growFrom[p]) { val kept = exp(-tuning.leafFall * years); shrubShoots[p] *= kept; treeShoots[p] *= kept }
        return grew
    }

    /**
     * Place [p]'s herbs grow by the water they transpired, on its open ground, its seeps ([seepGrowth]) and its wet valley floor
     * ([wetShare], [wetGrowth]), taking [herbs] of the light there; then its cured grass weathers ([weatherHay]). Returns what
     * they grew, kg/m².
     */
    private fun growHerbs(p: Place, season: Float, wetShare: Float, seepGrowth: Float, wetGrowth: Float, rooted: Float, herbs: Float, k: StepTerms): Float {
        val herb0 = herb[p]
        val shaded = land.slopeShade[p]
        val growing = if (season > 0f) 1f else 0f
        val openShare = 1f - hydro.seepShare[p] - wetShare
        // The herbs of the open ground transpire from its soil while they grow (the annuals not once cured); those of the
        // seeps and the wet valley floor as far as their water flows ([seepGrowth], [wetGrowth], warmth in them). The seeps
        // and the sodden floor are open meadow, a closed sward in full light ([MEADOW_LAI]): no shrub or tree stands there
        // (they drown), so the woods of the rest of the place do not shade it.
        val active = (1 - shaded) * (if (cured[p]) perennialShare[p] else 1f) + shaded * (if (curedShade[p]) perennialShare[p] else 1f)
        val sodden = min(wetShare, hydro.saturatedFloor(p))
        val meadow = 1f - exp(-LIGHT_K * max(herbLeaf(p, 1f), MEADOW_LAI))
        val herbWater = openShare * growing * active * hydro.transpired[LifeForm.HERB.ordinal][p] +
            hydro.demandMm[p] * (meadow * (hydro.seepShare[p] * seepGrowth + sodden * wetGrowth) + herbs * (wetShare - sodden) * wetGrowth)
        val gHerb = WUE_KG_PER_MM * soil(p) * herbWater * (1f - 0.2f * rooted)
        grassMade[p] += (land.palatable[p] * gHerb / k.years - grassMade[p]) * k.madeWeight
        // Green leaves are renewed as they grow, the old shed to the litter.
        val grew = growBy(herb, p, gHerb, HERB_RENEWAL * k.years * green[p])
        // (What grows is leaf: it makes good the leaf the grazers took, and no more of it was grazed than stands.)
        if (leafGrazed[p] > 0f) leafGrazed[p] = min(max(0f, leafGrazed[p] - max(0f, gHerb)), leafMass(p))
        weatherHay(p, max(0f, herb[p] - herb0), k.years)
        return grew
    }

    /**
     * Cured grass weathers where it stands: the dead stems break and fall into the litter, and what
     * stands is leached of its protein, week by week, until rain sprouts it again. New growth ([grown], kg/m²) makes
     * good what fell, and freshens the stand by its share of it.
     */
    private fun weatherHay(p: Place, grown: Float, years: Float) {
        hayFallen[p] = max(0f, hayFallen[p] - grown)
        if (tuning.hayWeathering > 0f) {
            val kept = exp(-tuning.hayWeathering * (1f + tuning.shadeLitter * canopy(p)) * years)
            val fell = herb[p] * (1f - green[p]) * (1f - kept)
            herb[p] -= fell; hayFallen[p] += fell
            hayFresh[p] = if (herb[p] > 1e-6f) ((herb[p] - grown).coerceAtLeast(0f) * hayFresh[p] * kept + grown) / herb[p] else 1f
        }
    }

    /**
     * What befalls place [p]'s plants and soil from outside at [t] °C: ash smothers the plants and enriches the soil, frost and
     * floods kill back ([frostAndFlood]), the soil's fertility comes back to its own, and the rain washes it off bare slopes.
     */
    private fun weatherSoil(p: Place, t: Float, weather: Weather, k: StepTerms) {
        val years = k.years
        // Ash smothers the low plants and scorches leaves; as it weathers it enriches the soil.
        if (ash[p] > 1f) {
            val sAsh = shrub[p]
            val smother = years * inflation.DAYS_PER_YEAR / ASH_SMOTHER_DAYS
            herb[p] *= exp(-ash[p] / ASH_SMOTHER_MM * smother); shrub[p] *= exp(-ash[p] / (4f * ASH_SMOTHER_MM) * smother)
            shrubNote(ShrubPart.ASH, p, sAsh)
            fertility[p] = min(1f, fertility[p] + ASH_FERTILITY * ash[p] * years)
        }
        frostAndFlood(p, t, k.frostKept, k.perSet)
        fertility[p] += (land.soilFertility[p] - fertility[p]) * years / SOIL_RECOVERY_YEARS
        val cover = min(1f, herb[p] / 0.3f + shrub[p] + canopy(p))
        val bare = (1f - cover) * (1f - cover)
        // (On the rain a week, whatever the tick: [EROSION] is set against 50 mm a week.)
        if (bare > 0.01f) fertility[p] *= 1f - min(0.5f, EROSION * bare * weather.precipitation[p] / weeksIn(days) / 50f * land.slope[p] / 0.2f * years)
    }

    /**
     * Place [p]'s fire burns ([fire]), its losses since [before] (kg/m², with [grew] grown) fall into the litter and are booked,
     * the herds trample it ([trample]), and a burn's young growth ([sprout]) matures.
     */
    private fun shedAndBurn(p: Place, before: Float, grew: Float, sprout: Float, k: StepTerms) {
        val sFire = shrub[p]
        val burned = if (fire.burning[p] > 0f) fire.burn(p, fire.burning[p]) else 0f
        shrubNote(ShrubPart.FIRE, p, sFire)
        // What the plants lost (died back, weathered, frosted, drowned, smothered: all but the fire's) falls into the
        // litter, and so do the leaves, stems and roots they renew: production beyond the stand's net growth, shed as it is made.
        val fell = max(0f, before - biomass(p) - burned + grew)
        // (Over a step of several ticks it adds up for the soil, which takes it in once a step: [HexLand.firstTick].)
        litterfall[p] = if (land.firstTick) fell else litterfall[p] + fell
        k.books?.let { b ->
            val m2 = land.areaM2[p].toDouble()
            b.grew.add(grew * m2); b.burnt.add(-burned * m2); b.fell.add(-fell * m2)
        }
        trample(p, k.years, k.perSet, k.books?.fell)
        // The young growth matures as it grows, over [FLUSH_WEEKS] of full growth; the black scar itself fades over years.
        if (fire.burnt[p] > 0f) fire.burnt[p] = max(0f, fire.burnt[p] * exp(-sprout * weeksIn(days) / FLUSH_WEEKS) - 0.4f * k.years)
    }

    /**
     * Frost kills back what its form cannot stand at [t] °C there ([frostKillC]) ([frostKept] of it left, a tick's share of [SET_AT_DAYS]' 0.3), and
     * floods drown what grows on the floodplain share of place [p] (as much a day, [perSet] the tick's days against [SET_AT_DAYS]).
     */
    private fun frostAndFlood(p: Place, t: Float, frostKept: Float, perSet: Float) {
        if (t < frostKillC(LifeForm.HERB, p)) herb[p] *= frostKept
        if (t < frostKillC(LifeForm.SHRUB, p)) { val s0 = shrub[p]; shrub[p] *= frostKept; shrubNote(ShrubPart.FROST, p, s0) }
        if (t < frostKillC(LifeForm.TREE, p)) tree[p] *= frostKept
        // Floods drown what grows on the floodplain share of the place.
        val f = hydro.flood[p]; val fs = land.floodShare[p]
        if (f > 1f) { val s0 = shrub[p]; herb[p] *= (1f - 0.5f * fs).pow(perSet); shrub[p] *= (1f - 0.1f * fs).pow(perSet); shrubNote(ShrubPart.FLOOD, p, s0) }
        if (f > 3f) tree[p] *= (1f - 0.03f * fs).pow(perSet)
    }

    /** Trampling, spread over place [p]: a herd beats down a share of it, wearing trails that fade over [years] where none walk. */
    private fun trample(p: Place, years: Float, perSet: Float, fellBook: java.util.concurrent.atomic.DoubleAdder?) {
        val tr = trampling[p] / land.areaKm2[p]
        if (tr > 0f) {
            val h0 = herb[p]
            // (As much beaten down a day at any tick: [inflation.Tuning.trampleHerb] is a [SET_AT_DAYS] tick's.)
            herb[p] *= exp(-tuning.trampleHerb * tr * perSet)
            val beaten = h0 - herb[p]
            // (What is beaten down falls into the litter.)
            litterfall[p] += beaten; fellBook?.add(-beaten * land.areaM2[p].toDouble())
            trails[p] = min(1f, trails[p] + TRAIL_WEAR * tr * (1f - trails[p]))
            // (The residents' week of trampling, set once a step, beats down each tick of it: [HexLand.lastTick].)
            if (land.lastTick) trampling[p] = 0f
        } else if (trails[p] > 0f) trails[p] = max(0f, trails[p] - TRAIL_FADE * years)
    }

    /**
     * Counts place [p]'s weeks of drought for a woody form ([droughtShrub], [droughtTree]) over a tick of [days]: the form's
     * leaves take [light] of the light, so the air asks that share of the demand of them, and the soil gave [got] mm.
     * Returns 1 when the form has gone short past [DROUGHT_WEEKS] and the [usual] weeks of its place's dry season (it dies
     * back this tick), else 0. (The trees bore no dry season at all: on grassy ground in humid country with three or four dry
     * months they died back every summer and the grass held it, 16% of the land; steppe-trees, bypass-ab, 2026-11-20.)
     */
    private fun shortOfWater(weeks: FloatArray, p: Place, light: Float, got: Float, season: Float, days: Int, usual: Float = 0f): Float {
        val asked = hydro.demandMm[p] * light
        val short = season > 0f && asked > 1e-4f && got < DROUGHT_SUPPLY * asked
        weeks[p] = if (short) weeks[p] + weeksIn(days) else max(0f, weeks[p] - DROUGHT_RECOVERY * weeksIn(days))
        return if (weeks[p] > DROUGHT_WEEKS + usual) 1f else 0f
    }

    /**
     * Adds [g] kg/m² of new growth to stand [b] at place [p] and sheds [shed] of it (a share) to the litter. Returns the growth,
     * kg/m² (what is shed is counted with the plants' other losses).
     */
    private fun growBy(b: FloatArray, p: Place, g: Float, shed: Float): Float {
        val add = max(0f, g)
        b[p] = max(0f, (b[p] + add) * (1f - min(1f, shed)))
        return add
    }

    /** Names the plants' stocks: herbs, shrubs and trees. */
    internal fun listStocks(stocks: Stocks) {
        stocks.within(StockName.PLANTS) { for ((name, a) in listOf(StockName.HERBS to herb, StockName.SHRUBS to shrub, StockName.TREES to tree)) stocks.perM2(name, a, land.areaM2) }
    }

    /** Seed for trees and shrubs: from the place itself, and half as much from its neighbours. */
    private fun seedSources() {
        val t = FloatArray(n) { min(1f, tree[it] / 5f) }; val s = FloatArray(n) { min(1f, shrub[it] / 1f) }
        treeSeed = FloatArray(n) { p -> max(t[p], 0.5f * (land.neighbours[p].maxOfOrNull { t[it] } ?: 0f)) }
        shrubSeed = FloatArray(n) { p -> max(s[p], 0.5f * (land.neighbours[p].maxOfOrNull { s[it] } ?: 0f)) }
    }

    companion object {
        /**
         * Pressure an ungulate's hooves put on the ground standing, kPa: about 50-80 for deer and sheep, 150-250 for
         * cattle (from memory of soil-compaction studies; not checked against a source).
         */
        const val HOOF_KPA = 100f
        /** A 50 kg ungulate's walking stride, m (from memory: deer and sheep walk at about a metre a stride). */
        const val STRIDE_M = 1f
        /**
         * Years a shrub or tree seedling takes to grow up out of the way of hooves (from memory: a few years for
         * shrubs on good ground; not checked against a source).
         */
        const val SEEDLING_YEARS = 3f
        /**
         * The tick length, days, at which the rules once taken as a share a tick were set (frost, floods, trampling, the plants'
         * warmth rising): they go as a rate a day, the same as before at this tick.
         */
        const val SET_AT_DAYS = 6f
        /** How often the seed sources of shrubs and trees are worked out afresh, days (every 5 ticks of 6 days, before). */
        const val SEED_SOURCE_DAYS = 30f
        /**
         * How far below its coldest month's mean a place's plants stand a tick's mean warmth before frost kills them, °C
         * ([frostKillC]): a winter's cold spells run some 10-20 °C below its mean month (an estimate, from memory).
         */
        const val FROST_MARGIN = 15f
        /** What changes the shrubs, for shrubDiag (see [shrubBook]). */
        val SHRUB_PARTS: List<String> get() = ShrubPart.entries.map { it.label }
        /**
         * Perennial swards: wholly so where the warmest month is at most this, °C (annuals wholly where it is
         * 4 °C warmer); the share of what the soil holds down to which their deep roots keep them growing.
         */
        const val PERENNIAL_FULL_C = 18f
        const val PERENNIAL_UNSTRESSED = 0.25f
        /**
         * Rain in a week that sprouts cured annual grass again, mm: the seed of Mediterranean and steppe annuals
         * germinates after the first soaking autumn rain of about 20 mm (a "germination rain").
         */
        const val GERMINATION_MM = 20f
        /** Light extinction of a stand's leaves (Beer's law): about 0.5 for most canopies (Monsi & Saeki 1953, from memory). */
        const val LIGHT_K = 0.5f
        /**
         * Leaf area per kg/m² of green herbs (their specific leaf area, about 20 m² a kg). A guess to source.
         */
        const val HERB_LAI_PER_KG = 20f
        /**
         * A shrub stand's leaf area: young and sparse shrubs are mostly leaf, a closed thicket mostly wood, so its leaf area
         * levels off at [SHRUB_LAI_MAX] as the stand thickens past [SHRUB_CLOSED_KG] kg/m² (it was 1.3 per kg throughout, a
         * sixth of the stand leaf: then a sparse stand grew too little on its few leaves to make good what it shed, and
         * shrubs died out everywhere over 25 years, plants-final-ab2). Guesses to source (maquis leaf area some 2-4).
         */
        const val SHRUB_LAI_MAX = 3f
        const val SHRUB_CLOSED_KG = 1f
        /** Share of shrubs' and trees' standing mass renewed as leaves and twigs a year (as shed into the litter). */
        const val SHRUB_RENEWAL = 0.2f
        const val TREE_RENEWAL = 0.04f
        /** Share of the green herbs renewed as leaves a year (shed to the litter as new leaves grow); a guess to source. */
        const val HERB_RENEWAL = 1f
        /**
         * Aboveground dry matter grown per mm transpired, kg/m², on the best soil ([soil] scales it down to 0.3 of it): crops
         * reach some 5 g/m² a mm (wheat's 55 kg/ha per mm of water used beyond soil evaporation, Sadras & Angus 2006, from
         * memory); dryland range grows some 0.3-0.6 g/m² per mm of rain (Le Houérou, from memory) with a third to a half of it
         * transpired, 1-2 g. At 1.2 g the woods could not hold their stands against their shedding (water-eval-ab, 2026-11-19).
         */
        const val WUE_KG_PER_MM = 0.002f
        /** The tree stand, kg/m², whose crowns take 1-1/e of the light ([treeLight]): young stands close their canopy at a few kg. A guess to source. */
        const val TREE_CLOSED_KG = 3f
        /**
         * Share of even a closed forest's ground open to the sky in gaps where old trees have fallen, where its shrubs and
         * herbs grow in full light ([treeLight], [lightShares]): about a tenth of old-growth broadleaf forest (Runkle 1982, Ecology 63:1533, from memory). Without
         * it the understory of closed forest starved toward nothing (meadow-ab: temperate forest shrubs 1.34 -> 0.22 kg/m²
         * in 10 years and still falling).
         */
        const val GAP_SHARE = 0.1f
        /**
         * Share of a stand's crowns that fall a year, opening gaps ([closeGlades]): about 1% of old-growth broadleaf forest's
         * ground a year (Runkle 1982, from memory), a turnover of some hundred years.
         */
        const val GAP_FALL = 0.01f
        /**
         * Share of the browsing a tree seedling in scrub is spared ([closeGlades]): the herds walk round thickets, and thorny
         * shrubs (blackthorn, hawthorn, rose, juniper) keep browsers off the young oaks and ashes growing up through them, the
         * way groves come back on grazed pasture (associational resistance; Olff et al. 1999, Vera 2000, from memory). An estimate.
         */
        const val NURSE = 0.7f
        /**
         * The sward's leaf, kg/m², that greens wherever the ground does whatever was grazed or weathered off it: the perennials'
         * tillers sprout from their crowns and roots, the annuals from the seed in the soil, so a sward's leaf area in a green
         * spell is not set by the dead stand left standing. Its mass grows from the water as all growth does ([herbLeaf]). A
         * guess: a steppe sward's green leaf area in spring of about 1 (to source).
         */
        const val HERB_SWARD = 0.06f
        /**
         * Leaf area of the closed sward of wet meadows, seeps and sodden valley floors (a guess to source: closed grass and sedge
         * swards stand at a leaf area of some 3-6). Floodplain meadows of the Ob stand up to 1.45 kg/m² above ground in the
         * sedge hollows (Water 15:1083, 2023, abstract); hay meadows some 0.3-1 kg/m² (from memory).
         */
        const val MEADOW_LAI = 3f
        /**
         * Seedlings of shrubs and trees that take in one soaking rain ([GERMINATION_MM]) of growing weather on a wet soil, under
         * a full seed rain, kg/m²: some few a year in a wet year, none in a dry one. Guesses to source.
         */
        const val ESTABLISH_SHRUB = 0.005f
        const val ESTABLISH_TREE = 0.008f
        /**
         * Woody drought: a growing week in which the soil gives a form under this share of what the air asks of its leaves
         * counts as short of water; past [DROUGHT_WEEKS] of them (each other week taking [DROUGHT_RECOVERY] off) the form
         * dies back by [DROUGHT_DEATH_SHRUB] or [DROUGHT_DEATH_TREE] a week, to the litter. Guesses to source against the die-offs of
         * dwarf shrubs in Negev and Sahel droughts.
         */
        const val DROUGHT_SUPPLY = 0.2f
        const val DROUGHT_WEEKS = 8f
        const val DROUGHT_RECOVERY = 0.5f
        const val DROUGHT_DEATH_SHRUB = 0.015f
        const val DROUGHT_DEATH_TREE = 0.005f
        /** A stand of trees, kg/m², grown out of the reach of browsers (below it, browsing holds the young trees back). */
        const val YOUNG_STAND_KG = 5f
        /** Share of trees' new growth within a browser's reach (saplings and low boughs). */
        const val TREE_IN_REACH = 0.03f
        /**
         * Share of shrubs' new growth within a browser's reach: the maquis, the thickets of the woodland edge and the scrub
         * stand some 1-4 m, and a deer reaches some 1.5-2 m, a goat standing on its hind legs a little more (from memory);
         * about half. With all of it counted, the woodlands grew some 60-75 g/m² of browse a year, two to five times the
         * current year's twigs and leaves in reach that browsed woods are measured to grow, and the browsers lacked for none.
         */
        const val SHRUB_IN_REACH = 0.5f
        /**
         * Share of shrubs' new growth that is browse at all: the current year's shoots and soft leaves of the kinds browsers
         * eat, not the tough, resinous evergreen leaves of the maquis, the thorny and the bitter (an estimate; the place's
         * palatable share is the herbs'). With all of it counted, woods grew some 100 g/m² of browse in reach a year
         * against some 10-50 that browsed woods are measured to (from memory), and the small browsers stood at twice their
         * record's densities. At 0.4 the deer, elk and elephants, which live mostly on browse, crashed; at 0.65 the small
         * kinds came down by a third and the elk held.
         */
        const val SHRUB_BROWSE = 0.65f
        /**
         * Degree-days above 0 °C of growth over which a grass sward stays leafy, and by which it has gone to stem and seed and
         * is worth no more than cured grass ([grassAge]). Leafy until the stems start to run up: barley and wheat, both grasses
         * of the steppe, reach stem elongation at 490-660 °C·d (Montana State University Extension, "Using growing degree
         * days to predict plant stages", from Saskatchewan crop trials). Then digestibility falls by a third to a half of a
         * percentage point a day from over 80% to below 50% (Ball et al. 2001, "Understanding forage quality", American
         * Farm Bureau): some 75 days, at the 15 °C or so of the late spring and early summer it falls in, about 1100 °C·d.
         */
        const val LEAFY_DD = 550f
        const val RIPE_DD = 1650f
        /**
         * How ripe the turf of the wet ground ([wetGround]: seeps, the wet valley floor) is against the place's grass
         * ([maturity]): turf on ground water never dries off, and keeps putting up new leafy tillers after it has flowered, as
         * the grazed lawns by water stay green and short through a dry summer. A rough estimate, one ripeness to the place
         * (its slopes'). (At the full ripeness the wet floor's forage was worth what the slopes' was: hippos at 0.56-0.60 in
         * autumn on turf 0.62-0.73 green against the slopes' 0.23-0.66, ground1130.)
         */
        const val WET_RIPENESS = 0.5f
        /** Weekly share by which greenness follows growth. */
        const val GREEN_RATE = 0.3f
        /** How green a fresh burn turns in growing weather, per share burnt. */
        const val FLUSH = 1.5f
        /**
         * Weeks of full growth over which a burn's young regrowth matures and loses its edge as forage (to 1/e): grazers
         * favour fresh burns for one to a few months (from memory: tallgrass prairie and African savanna studies).
         */
        const val FLUSH_WEEKS = 8f
        /** Ash depth that smothers most of the herb layer within weeks, mm; fertility added per mm of ash a year as it weathers. */
        const val ASH_SMOTHER_MM = 50f
        const val ASH_FERTILITY = 0.002f
        /**
         * Days over which [ASH_SMOTHER_MM] of ash takes the herbs down to 1/e (the shrubs at four times the depth): ten weeks
         * of seven days, as first written in weeks of the old 365-day year (52 a year over 10); in days, so the calendar's
         * 6-day week does not change it.
         */
        const val ASH_SMOTHER_DAYS = 70f
        /**
         * Rooting, kg/km²/day, at which most of the ground is churned: wild boar at a few a km², digging most of a kilo a
         * day each, turn over about a tenth of the ground in a year (8-11% of a Pannonian oak forest's floor a year:
         * Drimaj et al. 2025, Eur. J. Wildl. Res. 71, 10.1007/s10344-025-01994-5; the boar's density there not given).
         */
        const val ROOT_SCALE = 30f
        /** How fast trampling wears a path (per unit of trampling, slowing as the path deepens), and how fast an unused one fades, per year. */
        const val TRAIL_WEAR = 0.3f
        const val TRAIL_FADE = 1f
        /** Years over which soil fertility returns most of the way to its natural level. */
        const val SOIL_RECOVERY_YEARS = 50f
        /**
         * Share of the topsoil's fertility lost in a year from bare ground on a 1-in-5 slope under
         * 50 mm of rain a week (from memory; bare hillsides lose cm of soil a decade).
         */
        const val EROSION = 0.05f
    }
}

/** What changes the shrubs, for shrubDiag ([HexPlants.shrubBook]); [label] is its line in the report. */
enum class ShrubPart(val label: String) {
    GREW("grew"), DIED_BACK("shed more than it grew"), DROUGHT("died of drought"), BROWSED("browsed"), FROST("frost"), FLOOD("flood"), ASH("ash"), FIRE("fire"),
    TAKEN_OTHERWISE("taken otherwise (small life, fruit, curing, people)"), CLEARED("cleared for fields")
}

