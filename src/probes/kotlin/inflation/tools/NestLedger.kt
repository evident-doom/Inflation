package inflation.tools

import inflation.ecology.trace.Tally
import inflation.ecology.hatching
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place

/**
 * The ground nesters' year as the model books it, read from the residents' own week sums, not the history file: for each
 * kind that lays on the ground ([inflation.ecology.Species.nestDays]), its heads (grown and young), the young hatched
 * ([inflation.ecology.HexFauna.bornThisWeek]), the eggs the robbers took ([inflation.ecology.HexFauna.eggsTakenThisWeek]),
 * its deaths by cause ([inflation.ecology.HexFauna.deaths]), and, by heads, the share of nests that hatch where it stands
 * ([hatching]) and the robbers' weight a km² there ([inflation.ecology.HexFauna.nestRobbers]), over the last year.
 *
 * Usage: nest-ledger (--world NAME | --load FILE | --seed N ...) [--years N]
 */
fun main(args: Array<String>) {
    fun opt(name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args[it + 1] }
    val years = opt("--years")?.toInt() ?: 1
    val rest = args.toMutableList().also { i -> val j = i.indexOf("--years"); if (j >= 0) { i.removeAt(j); i.removeAt(j) } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val fauna = sim.fauna; val n = land.n; val kinds = fauna.kinds
    val nesters = kinds.indices.filter { kinds[it].nestDays > 0f }
    val heads = DoubleArray(kinds.size); val young = DoubleArray(kinds.size); val born = DoubleArray(kinds.size); val taken = DoubleArray(kinds.size)
    val hatch = DoubleArray(kinds.size); val robbers = DoubleArray(kinds.size); val w = DoubleArray(kinds.size)
    val deaths = Array(kinds.size) { java.util.TreeMap<String, Double>() }
    val perYear = sim.stepsPerYear; val total = years * perYear
    for (step in 0 until total) {
        sim.step()
        if (step < total - perYear) continue
        for (k in nesters) {
            val s = kinds[k]; val a = fauna.adults[k]; val y = fauna.young[k]
            born[k] += fauna.bornThisWeek[k]; taken[k] += fauna.eggsTakenThisWeek[k]
            for (p in 0 until n) {
                val hw = ((a[p] + y[p]) * land.areaKm2[p]).toDouble()
                heads[k] += a[p] * land.areaKm2[p] / perYear; young[k] += y[p] * land.areaKm2[p] / perYear
                if (hw <= 0.0) continue
                w[k] += hw; hatch[k] += hw * fauna.hatching(s, Place(p)); robbers[k] += hw * fauna.nestRobbers[p]
            }
        }
        for ((key, v) in fauna.deaths) { val k = kinds.indexOfFirst { it.name == Tally.kindOf(key) }; if (k in nesters) deaths[k].merge(Tally.whatOf(key), v, Double::plus) }
    }
    println("nest-ledger: the last of $years years, the ground nesters as the model books them")
    for (k in nesters) {
        val all = deaths[k].values.sum()
        println("%s: grown %.0f, young %.0f (means); hatched %.0f, eggs taken %.0f (%.1f%% of the clutches' eggs); deaths %.0f: %s".format(kinds[k].name,
            heads[k], young[k], born[k], taken[k], 100 * taken[k] / (born[k] + taken[k]).coerceAtLeast(1e-9), all,
            deaths[k].entries.sortedByDescending { it.value }.take(8).joinToString(", ") { "%s %.0f".format(it.key, it.value) }))
        println("  where they stand, by heads: nests hatching %.3f, robbers %.2f kg/km²".format(hatch[k] / w[k].coerceAtLeast(1e-12), robbers[k] / w[k].coerceAtLeast(1e-12)))
    }
}
