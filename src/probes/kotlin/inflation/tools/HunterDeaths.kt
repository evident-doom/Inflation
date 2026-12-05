package inflation.tools

import inflation.ecology.trace.Tally
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Date

/**
 * What the beasts of prey die of, cause by cause as the residents' ledger keeps them ([inflation.ecology.HexFauna.deaths]),
 * over [--weeks] (a year by default): each hunter's deaths by each cause, its share of them, and its heads and how fed,
 * head-weighted, at the run's end. [LimitsCheck] lumps hunger, thirst, cold, heat, snow, fire, flood and want of protein
 * as food and weather; this splits them.
 *
 * Usage: hunter-deaths (--world NAME | --load FILE | --seed N ...) [--weeks N]
 */
fun main(args: Array<String>) {
    val weeksArg = args.indexOf("--weeks").takeIf { it >= 0 }?.let { args[it + 1].toInt() }
    val rest = args.toMutableList().also { l -> val j = l.indexOf("--weeks"); if (j >= 0) { l.removeAt(j); l.removeAt(j) } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val f = sim.fauna; val land = sim.land
    val weeks = weeksArg ?: (Date.DAYS_PER_YEAR / sim.cfg.daysPerStep)
    val hunters = f.kinds.indices.filter { f.kinds[it].carnivore }
    val names = hunters.associateBy { f.kinds[it].name }
    val by = hunters.associateWith { HashMap<String, Double>() }
    repeat(weeks) {
        sim.step()
        for ((key, v) in f.deaths) {
            val k = names[Tally.kindOf(key)] ?: continue
            by[k]!!.merge(Tally.whatOf(key), v, Double::plus)
        }
    }
    println("hunter-deaths over $weeks weeks")
    for (k in hunters) {
        val s = f.kinds[k]
        var heads = 0.0; var fed = 0.0
        for (p in 0 until land.n) { val h = ((f.adults[k][p] + f.young[k][p]) * land.areaKm2[p]).toDouble(); heads += h; fed += h * f.fed[k][p] }
        val m = by[k]!!; val all = m.values.sum()
        println()
        println("%s: %.0f heads, fed %.2f, %.0f deaths over the run (%.2f a head)".format(s.name, heads, if (heads > 0) fed / heads else 0.0, all, if (heads > 0) all / heads else 0.0))
        for ((what, v) in m.entries.sortedByDescending { it.value }) println("   %-28s %10.0f %5.1f%%".format(what, v, 100 * v / all))
    }
}
