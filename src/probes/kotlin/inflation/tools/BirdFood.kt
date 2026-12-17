package inflation.tools

import inflation.ecology.HexSmallLife
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place

/**
 * What the birds have to live on, month by month over a run: for each bird kind, the standing insects (kg/km², the kinds
 * [HexSmallLife.insectFood] but the soil animals), the fallen fruit and the seed (g/m²), herbs (kg/m²), the kind's weight
 * (kg/km²) and so the insects there are per kg of bird, weighted by the birds, and the share of the birds' weight standing
 * where the insects per kg of bird are under 2, 5 and 20 (where the birds could be short). Run to see how much the year's
 * insects, fruit and seed swing and whether the birds are anywhere short of them, before making their numbers follow them.
 *
 * Usage: bird-food (--world NAME | --load FILE | --seed N ...) [--years N] (default 3)
 */
fun main(args: Array<String>) {
    val withYears = if (args.contains("--years")) args else args + listOf("--years", "3")
    val years = withYears[withYears.indexOf("--years") + 1].toInt()
    val sim = FaunaCheckOptions.parse(withYears).start()
    val land = sim.land; val fauna = sim.fauna; val sl = fauna.small; val food = fauna.food; val n = land.n
    val birds = HexSmallLife.BIRDS
    // per kind and month: weight, insects*w, fruit*w, seed*w, herb*w, share under 2, 5, 20
    val acc = Array(birds.size) { Array(12) { DoubleArray(9) } }
    repeat(years * sim.stepsPerYear) {
        sim.step()
        val month = sim.weather.date.month
        for (k in birds.indices) for (p in 0 until n) {
            val x = sl.bird[k][p]; if (x <= 0f) continue
            val w = x.toDouble() * land.areaKm2[p]
            val ins = (sl.insects[p] + sl.pollinators[p] + sl.locusts[p] + sl.biting[p]).toDouble()
            val per = ins / x
            val v = acc[k][month]
            v[0] += w; v[1] += w * ins; v[8] += w * per
            if (food != null) { v[2] += w * food.fruit[p] * 1e3; v[3] += w * food.seeds[p] * 1e3 }
            v[4] += w * land.plants.herb[p]
            if (per < 2.0) v[5] += w; if (per < 5.0) v[6] += w; if (per < 20.0) v[7] += w
        }
    }
    println("bird-food: kind month | insects kg/km2 | insects per kg bird | fruit g/m2 | seed g/m2 | herb kg/m2 | share of birds under 2 | under 5 | under 20 insects per kg bird (all weighted by the birds' weight)")
    for (k in birds.indices) for (m in 0 until 12) {
        val v = acc[k][m]; if (v[0] <= 0.0) continue; val w = v[0]
        println("%-14s %2d | %7.1f | %6.1f | %6.2f | %6.2f | %5.2f | %.2f | %.2f | %.2f".format(birds[k].name, m + 1,
            v[1] / w, v[8] / w, v[2] / w, v[3] / w, v[4] / w, v[5] / w, v[6] / w, v[7] / w))
    }
}
