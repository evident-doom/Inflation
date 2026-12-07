package inflation.tools

import inflation.ecology.Catalogue
import inflation.tools.fauna.FaunaCheckOptions

/**
 * Where a kind taken out ([inflation.Tuning.absentKinds]) comes back from: each step for a few weeks, its heads as residents,
 * in groups, in the bands' herds and as their dogs.
 *
 * Usage: absent-trace KIND (--load FILE ...) [--steps N]
 */
fun main(args: Array<String>) {
    val kind = args[0]
    val steps = args.indexOf("--steps").takeIf { it >= 0 }?.let { args[it + 1].toInt() } ?: 6
    val rest = args.drop(1).toMutableList().also { i -> val j = i.indexOf("--steps"); if (j >= 0) { i.removeAt(j); i.removeAt(j) } }
    val sim = FaunaCheckOptions.parse(rest.toTypedArray()).start()
    FaunaCheckOptions.removeKinds(sim, setOf(kind))
    val fauna = sim.fauna; val k = fauna.kinds.indexOfFirst { it.name == kind }; val ci = Catalogue.all.indexOfFirst { it.name == kind }
    fun report(label: String) {
        var res = 0.0; var resPlaces = 0
        if (k >= 0) for (p in 0 until fauna.adults[k].size) { val h = (fauna.adults[k][p] + fauna.young[k][p]) * sim.land.areaKm2[p]; if (h > 0) { res += h; resPlaces++ } }
        var grp = 0; var herds = 0.0; var dogs = 0.0
        for (g in sim.groups.groups) {
            if (g.alive && g.species.name == kind) grp += g.adults + g.young
            val b = g.band ?: continue
            if (k >= 0 && k < b.herds.herd.size) herds += b.herds.herd[k] + b.herds.herdYoung.getOrElse(k) { 0f }
            if (ci < b.dogs.kept.size) dogs += b.dogs.kept[ci]
        }
        println("%s: residents %.1f in %d places, groups %d, bands' herds %.1f, dogs %.1f".format(label, res, resPlaces, grp, herds, dogs))
    }
    report("taken out")
    for (s in 1..steps) { sim.step(); report("step $s") }
}
