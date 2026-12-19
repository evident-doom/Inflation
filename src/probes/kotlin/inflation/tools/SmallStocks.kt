package inflation.tools

import inflation.ecology.HexSmallLife
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place

/**
 * Do the small-life stocks fluctuate, and which of their limits hold them? For each stock (rodents, root diggers, insects,
 * pollinators, reptiles and amphibians, hares, hyrax, each bird kind): over the run, the whole map's total each week, its
 * mean and the coefficient of variation of the year means (the swing from year to year), and of the weeks (the swing within
 * a year); and the share of the stock (by weight) standing where it is at its limit: within 5% of the place's capacity
 * (hares, hyrax, birds, rodents) or of the flat cap (rodents, diggers, insects 3000, pollinators 100, reptiles 1000 kg/km²).
 * A stock held at its limit all the time cannot fluctuate, whatever its rates.
 *
 * Usage: small-stocks (--world NAME | --load FILE | --seed N ...) [--years N] (default 10)
 */
fun main(args: Array<String>) {
    val withYears = if (args.contains("--years")) args else args + listOf("--years", "10")
    val sim = FaunaCheckOptions.parse(withYears).start()
    val land = sim.land; val sl = sim.fauna.small; val n = land.n
    val birds = HexSmallLife.BIRDS
    val names = listOf("rodents", "diggers", "insects", "pollinators", "herps", "hares", "hyrax") + birds.map { it.name }
    val k = names.size
    fun stock(i: Int, p: Int): Float = when (i) {
        0 -> sl.rodents[p]; 1 -> sl.diggers[p]; 2 -> sl.insects[p]; 3 -> sl.pollinators[p]; 4 -> sl.herps[p]
        5 -> sl.hares[p]; 6 -> sl.hyrax[p]; else -> sl.bird[i - 7][p]
    }
    // (The place's capacity where it has one, and the flat cap the code clips it to.)
    fun capacity(i: Int, p: Int): Float = when (i) {
        0 -> sl.rodentRoom[p]; 5 -> sl.hareCapacity(Place(p)); 6 -> sl.hyraxCapacity(Place(p))
        in 7 until k -> sl.birdCapacityAt(i - 7, Place(p)); else -> Float.POSITIVE_INFINITY
    }
    fun flatCap(i: Int): Float = when (i) { 0, 1, 2 -> 3000f; 3 -> 100f; 4 -> HexSmallLife.HERP_MOST; else -> Float.POSITIVE_INFINITY }
    val total = DoubleArray(k); val atCap = DoubleArray(k); val atFlat = DoubleArray(k); val weight = DoubleArray(k)
    val yearSum = Array(k) { ArrayList<Double>() }; val weeks = Array(k) { ArrayList<Double>() }
    val acc = DoubleArray(k); var inYear = 0
    // (The same year means over the dry country, under 400 mm a year, and the wet, over 800 mm: where the rain swings most and least.)
    val dryAcc = DoubleArray(k); val wetAcc = DoubleArray(k)
    val dryYears = Array(k) { ArrayList<Double>() }; val wetYears = Array(k) { ArrayList<Double>() }
    val perYear = sim.stepsPerYear
    repeat(perYear * (withYears[withYears.indexOf("--years") + 1].toInt())) {
        sim.step()
        for (i in 0 until k) {
            var t = 0.0; var c = 0.0; var f = 0.0
            for (p in 0 until n) {
                val x = stock(i, p); if (x <= 0f) continue
                val w = x.toDouble() * land.areaKm2[p]
                t += w
                val rain = sl.annualRain[p]
                if (rain < 400f) dryAcc[i] += w else if (rain > 800f) wetAcc[i] += w
                if (x >= 0.95f * capacity(i, p)) c += w
                if (x >= 0.95f * flatCap(i)) f += w
            }
            total[i] += t; atCap[i] += c; atFlat[i] += f; weight[i] += t
            weeks[i].add(t); acc[i] += t
        }
        if (++inYear == perYear) {
            for (i in 0 until k) {
                yearSum[i].add(acc[i] / perYear); acc[i] = 0.0
                dryYears[i].add(dryAcc[i] / perYear); wetYears[i].add(wetAcc[i] / perYear); dryAcc[i] = 0.0; wetAcc[i] = 0.0
            }
            inYear = 0
        }
    }
    fun cv(v: List<Double>): Double { if (v.size < 2) return 0.0; val m = v.average(); return if (m <= 0.0) 0.0 else Math.sqrt(v.sumOf { (it - m) * (it - m) } / v.size) / m }
    println("small-stocks: stock | mean total t | CV of year means | CV of weeks | share at capacity (>=95%) | share at flat cap | CV of year means, dry country (<400 mm) | wet (>800 mm)")
    for (i in 0 until k) {
        val w = weight[i].coerceAtLeast(1e-9)
        println("%-14s | %10.1f | %.3f | %.3f | %.2f | %.2f | %.3f | %.3f".format(names[i], total[i] / weeks[i].size.coerceAtLeast(1) / 1000.0, cv(yearSum[i]), cv(weeks[i]), atCap[i] / w, atFlat[i] / w,
            cv(dryYears[i]), cv(wetYears[i])))
    }
}
