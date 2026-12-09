package inflation.tools

import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome
import inflation.world.HexPlants
import inflation.world.Place

/**
 * Where the water of steppe country goes and what the herbs make of it, over a year: by kind of country now (the live
 * label) and, for world-gen steppe, by its trees. Per group: area, rain, aridity; trees, shrubs and herbs standing (herbs'
 * year mean and peak, kg/m²); the year's water, mm: rain, bare-ground evaporation, the herbs', shrubs' and trees' transpiration
 * from the soil, runoff; the herbs' light share; grazing over the year, g/m²; the plant-eaters' weight, kg/km². For judging
 * whether thin herbs in steppe come from the water going elsewhere, the light, or the grazing (2026-11-25: world-gen steppe
 * held 22 g/m² of edible herbs against 30-230 g/m² peak standing in real steppe).
 *
 * Also the shoots of shrubs and trees within reach (browse): standing (year mean, g/m²), browsed by the residents (g/m² a
 * year, [inflation.world.HexPlants.browsing]) and made (g/m² a year: browsed plus what the standing shoots shed, about
 * 1 - e^-years of them a step; their change over the year left out).
 * Also the climate's normals there (world-gen rain and Thornthwaite PET, mm/yr; mean air, °C), height (m) and latitude, to
 * judge the year's rain against the normal the aridity is reckoned from.
 *
 * Last, by the place's normal rain (the climate's, as [GrazersByRain] bins it): the year's water as above with the share of
 * evaporation and transpiration that is transpired (T/ET; field syntheses some 0.55-0.6 on the world mean, shrublands 0.54);
 * the growth of herbs, shrubs and trees as [inflation.world.HexPlants] grows them from what they transpired
 * ([inflation.world.HexPlants.WUE_KG_PER_MM] x soil, g/m² a year; without seedlings, the water table's woody draw and waterlogging,
 * so an upper bound on open ground), their sum per mm of rain against the grasslands' line ANPP = 0.6 mm - 34 g/m² (Sala et al.
 * 1988, Ecology 69:40, 260-1200 mm); the soil factor; and the edible grass and browse the plant-eaters are reckoned to have
 * ([inflation.world.HexPlants.grassMade], [inflation.world.HexPlants.browseMade]). For judging where the growth of rainier
 * country goes (2026-12-08: edible grass and browse 58 g/m² at 100-200 mm, 84 at 1000+).
 *
 * Usage: herb-budget (--world NAME | --seed N) [--years N] — runs N years (1) from the start and reports their yearly mean.
 */
fun main(args: Array<String>) {
    val years = args.indexOf("--years").takeIf { it >= 0 }?.let { args[it + 1].toInt() } ?: 1
    val rest = args.toMutableList().also { i -> val j = i.indexOf("--years"); if (j >= 0) { i.removeAt(j); i.removeAt(j) } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val pl = land.plants; val hy = land.hydro; val n = land.n; val c = land.hw.world.climate
    val fauna = sim.fauna; val eaters = fauna.kinds.indices.filter { !fauna.kinds[it].carnivore }
    val herbMean = DoubleArray(n); val herbPeak = DoubleArray(n); val rain = DoubleArray(n); val evap = DoubleArray(n)
    val growDemand = DoubleArray(n); val herbPot = DoubleArray(n); val topFill = DoubleArray(n); val growWeeks = DoubleArray(n); val curedWeeks = DoubleArray(n)
    val tr = Array(3) { DoubleArray(n) }; val runoff = DoubleArray(n); val herbLight = DoubleArray(n); val grazed = DoubleArray(n); val eatersKg = DoubleArray(n)
    val browseMean = DoubleArray(n); val browsed = DoubleArray(n); val browseMade = DoubleArray(n)
    val ls = FloatArray(3)
    val bypassed = DoubleArray(n); val woodyTop = DoubleArray(n); val woodyDeep = DoubleArray(n); val woodyTable = DoubleArray(n); val shrubLightM = DoubleArray(n); val treeLightM = DoubleArray(n); val grown = Array(3) { DoubleArray(n) }; val grassMade = DoubleArray(n); val browseMadeM = DoubleArray(n); val soilF = DoubleArray(n)
    fun soilNow(p: Int) = (1.0 - land.slopeShade[p]) * hy.soil[p] + land.slopeShade[p] * hy.soilShade[p]
    val soil0 = DoubleArray(n) { soilNow(it) }
    val perYear = sim.stepsPerYear; val steps = years * perYear; val y = years.toDouble()
    for (s in 0 until steps) {
        sim.step()
        val days = sim.clock.days.toDouble()
        for (p in 0 until n) {
            val h = pl.herb[p].toDouble(); herbMean[p] += h / steps; if (h > herbPeak[p]) herbPeak[p] = h
            rain[p] += sim.weather.precipitation[p] / y
            evap[p] += hy.evaporatedMm[p] / y; for (k in 0..2) tr[k][p] += hy.transpired[k][p] / y; runoff[p] += hy.runoffMm[p] / y
            bypassed[p] += hy.bypassMm[p] / y
            woodyTop[p] += hy.woodyTopMm[p] / y; woodyDeep[p] += hy.woodyDeepMm[p] / y
            val sf = pl.soil(Place(p)).toDouble(); soilF[p] += sf / steps
            // (kg/m² per mm x mm = kg/m², x1000 g/m²; the plants grow only in growing weather, which the transpiration already follows.)
            for (k in 0..2) grown[k][p] += 1000.0 * HexPlants.WUE_KG_PER_MM * sf * hy.transpired[k][p] / y
            grassMade[p] += 1000.0 * pl.grassMade[p] / steps; browseMadeM[p] += 1000.0 * pl.browseMade[p] / steps
            pl.lightShares(Place(p), ls); herbLight[p] += ls[0].toDouble() / steps
            // (The growing weeks: the water the air asked of the place, what the herbs' light would draw of it, how full the top layer stood, and whether the sward had cured.)
            if (pl.growthWarmth(Place(p), sim.weather.temperature[p]) > 0f) {
                growDemand[p] += hy.demandMm[p] / y; herbPot[p] += hy.demandMm[p] * ls[0] / y; growWeeks[p] += 1.0 / y
                topFill[p] += (hy.soilTop[p] / hy.topCap(Place(p))).toDouble(); if (pl.cured[p]) curedWeeks[p] += 1.0 }
            shrubLightM[p] += ls[1].toDouble() / steps; treeLightM[p] += ls[2].toDouble() / steps
            // (The water table's draw of the woody plants on the wet valley floor, as [HexPlants.growWoody] counts it, mm; not in transpired.)
            woodyTable[p] += hy.demandMm[p] * maxOf(0f, hy.wetFloor(Place(p)) - hy.saturatedFloor(Place(p))) * (ls[1] + ls[2]) / y
            grazed[p] += pl.grazing[p] * days / 1000.0 / y
            val b = pl.browse(Place(p)).toDouble(); browseMean[p] += 1000.0 * b / steps
            val eatenB = pl.browsing[p] * days / 1000.0 / y; browsed[p] += eatenB
            browseMade[p] += eatenB + 1000.0 * b * (1.0 - kotlin.math.exp(-days / 360.0)) / y
            var w = 0.0; for (k in eaters) w += (fauna.adults[k][p] + 0.3f * fauna.young[k][p]) * fauna.kinds[k].massKg
            eatersKg[p] += w / steps
        }
    }
    val hw = land.hw
    val normal = DoubleArray(n) { p -> land.mean(p) { i -> c.annualPrecip[i] }.toDouble() }
    val pet = DoubleArray(n) { p -> land.mean(p) { i -> c.annualPet[i] }.toDouble() }
    val air = DoubleArray(n) { p -> land.mean(p) { i -> c.meanTemp(i) }.toDouble() }
    val lat = DoubleArray(n) { p -> hw.placeCells[p].sumOf { c.latitude[hw.world.grid.y(it)] } / hw.placeCells[p].size }
    val all = (0 until n).sumOf { land.areaKm2[it].toDouble() }
    fun report(title: String, ps: List<Int>) {
        if (ps.isEmpty()) return
        val a = ps.sumOf { land.areaKm2[it].toDouble() }
        fun m(f: (Int) -> Double) = ps.sumOf { f(it) * land.areaKm2[it] } / a
        println("%-34s %5.1f%% rain %4.0f arid %.2f | tree %5.2f shrub %.2f herb %.3f peak %.3f | evap %4.0f herbs %4.0f shrubs %4.0f trees %4.0f runoff %4.0f | herb light %.2f | grazed %5.1f g/m² | browse %5.1f g/m² browsed %5.1f made %5.1f g/m² | eaters %5.0f kg/km² | normal rain %4.0f PET %4.0f air %4.1f height %4.0f lat %4.1f".format(
            title, 100 * a / all, m { rain[it] }, m { land.mean(it) { i -> c.aridity(i) }.toDouble() }, m { pl.tree[it].toDouble() }, m { pl.shrub[it].toDouble() },
            m { herbMean[it] }, m { herbPeak[it] }, m { evap[it] }, m { tr[0][it] }, m { tr[1][it] }, m { tr[2][it] }, m { runoff[it] }, m { herbLight[it] }, m { grazed[it] }, m { browseMean[it] }, m { browsed[it] }, m { browseMade[it] }, m { eatersKg[it] },
            m { normal[it] }, m { pet[it] }, m { air[it] }, m { hw.placeElevationM[it].toDouble() }, m { lat[it] }))
    }
    println("by kind of country now:")
    for (b in listOf(Biome.STEPPE, Biome.SHRUBLAND, Biome.SEMI_DESERT, Biome.OPEN_WOODLAND, Biome.MEDITERRANEAN_WOODLAND, Biome.TEMPERATE_FOREST))
        report(b.name.lowercase(), (0 until n).filter { land.country.kind[it] == b.ordinal })
    println("world-gen steppe, by trees now (kg/m²):")
    val wg = (0 until n).filter { land.hw.placeBiome[it] == Biome.STEPPE.ordinal }
    for ((lo, hi) in listOf(-1f to 0.1f, 0.1f to 1f, 1f to 4f, 4f to Float.MAX_VALUE))
        report("  trees %s-%s".format(if (lo < 0f) "0" else "$lo", if (hi > 1e9f) "" else "$hi"), wg.filter { pl.tree[it] > lo && pl.tree[it] <= hi })
    println("world-gen steppe, treeless (<0.1), by aridity:")
    for ((lo, hi) in listOf(0f to 0.2f, 0.2f to 0.35f, 0.35f to 0.5f, 0.5f to 0.65f, 0.65f to 10f))
        report("  aridity %.2f-%.2f".format(lo, minOf(hi, 9.99f)), wg.filter { pl.tree[it] <= 0.1f && land.mean(it) { i -> c.aridity(i) }.let { a -> a >= lo && a < hi } })
    println("by normal rain, mm a year:")
    println("  band        land%  rain normal | evap herbs shrubs trees runoff  T/ET deep-in | grown herbs shrubs trees g/m²  all  per mm  Sala line | soil | edible grass+browse g/m²")
    val edges = listOf(0.0, 100.0, 200.0, 300.0, 400.0, 500.0, 700.0, 1000.0, Double.MAX_VALUE)
    for (b in 0 until edges.size - 1) {
        val ps = (0 until n).filter { normal[it] >= edges[b] && normal[it] < edges[b + 1] }
        if (ps.isEmpty()) continue
        val a = ps.sumOf { land.areaKm2[it].toDouble() }
        fun m(f: (Int) -> Double) = ps.sumOf { f(it) * land.areaKm2[it] } / a
        val t = m { tr[0][it] + tr[1][it] + tr[2][it] }; val e = m { evap[it] }
        val g = DoubleArray(3) { k -> m { grown[k][it] } }; val mm = m { normal[it] }
        val hi = if (edges[b + 1] == Double.MAX_VALUE) "+" else "-%.0f".format(edges[b + 1])
        println("  %5.0f%-6s %5.1f %5.0f %6.0f | %4.0f %5.0f %6.0f %5.0f %6.0f  %.2f %7.0f | %11.0f %6.0f %5.0f %9.0f %7.2f %10.0f | %.2f | %5.0f + %.0f".format(
            edges[b], hi, 100 * a / all, m { rain[it] }, mm, e, m { tr[0][it] }, m { tr[1][it] }, m { tr[2][it] }, m { runoff[it] }, t / (t + e).coerceAtLeast(1e-9), m { bypassed[it] },
            g[0], g[1], g[2], g.sum(), g.sum() / mm.coerceAtLeast(1.0), maxOf(0.0, 0.6 * mm - 34), m { soilF[it] }, m { grassMade[it] }, m { browseMadeM[it] }))
    }
    println("what holds the herbs of grassland and wooded grassland (VegClass 1 and 3) by normal rain: height m, air mean C, soil factor, growing weeks a year, the air's ask in them mm, herbs' light share, what that light would draw mm, herbs transpired mm, share of that drawn, top layer fill in growing weeks, share of growing weeks cured:")
    for (b in 0 until edges.size - 1) {
        val ps = (0 until n).filter { normal[it] >= edges[b] && normal[it] < edges[b + 1] && VegClass.of(land, it).let { c -> c == 1 || c == 3 } }
        if (ps.isEmpty()) continue
        val a = ps.sumOf { land.areaKm2[it].toDouble() }
        fun m(f: (Int) -> Double) = ps.sumOf { f(it) * land.areaKm2[it] } / a
        val hi = if (edges[b + 1] == Double.MAX_VALUE) "+" else "-%.0f".format(edges[b + 1])
        val pot = m { herbPot[it] }; val tt = m { tr[0][it] }
        println("  %5.0f%-6s land %4.1f%% | height %4.0f air %4.1f soil %.2f | weeks %4.1f ask %4.0f light %.2f pot %4.0f T %4.0f drawn %.2f | top fill %.2f cured %.2f".format(edges[b], hi, 100 * a / all,
            m { hw.placeElevationM[it].toDouble() }, m { air[it] }, m { soilF[it] }, m { growWeeks[it] }, m { growDemand[it] }, m { herbLight[it] }, pot, tt, tt / pot.coerceAtLeast(1e-9),
            m { topFill[it] / (growWeeks[it] * y).coerceAtLeast(1e-9) }, m { curedWeeks[it] / (growWeeks[it] * y).coerceAtLeast(1e-9) }))
    }
    println("tree-cover classes by normal rain (VegClass: land share %, and per class the herbs' growth g/m² and the shoots in reach made g/m²; Sala's line for the band):")
    println("  band       | " + VegClass.names.joinToString(" | ") { "%-22s".format(it) })
    for (b in 0 until edges.size - 1) {
        val ps = (0 until n).filter { normal[it] >= edges[b] && normal[it] < edges[b + 1] }
        if (ps.isEmpty()) continue
        val a = ps.sumOf { land.areaKm2[it].toDouble() }
        val hi = if (edges[b + 1] == Double.MAX_VALUE) "+" else "-%.0f".format(edges[b + 1])
        val cells = VegClass.names.indices.map { c ->
            val q = ps.filter { VegClass.of(land, it) == c }; val aq = q.sumOf { land.areaKm2[it].toDouble() }
            if (aq <= 0.0) "%-22s".format("-") else "%-22s".format("%4.1f%% h%4.0f b%3.0f".format(100 * aq / a,
                q.sumOf { grown[0][it] * land.areaKm2[it] } / aq, q.sumOf { browseMadeM[it] * land.areaKm2[it] } / aq)) }
        val mm = ps.sumOf { normal[it] * land.areaKm2[it] } / a
        println("  %5.0f%-6s| %s | Sala %4.0f".format(edges[b], hi, cells.joinToString(" | "), maxOf(0.0, 0.6 * mm - 34)))
    }
    println("closed forest (VegClass 5) against the rest at the same normal rain, below 700 mm: what could feed it. Per group: land share of the band %, tree kg/m², trees transpired mm, rain mm, runoff mm, bypass mm, flood share, wet floor, seep share, near lake, near spring, stream km, air mean C, height m, soil factor:")
    for (b in 0 until 6) {
        for (closed in listOf(true, false)) {
            val ps = (0 until n).filter { normal[it] >= edges[b] && normal[it] < edges[b + 1] && (VegClass.of(land, it) == 5) == closed }
            if (ps.isEmpty()) continue
            val a = ps.sumOf { land.areaKm2[it].toDouble() }; val ab = (0 until n).filter { normal[it] >= edges[b] && normal[it] < edges[b + 1] }.sumOf { land.areaKm2[it].toDouble() }
            fun m(f: (Int) -> Double) = ps.sumOf { f(it) * land.areaKm2[it] } / a
            println("  %4.0f-%-4.0f %-6s %4.1f%% | tree %.2f T %4.0f rain %4.0f runoff %4.0f bypass %4.0f | flood %.2f wetFloor %.2f seep %.2f lake %.2f spring %.2f streamKm %5.1f | air %4.1f height %4.0f soil %.2f".format(edges[b], edges[b + 1],
                if (closed) "closed" else "other", 100 * a / ab, m { pl.tree[it].toDouble() }, m { tr[2][it] }, m { rain[it] }, m { runoff[it] }, m { bypassed[it] }, m { land.floodShare[it].toDouble() },
                m { hy.wetFloor(Place(it)).toDouble() }, m { hy.seepShare[it].toDouble() }, m { land.drink.nearLake[it].toDouble() }, m { land.drink.nearSpring[it].toDouble() }, m { land.drink.streamKm[it].toDouble() },
                m { air[it] }, m { hw.placeElevationM[it].toDouble() }, m { soilF[it] }))
        }
    }
    println("open ground only (trees <= 0.1 and shrubs <= 0.1 kg/m² now), by normal rain: the herbs' growth where they have the light, against Sala's line (g/m²):")
    for (b in 0 until edges.size - 1) {
        val ps = (0 until n).filter { normal[it] >= edges[b] && normal[it] < edges[b + 1] && pl.tree[it] <= 0.1f && pl.shrub[it] <= 0.1f }
        if (ps.isEmpty()) continue
        val a = ps.sumOf { land.areaKm2[it].toDouble() }
        fun m(f: (Int) -> Double) = ps.sumOf { f(it) * land.areaKm2[it] } / a
        val hi = if (edges[b + 1] == Double.MAX_VALUE) "+" else "-%.0f".format(edges[b + 1])
        val mm = m { normal[it] }
        println("  %5.0f%-6s land %4.1f%% of all | normal %5.0f rain %5.0f | herbs transpired %4.0f | herbs grown %4.0f | Sala %4.0f | herb light %.2f | soil %.2f".format(edges[b], hi,
            100 * a / all, mm, m { rain[it] }, m { tr[0][it] }, m { grown[0][it] }, maxOf(0.0, 0.6 * mm - 34), m { herbLight[it] }, m { soilF[it] }))
    }
    println("water balance by normal rain, mm a year over the run: rain in, out by bare evaporation, transpiration (herbs+shrubs+trees), runoff, change of soil water, and what is left to come from outside the rain (the wetting of floodplains, springs and lake edges from ground water and streams, snow melt held over):")
    for (b in 0 until edges.size - 1) {
        val ps = (0 until n).filter { normal[it] >= edges[b] && normal[it] < edges[b + 1] }
        if (ps.isEmpty()) continue
        val a = ps.sumOf { land.areaKm2[it].toDouble() }
        fun m(f: (Int) -> Double) = ps.sumOf { f(it) * land.areaKm2[it] } / a
        val hi = if (edges[b + 1] == Double.MAX_VALUE) "+" else "-%.0f".format(edges[b + 1])
        val rainIn = m { rain[it] }; val out = m { evap[it] + tr[0][it] + tr[1][it] + tr[2][it] + runoff[it] }; val dSoil = m { (soilNow(it) - soil0[it]) / y }
        println("  %5.0f%-6s rain %5.0f | evap %4.0f T %4.0f runoff %4.0f | d-soil %5.0f | from outside %5.0f".format(edges[b], hi, rainIn,
            m { evap[it] }, m { tr[0][it] + tr[1][it] + tr[2][it] }, m { runoff[it] }, dSoil, out + dSoil - rainIn))
    }
    println("woody water by source, mm a year, by normal rain (taken from the top layer, from the deep layer, from the water table under the wet valley floor [not in transpired]); crown and shrub light share:")
    for (b in 0 until edges.size - 1) {
        val ps = (0 until n).filter { normal[it] >= edges[b] && normal[it] < edges[b + 1] }
        if (ps.isEmpty()) continue
        val a = ps.sumOf { land.areaKm2[it].toDouble() }
        fun m(f: (Int) -> Double) = ps.sumOf { f(it) * land.areaKm2[it] } / a
        val hi = if (edges[b + 1] == Double.MAX_VALUE) "+" else "-%.0f".format(edges[b + 1])
        println("  %5.0f%-6s top %5.0f deep %5.0f table %5.0f | tree light %.2f shrub light %.2f | wet floor %.3f".format(edges[b], hi,
            m { woodyTop[it] }, m { woodyDeep[it] }, m { woodyTable[it] }, m { treeLightM[it] }, m { shrubLightM[it] }, m { hy.wetFloor(Place(it)).toDouble() }))
    }
}
