package inflation.world

import inflation.drawUnit
import inflation.Stream
import inflation.Config

import kotlin.math.max
import kotlin.math.min

/** Fires on the places of [HexLand]: a fire burns a share of a place and spreads to neighbouring places, more readily downwind. */
class HexFires(land: HexLand) : HexLandPart(land) {
    /** Share of each place burnt lately, fading over a few years; share burning this step. */
    val burnt = FloatArray(n)
    val burning = FloatArray(n)
    /**
     * Share of each place burnt over the whole step, for the slow parts that take it in once a step (animals caught in the
     * fire): a step of several ticks adds up its ticks' fires, at most all of it ([HexLand.firstTick]). At one tick a step, [burning].
     */
    @Transient val stepBurning = FloatArray(n)
    /**
     * Share of each place burnt over all the ticks of the step being taken, for the parts that take the step whole after its
     * ticks (the groups; [settleStep]): the land hands each tick over as a step of one, so [stepBurning] held only the last
     * tick's fires, and bands' burns, lit in a step's first tick, never reached them (step811: their fire deaths 2.07 a 1000
     * a year weekly, 0.01 at 30 days, with as many fires set).
     */
    @Transient private val wholeBurning = FloatArray(n)
    /** Fires this step: the place each started in and the km² it burned. */
    val fires = ArrayList<Fire>()
    /** For the yearly report ([yearReport]): fires bands set, those that took, and km² burnt by theirs and by the rest. */
    @Transient private var setYear = 0
    @Transient private var tookYear = 0
    @Transient private var peopleKm2Year = 0.0
    @Transient private var wildKm2Year = 0.0

    /**
     * The dry fuel at place [p], kg/m²: its herbs and half its shrubs (their fine twigs and dead wood). What grazers eat comes off
     * the herbs ([HexPlants.consume]), so the fuel falls with it. (It was cut by a further 1-exp(-grazing/5 kg/km² a day), up to
     * 80%, shrubs too: saturated at a few grazers a km², it held scrub with fuel enough under the threshold wherever goats
     * stood, and under 0.06% of the land burnt a year: fire-ab, 2026-11-19.)
     */
    private fun fuel(p: Place) = plants.herb[p] + 0.5f * plants.shrub[p]
    /**
     * Place [p]'s fuel lies where its herbs and shrubs grow, in its glades thicker than in its wood ([HexPlants.gladeUnderstory]):
     * kg/m² of its glades' ground, and of its wood's.
     */
    private fun gladeFuel(p: Place): Float { val g = plants.gladeArea(p); return if (g > 0f) fuel(p) * plants.gladeUnderstory(p) / g else 0f }
    private fun woodFuel(p: Place): Float { val g = plants.gladeArea(p); return if (g < 1f) fuel(p) * (1f - plants.gladeUnderstory(p)) / (1f - g) else 0f }
    /** The fuel at place [p] in the parts thick enough to carry a fire ([BURNS_KG]), kg/m² of the whole place. */
    private fun burnable(p: Place): Float {
        val g = plants.gladeArea(p); val gf = gladeFuel(p); val wf = woodFuel(p)
        return (if (gf >= BURNS_KG) g * gf else 0f) + (if (wf >= BURNS_KG) (1f - g) * wf else 0f)
    }
    /** Share of a part with [fuel] kg/m² a fire burns: most of it where it is thick with dry grass, a little where sparse. */
    private fun partBurns(fuel: Float) = if (fuel < BURNS_KG) 0f else (0.1f + 0.6f * min(1f, fuel / 1.5f)).coerceAtMost(0.7f)

    /**
     * Whether place [p] would burn this week if lit: fuel enough, not flooded, a dry surface, warm and rainless. Dead grass, litter and
     * twigs dry with the soil's top layer in days after rain (the 1- and 10-hour fuels of fire-danger rating, from memory), not with
     * the deep soil the shrubs and trees still draw on: it was the whole soil under 30% full, which a scrub's deep layer probably rarely
     * fell to, so that shrubland with fuel enough burnt about once in 3000 years (graze-fires, 2026-11-19) against 10-50 for
     * Mediterranean scrub. (The week's rain: read
     * by the groups after a longer step, the step's whole rain was its ticks' together, and a 30-day month's rarely came under
     * 5 mm, so bands all but stopped burning off; lim810: their fire deaths 2.07 a 1000 a year weekly, 0.01 at 30 days).
     */
    internal fun canBurn(p: Place, weather: Weather) =
        hydro.flood[p] <= 0f && burnable(p) > 0f && hydro.soilTop[p] / hydro.topCap(p) < 0.3f && weather.temperature[p] > 15f && weather.tickPrecipitation(p) < 5f

    /** Fires people have set, to be lit next step: the places' indices (saved: a queue of them would be left out of a save, and the fires lost with it). */
    private var lit = IntArray(0)
    @Synchronized fun ignite(p: Place) { lit += p.i }
    @Synchronized private fun takeLit(): IntArray { val taken = lit; lit = IntArray(0); return taken }

    /**
     * Fires: started by lightning and sparks in hot, dry, fuel-rich places (more often the bigger the
     * place), each burns a share of its place set by the fuel and spreads to neighbouring places,
     * readily downwind, barely upwind, within the step.
     */
    internal fun spread(weather: Weather, years: Float) {
        burning.fill(0f)
        fires.clear()
        val set = HashSet<Place>()
        for (i in takeLit()) set += Place(i)
        setYear += set.size
        for (i in 0 until n) {
            val p = Place(i)
            if (burning[p] > 0f || !canBurn(p, weather)) continue
            val heat = ((weather.temperature[p] - 15f) / 20f).coerceIn(0f, 1f)
            val chance = tuning.ignitionsPerKm2Year * land.areaKm2[p] * years * min(1f, burnable(p) / 1.5f) * heat
            if (p !in set && hash(p, 0) >= chance) continue
            var km2 = 0f
            val queue = ArrayDeque<Place>(); queue += p
            burning[p] = burnShare(p); km2 += burning[p] * land.areaKm2[p]
            val farKm = SPREAD_KM_PER_DAY * days
            while (queue.isNotEmpty()) {
                val c = queue.removeFirst()
                val (cx, cy) = hex.centreKm(hw.placeHex[c])
                val u = weather.windEast(c.i); val v = weather.windSouth(c.i)
                val speed = kotlin.math.hypot(u, v)
                for (j in land.neighbours[c.i]) {
                    val nb = Place(j)
                    if (burning[nb] > 0f || !canBurn(nb, weather)) continue
                    if (hex.crowFliesKm(hw.placeHex[p], hw.placeHex[nb]) > farKm) continue
                    if (riverBetween(hw.placeHex[c], hw.placeHex[nb])) continue
                    val (nx, ny) = hex.centreKm(hw.placeHex[nb])
                    val dx = (nx - cx).toFloat(); val dy = (ny - cy).toFloat()
                    val len = kotlin.math.hypot(dx, dy)
                    val along = if (speed > 0.1f && len > 0f) (dx * u + dy * v) / (speed * len) else 0f
                    val wind = 0.2f + 0.4f * min(1f, speed / 8f) * along
                    if (hash(nb, c.i) >= wind * burning[c] * min(1f, burnable(nb))) continue
                    burning[nb] = burnShare(nb); km2 += burning[nb] * land.areaKm2[nb]; queue += nb
                }
            }
            fires += Fire(p.i, km2)
            if (p in set) { tookYear++; peopleKm2Year += km2 } else wildKm2Year += km2
        }
        if (land.firstTick) burning.copyInto(stepBurning) else for (i in 0 until n) stepBurning[i] = min(1f, stepBurning[i] + burning[i])
        for (i in 0 until n) wholeBurning[i] = min(1f, wholeBurning[i] + burning[i])
    }

    /** A step of the slow parts begins: none of it burnt yet ([wholeBurning]). */
    fun beginStep() = wholeBurning.fill(0f)

    /**
     * The step's ticks are done: over a step of several ([ticks]), [stepBurning] becomes all they burnt together, for the parts
     * that take the step whole. At one tick a step it already is.
     */
    fun settleStep(ticks: Int) { if (ticks > 1) wholeBurning.copyInto(stepBurning) }

    /**
     * Whether a river [FIREBREAK_M] wide or more runs on the border between hexes [a] and [b] (none between a hex's own low and
     * high ground): a fire front stops at it, as it does at any open water.
     */
    private fun riverBetween(a: Hex, b: Hex): Boolean {
        if (a == b) return false
        for (d in 0 until 6) if (hex.neighbour(a, d) == b) return Channel.widthM(hex.riverM3s[hex.edge(a, d)]) >= FIREBREAK_M
        return false
    }

    /** Share of place [p] a fire burns: of its glades and its wood, each as thick as its fuel there ([partBurns]). */
    private fun burnShare(p: Place): Float { val g = plants.gladeArea(p); return g * partBurns(gladeFuel(p)) + (1f - g) * partBurns(woodFuel(p)) }

    /**
     * Burns [share] of place [p]: its glades and its wood each by its fuel ([burnShare], scaled to [share]), the herbs and shrubs
     * by where they grow, the trees in the wood only. The ground opened where trees died is glade ([HexPlants.burntOpen]).
     */
    internal fun burn(p: Place, share: Float): Float {
        val before = plants.biomass(p); val crowns = plants.treeLight(p)
        val whole = burnShare(p); val k = if (whole > 0f) share / whole else 0f
        val inGlades = min(1f, k * partBurns(gladeFuel(p))); val inWood = min(1f, k * partBurns(woodFuel(p)))
        val m = plants.gladeUnderstory(p); val under = inGlades * m + inWood * (1f - m)
        plants.herb[p] *= 1f - 0.9f * under; plants.shrub[p] *= 1f - 0.8f * under; plants.tree[p] *= 1f - 0.3f * inWood
        // (What burnt of the grass grows back as new leaf.)
        plants.grassAge[p] *= 1f - 0.9f * under
        plants.burntOpen(p, crowns)
        burnt[p] = max(burnt[p], share)
        plants.fertility[p] = min(1f, plants.fertility[p] + 0.01f * share)
        return before - plants.biomass(p)
    }

    /** The year's fires so far, as a line for the report, and starts the count afresh. */
    fun yearReport(): String =
        "bands set %d (%d took), km² burnt by their fires %.0f, by others %.0f".format(setYear, tookYear, peopleKm2Year, wildKm2Year)
            .also { setYear = 0; tookYear = 0; peopleKm2Year = 0.0; wildKm2Year = 0.0 }

    private fun hash(p: Place, salt: Int): Float {
        return drawUnit(land.seed, Stream.FIRES, p.i.toLong(), plants.stepCount.toLong(), salt.toLong())
    }

    companion object {
        /** How far a fire front can run in a day, km. */
        const val SPREAD_KM_PER_DAY = 5f
        /** Dry fuel, kg/m² of ground, below which a fire does not carry (a grass fire needs about two tonnes a hectare of fine fuel: savanna fire studies, from memory). */
        const val BURNS_KG = 0.2f
        /**
         * The width of river, m, that stops a fire front: embers carry a grass fire over a stream, but a break of a few tens of
         * metres of open ground or water holds it (fire lines cut against grass fires are 10-30 m; an estimate). Some 36 m³/s
         * of mean flow ([Channel.widthM]).
         */
        const val FIREBREAK_M = 30f
    }
}

/** A fire of one step: the place or cell it started in ([start]) and the km² it burned. */
class Fire(val start: Int, val km2: Float)
