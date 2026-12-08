package inflation.world

import inflation.Books
import inflation.StockName
import inflation.Stocks

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * The water of the places of [HexLand], on the averages of each place's cells:
 *
 * - Each place has a soil bucket and a groundwater store; what runs off flows down the hexes'
 *   rivers within the step (each hex drains to the hex its main river enters), and a river above
 *   bankfull floods the low ground of its hex.
 * - The ground water is an aquifer in the rock under each place (see [Aquifer]): it fills with the
 *   share of the soil's overflow the rock takes in, and with what rivers and floods lose through
 *   their beds where it lies below them; it drains into the hex's streams as fast as the rock lets
 *   water through over the distance to them, or, where a hex has no stream, on underground to the
 *   valley of the hex below. A full aquifer turns the rest away; its level sets how deep the water
 *   lies under the valley floor, and where that is within reach of roots the floodplain stays moist.
 *
 * Rivers, soil water and ground water are one part: the week's water is routed hex by hex from upstream
 * down in a single pass, each hex's ground water, river, floods and soils settled before the next.
 */
class HexHydrology(land: HexLand) : HexLandPart(land) {
    /** The hex each hex's main river flows into, -1 at the sea or a closed basin. */
    @Transient val down = HexArray(hex.size)
    /** Long-term mean flow of each hex's main river, m³/s. */
    @Transient val meanFlow = FloatArray(hex.size)
    @Transient private val order: HexArray

    init {
        val main = IntArray(hex.size) { -1 }
        for (i in 0 until grid.size) {
            if (world.isSea[i]) continue
            val h = hex.owner[i]
            if (main[h] < 0 || world.water.discharge[i] > world.water.discharge[main[h]]) main[h] = i
        }
        val receiver = world.water.drainage.receiver
        // Each hex drains to the next hex whose main river its own river reaches: a river that only cuts
        // the corner of a hex where a bigger river runs passes it by (sending it down that hex's river
        // instead would leave the hex it enters next dry, though its river is the biggest there).
        val isMain = BooleanArray(grid.size)
        for (h in hex.all) if (main[h] >= 0) isMain[main[h]] = true
        for (h in hex.all) {
            val m = main[h]
            if (m < 0) continue
            meanFlow[h] = world.water.discharge[m]
            var i = m
            var steps = 0
            while (steps++ < 100_000) {
                val r = receiver[i]
                if (r == i || world.isSea[r]) break
                if (isMain[r] && hex.owner[r] != h) { down[h] = hex.owner[r]; break }
                i = r
            }
        }
        // Upstream first.
        val inDeg = IntArray(hex.size)
        for (h in hex.all) if (!down[h].none) inDeg[down[h]]++
        val q = ArrayDeque<Hex>()
        for (h in hex.all) if (inDeg[h] == 0) q += h
        val o = HexList(hex.size)
        while (q.isNotEmpty()) { val h = q.removeFirst(); o += h; val d = down[h]; if (!d.none && --inDeg[d] == 0) q += d }
        order = o.toHexArray()
        // (Each hex drains to the hex whose main river its own reaches downstream on the fine grid, which
        // has no loops, so neither has this; a hex left out would never route its water, so make sure.)
        check(order.size == hex.size) { "hex rivers form a loop: ${hex.size - order.size} hexes never drain" }
    }

    /**
     * Water the soil holds, mm, by the rock under it: thin and quick to drain on limestone, granite
     * and evaporites, deep on alluvium and shale (rough values, from memory).
     */
    @Transient val soilCap = FloatArray(n) { p -> mean(p) { when (world.geology.rock[it]) {
        Rock.ALLUVIUM -> 220f; Rock.SHALE -> 180f; Rock.BASALT, Rock.VOLCANIC -> 150f; Rock.SANDSTONE -> 120f
        Rock.GRANITE, Rock.METAMORPHIC -> 100f; Rock.LIMESTONE -> 80f; Rock.EVAPORITE -> 60f } } }
    /** Share of the water the soil cannot hold that the rock takes in (see [Aquifer.intake]). */
    @Transient private val intake = FloatArray(n) { p -> mean(p) { Aquifer.of(world.geology.rock[it]).intake } }
    /** Water the aquifer under each place holds when full, mm; its thickness, m. */
    @Transient val aquiferCap = FloatArray(n) { p -> mean(p) { Aquifer.of(world.geology.rock[it]).let { it.yield * it.thicknessM * 1000f } } }
    @Transient private val aquiferM = FloatArray(n) { p -> mean(p) { Aquifer.of(world.geology.rock[it]).thicknessM } }
    /**
     * Share of each place's ground water that drains out each step. An aquifer between streams
     * [L] apart on each side drains as a linear store with rate π²T / (4 Sy L²) (the slowest term of
     * the linearised Boussinesq solution: Brutsaert 2005), T the transmissivity, Sy the specific
     * yield; L is twice the mean distance to a stream.
     */
    @Transient private val drain = FloatArray(n) { p ->
        var t = 0.0; var sy = 0.0
        for (i in hw.placeCells[p]) { val a = Aquifer.of(world.geology.rock[i]); t += a.conductivity * a.thicknessM; sy += a.yield }
        val cells = hw.placeCells[p].size
        val l = 2.0 * max(MIN_DRAIN_KM, drink.streamKm[p].toDouble()) * 1000.0
        val rate = Math.PI * Math.PI * (t / cells) / (4.0 * (sy / cells) * l * l)
        (1.0 - exp(-rate * days)).toFloat()
    }
    /** Plant-available water in the soil, mm. */
    val soil = FloatArray(n) { soilCap[it] * 0.6f }
    /**
     * The soil water of the shaded slopes (those facing the pole, [Sunlight.shade] of each place), mm; [soil] is
     * the sunny rest. Less sun dries them more slowly and melts their snow later.
     */
    val soilShade = FloatArray(n) { soilCap[it] * 0.6f }
    /**
     * Of [soil] and [soilShade], the water in the top layer, mm: the herbs' root zone, [TOP_SHARE] of [soilCap] (the rest is
     * the deep layer, which only shrubs' and trees' roots reach). Rain fills the top first and soaks on into the deep layer
     * when the top is full; water rising from below wets the deep layer first. Part of the soil's water, not a stock of its own.
     */
    val soilTop = FloatArray(n) { soil[it] * TOP_SHARE }
    val soilTopShade = FloatArray(n) { soilShade[it] * TOP_SHARE }
    /** What the top layer holds when full, mm ([soilTop]). */
    fun topCap(p: Place) = TOP_SHARE * soilCap[p]
    /** Ground water under each place, mm over the place (starts settled: see the init below). */
    val groundwater = FloatArray(n)
    /** The lowest place of each hex, where its stream runs and ground water from above comes out; -1 for sea. */
    @Transient private val valley = hex.ints { hw.firstPlaceIn(it).i }
    /** Whether a hex has a stream its ground water seeps into; if not, the ground water goes on underground to the hex below. */
    @Transient private val stream = BooleanArray(hex.size) { meanFlow[it] >= CREEK }

    init {
        // Start each aquifer at the level where what comes in over a usual year (its share of the long-term
        // runoff, and what comes underground from the hexes above) matches what drains out.
        val stepsPerYear = Date.stepsPerYear(days)
        val inflow = DoubleArray(hex.size)
        for (h in order) {
            for (p in hw.placeList(h)) {
                var input = intake[p] * mean(p.i) { world.climate.runoff[it] } / stepsPerYear
                if (p.i == valley[h]) input += (inflow[h] / land.areaM2[p] * 1000.0).toFloat()
                groundwater[p] = if (drain[p] > 0f) min(aquiferCap[p], input / drain[p]) else aquiferCap[p]
                val d = down[h]
                if (!stream[h] && !d.none) inflow[d] += groundwater[p] * drain[p] / 1000.0 * land.areaM2[p]
            }
        }
    }
    /**
     * The lakes of each hex: their area, m²; the water they hold up to their surface, m³; and the
     * rain and snow on them and the open water's evaporation in each month, m³ (from the fine world's lakes and climate).
     */
    @Transient private val lakeM2 = DoubleArray(hex.size)
    @Transient private val lakeFull = DoubleArray(hex.size)
    @Transient private val lakeRain = Array(Date.MONTHS_PER_YEAR) { DoubleArray(hex.size) }
    @Transient private val lakeEvap = Array(Date.MONTHS_PER_YEAR) { DoubleArray(hex.size) }
    /**
     * The shape of each hex's lake beds, from the fine cells' depths below the full surface: hex h's cells are
     * [lakeAt] (h) until [lakeAt] (h + 1), deepest first, and [lakeHold] at each is what the lakes hold, m³, when the
     * water has sunk to that cell's depth below its surface, so that it and the cells deeper than it are all that is wet.
     */
    @Transient private val lakeAt = IntArray(hex.size + 1)
    @Transient private val lakeHold: DoubleArray
    init {
        val area = grid.cellAreaM2
        val depths = Array(hex.size) { ArrayList<Float>() }
        for (i in 0 until grid.size) {
            if (!world.water.isLake(i)) continue
            val h = hex.owner[i]
            val depth = max(0f, world.water.lakeLevel[i] - world.elevation[i])
            lakeM2[h] += area
            lakeFull[h] += depth * area
            depths[h].add(depth)
            for (m in 0 until Date.MONTHS_PER_YEAR) {
                lakeRain[m][h] += world.climate.monthlyPrecip[m][i] / 1000.0 * area
                lakeEvap[m][h] += world.climate.monthlyPet[m][i] / 1000.0 * area
            }
        }
        for (h in hex.all) lakeAt[h.i + 1] = lakeAt[h] + depths[h].size
        lakeHold = DoubleArray(lakeAt[hex.size])
        for (h in hex.all) {
            val d = depths[h].sortedDescending()
            // With the k deepest cells wet and the surface down at the k-th's depth, each holds its depth less that.
            var deeper = 0.0
            for (k in d.indices) { lakeHold[lakeAt[h] + k] = (deeper - k * d[k].toDouble()) * area; deeper += d[k] }
        }
    }
    /** The water each hex's lakes hold, m³: full to begin with. */
    val lakeM3 = lakeFull.copyOf()

    /** The share of hex [h]'s lake beds under water when its lakes hold [m3]: a low lake covers only its deeper cells. */
    private fun wetShare(h: Hex, m3: Double): Double {
        val from = lakeAt[h]; val n = lakeAt[h.i + 1] - from
        if (n == 0) return 0.0
        // (The fewest deepest cells that hold it, all of them when it is more than the shallowest's mark.)
        var lo = 1; var hi = n
        while (lo < hi) { val mid = (lo + hi) / 2; if (lakeHold[from + mid] >= m3) hi = mid else lo = mid + 1 }
        return lo.toDouble() / n
    }

    /** What the lakes hold against their fill, and how many hexes' lakes are dry, low or full. */
    fun lakeSummary(): String {
        val lakes = lakeM2.indices.filter { lakeFull[it] > 0.0 }
        val share = lakes.map { lakeM3[it] / lakeFull[it] }
        return "hold %.0f of %.0f million m³ (%.1f%%); of %d hexes' lakes %d dry (<1%%), %d below half, %d full (>99%%)".format(
            lakes.sumOf { lakeM3[it] } / 1e6, lakes.sumOf { lakeFull[it] } / 1e6, 100 * lakes.sumOf { lakeM3[it] } / lakes.sumOf { lakeFull[it] }.coerceAtLeast(1.0),
            lakes.size, share.count { it < 0.01 }, share.count { it < 0.5 }, share.count { it > 0.99 })
    }

    /** Each aquifer's settled level, mm, against which springs weaken (at least a millimetre). */
    @Transient private val usualGround = FloatArray(n) { max(1f, groundwater[it]) }
    /** Flow of each hex's river over the last step, m³/s. */
    val flow = meanFlow.copyOf()
    /** Flood depth over each place's floodplain during the last step, m. */
    val flood = FloatArray(n)

    /**
     * Share of each place in seeps, where the ground water comes out in hollows and along the streams and keeps the turf wet
     * while it flows ([seeping]): [SEEP_SHARE] where creeks run within [SEEP_REACH_KM] on the mean, as many times less as
     * they lie farther ([HexDrinkingWater.streamKm]): much in wet hill country, little on a dry plain or a high place far
     * from its valley's creek. (Was [SEEP_SHARE] in every place, wet or dry, high or low.)
     */
    @Transient val seepShare = FloatArray(n) { p -> SEEP_SHARE * min(1f, SEEP_REACH_KM / max(drink.streamKm[p], 1e-3f)) }

    /**
     * Share of place [p] that is wet valley floor: the floodplain where the water table lies within reach
     * of roots, so that its turf and reeds grow on through a dry summer as long as it is growing weather
     * (the river meadows and marshes that stay green when the hills have cured).
     */
    fun wetFloor(p: Place) = min(1f - seepShare[p], land.floodShare[p] * (1f - floorTableM(p) / ROOT_REACH_M).coerceIn(0f, 1f))
    /** Share of place [p] that is valley floor with the water table so near the surface ([SATURATED_M]) that its soil is sodden. */
    fun saturatedFloor(p: Place) = min(wetFloor(p), land.floodShare[p] * (1f - floorTableM(p) / SATURATED_M).coerceIn(0f, 1f))
    /** Share of place [p] whose soil is sodden this week, without air in it: marsh and bog, a flooded floodplain, or a valley floor over a high water table. */
    fun saturated(p: Place) = min(1f, land.waterlogged[p] + if (flood[p] > 0f) land.floodShare[p] else saturatedFloor(p))
    /**
     * Depth of the water table under the valley floor of place [p], m: where the hex's river runs, the
     * alluvium under its floodplain stands at the river's level, as far below the floodplain as the river
     * falls short of its bankfull depth (see [Channel]); where it has run dry, the ground water under the place.
     */
    fun floorTableM(p: Place): Float {
        val h = hw.placeHex[p]
        val regional = waterTableM(p)
        if (meanFlow[h] <= 0f || flow[h] <= 0f) return regional
        return min(regional, max(0f, Channel.depthM(Channel.bankfull(meanFlow[h])) - Channel.depthM(flow[h])))
    }
    /** How the seeps of place [p] run, 0..1: with the ground water under it, against a usual year (as its springs). */
    fun seeping(p: Place) = springFlow(p)

    internal fun step(weather: Weather) {
        val m = weather.lastMonth
        val share = days.toFloat() / Date.DAYS_PER_MONTH
        val volume = DoubleArray(hex.size)
        val underground = DoubleArray(hex.size)
        // (For the books: rain and snowmelt in, and the water the soil and the seeps give to the air, m³.)
        val books = land.books
        var rainIn = 0.0; var toAir = 0.0
        // (Each place on its own, on all cores; what it sends to its hex's stream and to the books is kept by place, and
        // added in the places' order after, as one place after another did.)
        val sun = hw.sunlight
        val runIn = DoubleArray(n); val sandIn = DoubleArray(n)
        val rainAt = if (books != null) DoubleArray(n) else null; val airAt = if (books != null) DoubleArray(n) else null
        inflation.Par.forEachPlace("water: soil and runoff", n) { p ->
            val s = layerScratch.get()
            val t = weather.temperature[p]
            val fell = weather.rain(p.i)
            // The trees' crowns hold some of the rain, which the air takes back before it reaches the soil.
            val caught = fell * INTERCEPTION * plants.treeLight(p)
            val rain = fell - caught
            // Evaporation follows the week's heat against the month's normal (about 6% a degree) and the sun on the
            // slopes. The plants give it to the air by the light their leaves take, each from the soil layers its roots
            // reach, and bare ground from the top layer ([layered]). The sunny and the shaded slopes each keep their own soil water.
            val heat = exp(0.06f * (t - hw.placeTemp(p, m))).coerceIn(0.3f, 3f)
            val demand = land.pet[m][p] * share * heat
            val sunnyIn = soil[p] + rain + weather.meltSun[p]; val shadyIn = soilShade[p] + rain + weather.meltShade[p]
            val f0 = land.slopeShade[p]
            val sunDemand = demand * sun.ratio[0][m][p]; val shadeDemand = demand * sun.ratio[1][m][p]
            val sunny = layered(p, soil[p], soilTop[p], rain + weather.meltSun[p], sunDemand, s)
            val sunnyTop = s.top; val sunnySurplus = s.surplus
            for (k in 0..2) transpired[k][p] = (1 - f0) * s.transpired[k]
            bypassMm[p] = (1 - f0) * s.bypassed; woodyTopMm[p] = (1 - f0) * s.woodyTop; woodyDeepMm[p] = (1 - f0) * s.woodyDeep
            evaporatedMm[p] = (1 - f0) * s.transpired[3] + caught
            val shady = layered(p, soilShade[p], soilTopShade[p], rain + weather.meltShade[p], shadeDemand, s)
            val shadyTop = s.top; val shadySurplus = s.surplus
            for (k in 0..2) transpired[k][p] += f0 * s.transpired[k]
            bypassMm[p] += f0 * s.bypassed; woodyTopMm[p] += f0 * s.woodyTop; woodyDeepMm[p] += f0 * s.woodyDeep
            evaporatedMm[p] += f0 * s.transpired[3]
            demandMm[p] = (1 - f0) * sunDemand + f0 * shadeDemand
            soil[p] = sunny - sunnySurplus; soilShade[p] = shady - shadySurplus
            soilTop[p] = sunnyTop; soilTopShade[p] = shadyTop
            val excess = (1 - land.slopeShade[p]) * sunnySurplus + land.slopeShade[p] * shadySurplus
            // The turf of the seeps draws what it evaporates from the ground water seeping out under it.
            val ground0 = groundwater[p]
            if (t > 0f) groundwater[p] = max(0f, groundwater[p] - seepShare[p] * land.pet[m][p] * share * heat * seeping(p))
            if (rainAt != null && airAt != null) {
                val f = land.slopeShade[p]
                rainAt[p.i] = (fell + (1 - f) * weather.meltSun[p] + f * weather.meltShade[p]) / 1000.0 * land.areaM2[p]
                airAt[p.i] = (caught + (1 - f) * (sunnyIn - sunny) + f * (shadyIn - shady) + ground0 - groundwater[p]) / 1000.0 * land.areaM2[p]
            }
            // The rock takes in its share of what the soil cannot hold, as far as the aquifer has room; the rest runs off.
            val taken = min(excess * intake[p], aquiferCap[p] - groundwater[p]).coerceAtLeast(0f)
            groundwater[p] += taken
            runIn[p.i] = (excess - taken) / 1000.0 * land.areaM2[p]
            ranOff[p] = excess - taken > 0f
            // (Over a step of several ticks it adds up, for the litter it washes away once a step: [HexLand.firstTick].)
            runoffMm[p] = if (land.firstTick) excess - taken else runoffMm[p] + (excess - taken)
            // The water in the bed sands sinks into the rock below.
            if (drink.bedM2[p] > 0f && drink.sand[p] > 0f) {
                val sink = min(drink.sand[p], HexDrinkingWater.SAND_DROP_M * days / HexDrinkingWater.SAND_M)
                drink.sand[p] -= sink
                val mm = (sink * HexDrinkingWater.SAND_M * HexDrinkingWater.SAND_YIELD * drink.bedM2[p] / land.areaM2[p] * 1000f)
                // (What the rock has no room for comes out in the stream.)
                val into = min(mm, aquiferCap[p] - groundwater[p]).coerceAtLeast(0f)
                groundwater[p] += into
                sandIn[p.i] = (mm - into) / 1000.0 * land.areaM2[p]
            } else sandIn[p.i] = Double.NaN
        }
        for (p in land.places) {
            val h = hw.placeHex[p]
            volume[h] += runIn[p.i]
            if (!sandIn[p.i].isNaN()) volume[h] += sandIn[p.i]
            if (rainAt != null && airAt != null) { rainIn += rainAt[p.i]; toAir += airAt[p.i] }
        }
        var outflow = 0.0
        for (h in order) {
            // Ground water drains into the hex's stream, or on underground to the valley of the hex below.
            val v = valley[h]
            // (A hex all lake has no ground for it: it comes up in the lake.)
            if (v < 0) volume[h] += underground[h]
            if (v >= 0 && underground[h] > 0.0) {
                val mm = (underground[h] / land.areaM2[v] * 1000.0).toFloat()
                val room = max(0f, aquiferCap[v] - groundwater[v])
                // What the valley's aquifer has no room for comes up as seeps and springs.
                groundwater[v] += min(mm, room)
                val over = max(0f, mm - room) / 1000.0 * land.areaM2[v]
                volume[h] += over
            }
            val d = down[h]
            for (p in hw.placeList(h)) {
                val out = groundwater[p] * drain[p]
                groundwater[p] -= out
                val m3 = out / 1000.0 * land.areaM2[p]
                if (!stream[h] && !d.none) underground[d] += m3 else volume[h] += m3
            }
            // The lakes take what runs in, with the rain on their beds, and give up what the sun takes from their open
            // water, which shrinks as they sink; full, they pass on what comes in beyond it.
            if (lakeM2[h] > 0.0) {
                val rainOn = lakeRain[m][h] * share
                val water = lakeM3[h] + volume[h] + rainOn
                val evap = min(water, lakeEvap[m][h] * share * wetShare(h, lakeM3[h]))
                lakeM3[h] = water - evap
                volume[h] = max(0.0, lakeM3[h] - lakeFull[h]); lakeM3[h] -= volume[h]
                rainIn += rainOn; toAir += evap
            }
            val raw = (volume[h] / land.stepSeconds).toFloat()
            flow[h] = raw
            for (p in hw.placeList(h)) {
                flood[p] = if (land.floodShare[p] <= 0f || meanFlow[h] < RiverClass.STREAM.minDischarge) 0f else Channel.floodStageM(flow[h], meanFlow[h])
            }
            // Where the aquifer lies below the river, the river loses water through its bed, and a flood
            // through the ground it covers, as fast as the bed lets it through and the aquifer has room.
            if (v >= 0 && volume[h] > 0.0) {
                val wetM2 = Channel.widthM(raw).toDouble() * hw.hex.hexKm * 1000.0
                var lose = 0.0
                for (p in hw.placeList(h)) {
                    val bed = (if (p.i == v) wetM2 else 0.0) + (if (flood[p] > 0f) land.floodShare[p] * land.areaM2[p].toDouble() else 0.0)
                    if (bed <= 0.0) continue
                    soak[p] = (BED_CONDUCTIVITY * days * bed * (1f - groundwater[p] / aquiferCap[p]).coerceIn(0f, 1f)).toFloat()
                    lose += soak[p]
                }
                val share = if (lose > 0.0) min(1.0, volume[h] / lose) else 0.0
                if (lose > 0.0) for (p in hw.placeList(h)) {
                    val bed = (if (p.i == v) wetM2 else 0.0) + (if (flood[p] > 0f) land.floodShare[p] * land.areaM2[p].toDouble() else 0.0)
                    if (bed <= 0.0) continue
                    val m3 = soak[p] * share
                    groundwater[p] += (m3 / land.areaM2[p] * 1000.0).toFloat(); volume[h] -= m3
                }
            }
            // Floods soak the floodplains, and where the water table is within reach of roots (and round
            // lakes and springs) the ground stays moist: the water is drawn from the ground water under
            // the place, then from what flows through the hex.
            // (The sunny and the shaded slopes are wetted each to the same depth; what the place gives is their mean over it.)
            var want = 0.0
            for (p in hw.placeList(h)) {
                val to = soakTo(p, h); soakTarget[p] = to
                var need = (1 - land.slopeShade[p]) * max(0f, to - soil[p]) + land.slopeShade[p] * max(0f, to - soilShade[p])
                soak[p] = 0f
                if (need <= 0f) continue
                val fromGround = min(need, groundwater[p])
                groundwater[p] -= fromGround; wet(p, to, fromGround / need); need -= fromGround
                soak[p] = need
                if (need > 0f) want += need / 1000.0 * land.areaM2[p]
            }
            if (want > 0.0) {
                val share = min(1.0, volume[h] / want).toFloat()
                for (p in hw.placeList(h)) {
                    if (soak[p] <= 0f) continue
                    val to = soakTarget[p]
                    val gap = (1 - land.slopeShade[p]) * max(0f, to - soil[p]) + land.slopeShade[p] * max(0f, to - soilShade[p])
                    val mm = soak[p] * share
                    wet(p, to, min(1f, mm / gap)); volume[h] -= mm / 1000.0 * land.areaM2[p]
                }
            }
            // Where the beds ran this week (the place shed water, or a flood came down), the water fills the sands under them.
            for (p in hw.placeList(h)) {
                if (drink.bedM2[p] <= 0f || drink.sand[p] >= 1f) continue
                if (!ranOff[p] && flood[p] <= 0f) continue
                val m3 = min(volume[h], ((1f - drink.sand[p]) * HexDrinkingWater.SAND_M * HexDrinkingWater.SAND_YIELD * drink.bedM2[p]).toDouble())
                if (m3 <= 0.0) continue
                drink.sand[p] += (m3 / (HexDrinkingWater.SAND_M * HexDrinkingWater.SAND_YIELD * drink.bedM2[p])).toFloat(); volume[h] -= m3
            }
            if (!d.none) volume[d] += volume[h] else outflow += volume[h]
        }
        if (books != null) {
            books.flow(Books.Stuff.WATER, "rain and snowmelt", rainIn)
            books.flow(Books.Stuff.WATER, "evaporation", -toAir)
            books.flow(Books.Stuff.WATER, "rivers to the sea and closed lakes", -outflow)
        }
        glaciersFlow(weather)
    }

    /**
     * The most snow and ice each place holds, mm of water: ice deeper than a glacier's bed can bear flows on downhill.
     * Ice behaves nearly as a plastic body that yields at a basal shear stress [ICE_YIELD_PA], so a glacier on a bed
     * of slope α stands at most τ/(ρ g sin α) thick (Nye 1952; Cuffey & Paterson 2010, ch. 8); on gentle ground the
     * ice's own surface slope sets the limit, an ice cap's profile H = √(2τL/(ρ_ice g)) over half a hex (Nye 1951).
     * (ρ_ice H = ρ_water × the water it holds.)
     */
    @Transient val iceCapMm = FloatArray(n) { p ->
        val tan = land.slope[p].toDouble()
        val sin = tan / Math.sqrt(1 + tan * tan)
        val onBed = if (sin > 0) ICE_YIELD_PA / (WATER_KG_M3 * G * sin) else Double.MAX_VALUE
        val cap = Math.sqrt(2 * ICE_YIELD_PA * hex.hexKm * 1000 / 2 / (ICE_KG_M3 * G)) * ICE_KG_M3 / WATER_KG_M3
        (1000 * min(onBed, cap)).toFloat()
    }

    /**
     * Snow lying deeper than the place can hold ([iceCapMm]) flows as ice to the next place down: the next band down
     * in its hex, from the lowest band to the valley of the hex its river runs into, and at the sea or a closed basin
     * off the land. Upstream hexes and higher bands first, so ice moves as far down in a week as it must; it melts
     * where it comes to by the weather's own melt.
     */
    private fun glaciersFlow(weather: Weather) {
        var off = 0.0
        fun take(p: Int): Double {
            val over = weather.snowpack[p] - iceCapMm[p]
            if (over <= 0f) return 0.0
            val k = iceCapMm[p] / weather.snowpack[p]
            weather.snowSun[p] *= k; weather.snowShade[p] *= k; weather.snowpack[p] = iceCapMm[p]
            return over / 1000.0 * land.areaM2[p]
        }
        fun give(p: Int, m3: Double) {
            val mm = (m3 / land.areaM2[p] * 1000).toFloat()
            weather.snowSun[p] += mm; weather.snowShade[p] += mm; weather.snowpack[p] += mm
        }
        for (h in order) {
            val ps = hw.placesOf(h)
            for (i in ps.indices.reversed()) {
                val m3 = take(ps[i])
                if (m3 <= 0.0) continue
                val to = if (i > 0) ps[i - 1] else down[h].let { d -> if (!d.none) valley[d] else -1 }
                if (to >= 0) give(to, m3) else off += m3
            }
        }
        land.books?.flow(Books.Stuff.WATER, "glacier ice to the sea and closed lakes", -off)
    }

    /** Names the water's stocks: the soil, the ground water, the lakes and the water in the bed sands. */
    internal fun listStocks(stocks: Stocks) {
        stocks.add(Books.Stuff.WATER, StockName.SOIL_WATER, soil, soilShade) { var s = 0.0; for (p in 0 until n) s += ((1 - land.slopeShade[p]) * soil[p] + land.slopeShade[p] * soilShade[p]) / 1000.0 * land.areaM2[p]; s }
        stocks.add(Books.Stuff.WATER, StockName.GROUND_WATER, groundwater) { var s = 0.0; for (p in 0 until n) s += groundwater[p] / 1000.0 * land.areaM2[p]; s }
        stocks.add(Books.Stuff.WATER, StockName.LAKES, lakeM3) { lakeM3.sum() }
        stocks.add(Books.Stuff.WATER, StockName.BED_SANDS, drink.sand) { var s = 0.0; for (p in 0 until n) s += drink.sand[p] * HexDrinkingWater.SAND_M * HexDrinkingWater.SAND_YIELD * drink.bedM2[p].toDouble(); s }
    }

    /** Depth of the water table under the valley floor of place [p], m: at the surface when its aquifer is full. */
    fun waterTableM(p: Place) = aquiferM[p] * (1f - groundwater[p] / aquiferCap[p]).coerceIn(0f, 1f)

    /** How wet the soil of [p] in hex [h] is kept this week by a flood over its floodplain and by the water table, mm. */
    /** Wets place [p]'s sunny and shaded soil each [part] of the way up to [to] mm (from below: the deep layer first, [soilTop]). */
    private fun wet(p: Place, to: Float, part: Float) {
        if (soil[p] < to) soil[p] += part * (to - soil[p])
        if (soilShade[p] < to) soilShade[p] += part * (to - soilShade[p])
        val deepCap = soilCap[p] - topCap(p)
        soilTop[p] = topWithin(soilTop[p], soil[p], topCap(p), deepCap)
        soilTopShade[p] = topWithin(soilTopShade[p], soilShade[p], topCap(p), deepCap)
    }

    /** [top] mm kept within what a top layer of [tc] mm over a deep one of [dc] can hold of [soil] mm in all (float rounding
     *  can put soil - dc a hair above tc when the soil is full: then the top layer is full). */
    private fun topWithin(top: Float, soil: Float, tc: Float, dc: Float): Float {
        val hi = min(soil, tc)
        return top.coerceIn(min(max(0f, soil - dc), hi), hi)
    }

    /**
     * Scratch for [layered], one a thread: what it left in the top layer and the deep layer's surplus over what it holds, mm
     * (one slope at a time), the light shares of herbs, shrubs and trees, and what each transpired on the slope, mm (and,
     * last, what its bare ground evaporated).
     */
    private class LayerScratch { var top = 0f; var surplus = 0f; var bypassed = 0f; var woodyTop = 0f; var woodyDeep = 0f; val light = FloatArray(3); val transpired = FloatArray(4) }
    @Transient private val layerScratch = ThreadLocal.withInitial { LayerScratch() }

    /**
     * One slope of place [p] through the step: its soil water [soil0] mm, [top0] of it in the top layer, takes in [inflow]
     * mm ([BYPASS] of it, as far as the top layer is already wet, straight down to the deep layer, the rest to the top layer first and its overflow soaking down), and gives to the air what the plants on it transpire and its bare
     * ground evaporates against [demand] mm (the step's evaporative demand on that slope): each form by the share of the
     * light its leaves take ([HexPlants.lightShares]; the herbs also the dried bare gaps their roots reach, [HexPlants.swardActive]) from the layers its roots reach ([TOP_ROOTS]), each at full rate until its
     * layer is [UNSTRESSED] full, then less as it dries; bare ground from the uppermost [SKIN_SHARE] of the top layer only,
     * which dries in days after rain and then shields the water under it. Returns the water
     * left, mm, with the deep layer's surplus over its capacity in it ([LayerScratch.surplus] of [s], to run off or soak into
     * the rock); [LayerScratch.top] is the top layer's.
     */
    private fun layered(p: Place, soil0: Float, top0: Float, inflow: Float, demand: Float, s: LayerScratch): Float {
        val light = s.light; val lastTranspired = s.transpired
        val tc = topCap(p); val dc = soilCap[p] - tc
        // (A save from before the layers holds no top layer of its own: keep it within what the soil holds.)
        val t0 = topWithin(top0, soil0, tc, dc)
        // (The bypass runs as the top layer is wet: the channels carry water down once the soil about them is soaked.)
        val bypass = if (tc > 0f) BYPASS * (t0 / tc).coerceIn(0f, 1f) else 0f
        s.bypassed = bypass * inflow
        var top = t0 + (1f - bypass) * inflow; var deep = soil0 - t0 + bypass * inflow
        if (top > tc) { deep += top - tc; top = tc }
        plants.lightShares(p, light)
        val herbs = light[0]; val shrubs = light[1]; val trees = light[2]; val bare = max(0f, 1f - herbs - shrubs - trees)
        val topStress = min(1f, top / (UNSTRESSED * tc)); val deepStress = min(1f, deep / (UNSTRESSED * dc))
        // (The skin is wet as full as the soil's top is, and as full as the water that came in this tick left it: a small rain
        // on dry ground wets the skin alone, and it is the sun on the bare ground that dries it first. Measured against the top
        // layer's fill alone, rain on dry country never wet the skin, and bare ground gave the air 10-15 mm a year: herb-budget
        // balance on the round-23 save, 2026-12-08.)
        val skinStress = max(((top - (1f - SKIN_SHARE) * tc) / (SKIN_SHARE * tc)).coerceIn(0f, 1f),
            if (tc > 0f) ((1f - bypass) * inflow / (SKIN_SHARE * tc)).coerceIn(0f, 1f) else 0f)
        // The sward's roots fill the top layer under the bare gaps between its tufts too (dry grassland roots several times
        // the ground its leaves cover, Walter's two-layer model): once the gaps' skin has dried, the sun on them drives the
        // water those roots take up through the tufts' leaves, as far as the sward is in leaf. (Herbs drew only by the light
        // their own leaves took, 0.1-0.2 of it on open steppe, and transpired some 45-60 mm a year at any rain, the shrubs and
        // trees taking the rest: herb-budget on the round-23 save, 2026-12-08.)
        val swardHerbs = herbs + bare * (1f - skinStress) * plants.swardActive(p)
        val fromTop = demand * (topStress * (swardHerbs + TOP_ROOTS[1] * shrubs + TOP_ROOTS[2] * trees) + skinStress * bare)
        val fromDeep = demand * deepStress * ((1f - TOP_ROOTS[1]) * shrubs + (1f - TOP_ROOTS[2]) * trees)
        val gotTop = min(top, fromTop); val gotDeep = min(deep, fromDeep)
        top -= gotTop; deep -= gotDeep
        s.top = top; s.surplus = max(0f, deep - dc)
        // What each form transpired: its part of each layer's draw, each layer's draw cut alike when the layer ran short.
        val topPart = if (fromTop > 0f) demand * topStress * gotTop / fromTop else 0f
        val deepPart = if (fromDeep > 0f) demand * deepStress * gotDeep / fromDeep else 0f
        lastTranspired[0] = topPart * swardHerbs
        lastTranspired[1] = topPart * TOP_ROOTS[1] * shrubs + deepPart * (1f - TOP_ROOTS[1]) * shrubs
        lastTranspired[2] = topPart * TOP_ROOTS[2] * trees + deepPart * (1f - TOP_ROOTS[2]) * trees
        lastTranspired[3] = if (fromTop > 0f) demand * skinStress * bare * gotTop / fromTop else 0f
        s.woodyTop = topPart * (TOP_ROOTS[1] * shrubs + TOP_ROOTS[2] * trees); s.woodyDeep = deepPart * ((1f - TOP_ROOTS[1]) * shrubs + (1f - TOP_ROOTS[2]) * trees)
        return top + deep
    }
    /**
     * What the herbs, shrubs and trees of each place transpired from its soil this tick, mm, by [LifeForm.ordinal] (its sunny and shaded slopes by
     * their shares): what [HexPlants] grows on. Set before the plants' turn each tick ([HexLand] runs water before plants).
     */
    @Transient val transpired = Array(3) { FloatArray(n) }
    /** The water each place's rain ran down past the top layer to the deep one this tick, mm (its slopes by their shares); for the probes. */
    @Transient val bypassMm = FloatArray(n)
    /** What the shrubs and trees of each place took from the top layer and from the deep one this tick, mm (its slopes by their shares); for the probes. */
    @Transient val woodyTopMm = FloatArray(n); @Transient val woodyDeepMm = FloatArray(n)
    /** The evaporative demand on each place this tick, mm (its slopes by their shares): the most its leaves could transpire. */
    @Transient val demandMm = FloatArray(n)
    /** What each place's bare ground evaporated from its soil this tick, mm (its slopes by their shares). */
    @Transient val evaporatedMm = FloatArray(n)

    private fun soakTo(p: Place, h: Hex): Float {
        var to = 0f
        // A flood soaks the floodplain's share of the place.
        if (flood[p] > 0f) to = soilCap[p] * land.floodShare[p]
        // On the valley floor (the floodplain) deep roots (tamarisk, poplar, palms, reeds) reach the water
        // table where it lies within their reach; round fresh lakes and springs it is near the surface.
        // Their share of the place stays moist through the driest weeks.
        val valleyFloor = wetFloor(p)
        val edge = min(1f, valleyFloor + WATER_TABLE * (drink.nearLake[p] + drink.nearSpring[p] * springFlow(p)))
        if (edge > 0f) to = max(to, soilCap[p] * edge)
        return to
    }
    /**
     * How the springs of place [p] run against a usual year, 0..1: as the aquifer under it stands against
     * its settled level. Its water comes from the rain on the place and, in a valley, from the ground water
     * of the hexes above, so springs hold through a dry summer and fail only when years of drought drain it.
     */
    fun springFlow(p: Place) = min(1f, groundwater[p] / usualGround[p])
    /** Scratch per place: water lost into it through a river bed or a flood, m³; then what its soil still needs, mm. */
    private val soak = FloatArray(n)
    /** What each place's soil is wetted up to this week, mm (see [wet]). */
    @Transient private val soakTarget = FloatArray(n)
    /** Scratch per place: whether it shed water this step (so its beds ran). */
    private val ranOff = BooleanArray(n)
    /** Water each place shed over the ground this step, mm (it washes litter off, see [carrySilt]). */
    @Transient val runoffMm = FloatArray(n)

    /**
     * Carries what the runoff washed off each place ([washedKg], kg of organic matter) down the rivers with the
     * water, and lays the share [FLOOD_TRAP] of what passes a hex in spate on its flooded floodplains, with the
     * silt it travels with. Fills [laidKgM2] with what was laid on each place, kg/m²; the rest reaches the sea
     * or a closed lake, where it settles out of the model.
     */
    fun carrySilt(washedKg: FloatArray, laidKgM2: FloatArray) {
        laidKgM2.fill(0f)
        val load = DoubleArray(hex.size)
        for (p in 0 until n) load[hw.placeHex[p]] += washedKg[p].toDouble()
        for (h in order) {
            if (load[h] <= 0.0) continue
            var flooded = 0.0
            for (p in hw.placeList(h)) if (flood[p] > 0f) flooded += land.floodShare[p] * land.areaM2[p]
            if (flooded > 0.0) {
                val laid = load[h] * FLOOD_TRAP
                for (p in hw.placeList(h)) {
                    if (flood[p] <= 0f) continue
                    laidKgM2[p] += (laid * land.floodShare[p] * land.areaM2[p] / flooded / land.areaM2[p]).toFloat()
                }
                load[h] -= laid
            }
            val d = down[h]; if (!d.none) load[d] += load[h]
        }
    }

    companion object {
        /** Basal shear stress at which glacier ice yields, Pa (50–150 kPa on valley glaciers: Cuffey & Paterson 2010). */
        const val ICE_YIELD_PA = 100_000.0
        const val ICE_KG_M3 = 917.0
        const val WATER_KG_M3 = 1000.0
        const val G = 9.81
        /** Share of the soil's water plants take up without stress; drier than that, growth and evaporation fall in step (FAO-56, p about 0.5). */
        const val UNSTRESSED = 0.5f
        /**
         * Share of the soil's water capacity in the top layer, the herbs' root zone ([soilTop]): about the top 0.3 m of a
         * soil whose woody roots reach about 1 m. A guess to source (root profiles of steppe grasses and dwarf shrubs).
         */
        const val TOP_SHARE = 0.35f
        /**
         * Share of the top layer's water that bare ground gives to the air: the uppermost 0.1 m of its 0.3 m, which dries within
         * days of rain (a dry surface crust then all but stops evaporation: the soil's second stage of drying). Below it the
         * water is left to the roots. A guess to source (Ritchie 1972 for the two stages).
         */
        const val SKIN_SHARE = 0.33f
        /**
         * Share of the rain a full closed canopy holds on its leaves and returns to the air ([step]), by the trees' crown cover:
         * some 10-30% of the rain in broadleaf and needle-leaved forests (Gerrits et al. 2010, Hydrol Process 24; from memory). A guess to source.
         */
        const val INTERCEPTION = 0.2f
        /**
         * Share of each form's water drawn from the top layer, by [LifeForm] order (herbs, shrubs, trees): grasses root in the
         * top, shrubs and trees mostly below it (Walter's two-layer model of dry grassland). Guesses to source.
         */
        val TOP_ROOTS = floatArrayOf(1f, 0.3f, 0.1f)
        /**
         * Share of the water soaking in that runs down root channels, worm burrows and cracks past the top layer to the deep one
         * ([layered]), whether or not the top is full: preferential flow, commonly 10-40% of infiltration (from memory). Without
         * it the grass drank every rain before any reached the deep soil, so that the trees on grassy ground in humid country
         * died back each summer and the grass held it: 16% of the land, forest at world-gen, near treeless at rain 450-590 mm
         * (steppe-trees4, 2026-11-20: deep soil 29-32% full over the year against 51% under forest).
         * It runs as far as the top layer is wet when the water comes: macropores carry water once the soil about them is
         * soaked, while a small rain on dry ground wets only the top few cm, and the deep soil under dry grassland stays dry
         * for years (from memory). Running whatever the top's wetness, it filled the deep soil under dry steppe, where nothing
         * drinks it, from 17% to 31% in 25 years, and the trees seeded into it (drysteppe-probe, 2026-11-20).
         */
        const val BYPASS = 0.25f
        /** How moist the water table keeps the ground round fresh lakes and springs, as a share of a full soil. */
        const val WATER_TABLE = 0.6f
        /**
         * Share of the land in seeps where creeks run close ([seepShare]): where the ground water comes out in hollows and
         * along the streams. The streams run some 2.5 km to each km² of hill country (drainage density, about 2–4 in humid
         * uplands) with a wet strip some 40 m wide along them (both banks), from memory.
         */
        const val SEEP_SHARE = 2.5f * 0.04f
        /**
         * [seepShare]: the mean distance to a creek ([HexDrinkingWater.streamKm], the fine map's creeks of 0.1 m³/s and up)
         * within which a place has its full [SEEP_SHARE]: the little channels and hollows under the map's grain feed creeks
         * that close (a creek every 4 km or so). Farther from them the small channels are dry gullies, seepy as far as the
         * creeks are near. An estimate.
         */
        const val SEEP_REACH_KM = 2f
        /**
         * Streams: the least usual flow of a creek counted as drinking water (as [HexDrinkingWater.nearRiver] is set), m³/s;
         * the flow that still keeps pools in its bed, m³/s (about 860 m³ a day, far more than any band and herd drink).
         */
        const val CREEK = 0.1f
        const val TRICKLE = 0.01f
        /** Ground water: least and most distance to a stream counted, km (a cell; beyond 100 km it hardly matters). */
        const val MIN_DRAIN_KM = 0.5
        const val MAX_DRAIN_KM = 100f
        /**
         * How fast water seeps through a river's bed into the aquifer below, m/day: beds are clogged with
         * silt, typically 0.01-1 m/day against several m/day for the sand below (from memory).
         */
        const val BED_CONDUCTIVITY = 0.1
        /** Depth to which phreatophytes (tamarisk, poplar, acacia, date palm) reach the water table, m (often 5-10 m, from memory). */
        const val ROOT_REACH_M = 5f
        /** Depth of water table the turf of a valley floor still draws on, m: grass roots and the capillary rise above the table (about 1-1.5 m, from memory). */
        const val TURF_REACH_M = 1.5f
        /**
         * Depth of the water table within which the soil above it is sodden: the capillary fringe of silty
         * alluvium rises some 0.5-1 m (from memory), so woody plants drown and dead matter rots without air.
         */
        const val SATURATED_M = 0.5f
        /**
         * Share of the organic matter a river carries that a hex in spate lays on its floodplain. A river's
         * floodplains keep some 20-50% of the load that passes in floods (from memory), over a flooding stretch
         * of some 10-30 hexes, so about 3% in each.
         */
        const val FLOOD_TRAP = 0.03
    }
}
