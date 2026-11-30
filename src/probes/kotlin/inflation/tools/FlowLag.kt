package inflation.tools

import inflation.ecology.FaunaKind
import inflation.ecology.HexFauna
import inflation.ecology.fix
import inflation.ecology.neighbourPlaces
import inflation.ecology.placeWorth
import inflation.ecology.spareHeads
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place

/**
 * Why a plant-eater does not stand on the thicker sward a step away (sward-trace: the aurochs' best neighbour had half
 * again its sward, the gazelle's a quarter): over the last year, sampled each step, by heads where each kind stands, the
 * place it stands on and the neighbouring place with the most sward (palatable herb, kg/km²) as the flow weighs them
 * ([placeWorth], [inflation.ecology.flow]): the sward; the share of their need the food there feeds them (those there as
 * fed as they were, and the food left, [spareHeads], over the heads there); the year's growth there as this week, before
 * and after its liking for the ground ([inflation.Tuning.groundLiking]); how hunted it has been lately; whether they can
 * drink there. And the shares of heads where the thicker place is worth more to the flow (so they go), worth less for its
 * food, for its liking, or for the rest (deaths), or has no water. Says whether they lag by the flow's step or the flow
 * does not find the thicker sward better.
 *
 * Usage: flow-lag (--world NAME | --load FILE | --seed N ...) [--years N] [--kinds a,b,...]
 */
fun main(args: Array<String>) {
    fun opt(name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args[it + 1] }
    val years = opt("--years")?.toInt() ?: 1
    val rest = args.toMutableList().also { i -> for (o in listOf("--years", "--kinds")) { val j = i.indexOf(o); if (j >= 0) { i.removeAt(j); i.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val fauna = sim.fauna; val n = land.n; val kinds = fauna.kinds
    val names = opt("--kinds")?.split(",")?.map { it.trim() } ?: listOf("gazelle", "onager", "wild horse", "aurochs", "elephant")
    val ks = names.mapNotNull { nm -> kinds.indexOfFirst { it.name == nm }.takeIf { it >= 0 } }
    fun sward(p: Int) = land.palatable[p] * land.plants.herb[p]
    // [kind][side 0 here, 1 thicker][0 sward, 1 food share, 2 growth, 3 worth, 4 liking, 5 hunted, 6 drinks]
    val acc = Array(kinds.size) { Array(2) { DoubleArray(7) } }
    // [kind][0 heads, 1 thicker worth more, 2 less: food, 3 less: liking, 4 less: the rest, 5 no water, 6 no thicker]
    val why = Array(kinds.size) { DoubleArray(7) }
    val perYear = sim.stepsPerYear; val total = years * perYear
    for (step in 0 until total) {
        sim.step()
        if (step < total - perYear) continue
        val weather = sim.weather
        for (k in ks) {
            val fk = FaunaKind(k); val a = fauna.adults[k]; val y = fauna.young[k]
            val fixed = HexFauna.WeekFixed(n); val t = HexFauna.scratch.get()
            fun heads(p: Int) = (a[p] + y[p]) * land.areaKm2[p]
            // (As the flow weighs a place: its food, in heads it feeds fully, over the heads there; its worth; and the growth before its liking.)
            fun weigh(p: Int, out: DoubleArray) {
                val pl = Place(p)
                if (!fixed.done[p]) fauna.fix(fk, pl, weather, t.outs, fixed)
                val h = heads(p)
                val food = if (fixed.drinks[p]) fauna.fed[k][p] * h + fauna.spareHeads(fk, pl, weather, t.pantry, t.bites) else 0f
                val w = fauna.placeWorth(fk, pl, fixed, h, food, t.parts)
                val like = if (fixed.drinks[p]) fixed.liking[p] else 1f
                out[0] = sward(p).toDouble(); out[1] = (if (h > 0f) minOf(1f, food / h) else if (food > 0f) 1f else 0f).toDouble()
                out[2] = (if (like > 0f) w / like else 0f).toDouble(); out[3] = w.toDouble(); out[4] = like.toDouble()
                out[5] = fauna.huntedLately[k][p].toDouble(); out[6] = if (fixed.drinks[p]) 1.0 else 0.0
            }
            val here = DoubleArray(7); val there = DoubleArray(7)
            for (p in 0 until n) {
                val h = heads(p).toDouble(); if (h <= 0.0) continue
                var best = -1; var bestSw = sward(p)
                fauna.neighbourPlaces(fk, Place(p)) { q -> if (sward(q) > bestSw) { bestSw = sward(q); best = q } }
                val v = why[k]; v[0] += h
                if (best < 0) { v[6] += h; continue }
                weigh(p, here); weigh(best, there)
                for (i in 0 until 7) { acc[k][0][i] += h * here[i]; acc[k][1][i] += h * there[i] }
                when {
                    there[6] == 0.0 -> v[5] += h
                    there[3] > here[3] -> v[1] += h
                    there[1] < here[1] -> v[2] += h
                    there[4] < here[4] && there[2] >= here[2] -> v[3] += h
                    else -> v[4] += h
                }
            }
        }
    }
    println("flow-lag, the last of $years years: by heads, the place each kind stands on and the neighbouring place with the most sward, as the flow weighs them")
    println("  side: sward kg/m² | food feeds of need | growth a year | liking | worth | hunted lately | can drink")
    for (k in ks) {
        val v = why[k]; val w = v[0]; if (w <= 0.0) continue
        val m = w - v[6]
        println("  ${kinds[k].name}")
        for (side in 0..1) { val x = acc[k][side]; if (m <= 0.0) break
            println("    %-8s %.3f | %.2f | %+.3f | %.2f | %.3f | %.3f | %.0f%%".format(if (side == 0) "here" else "thicker", x[0] / m, x[1] / m, x[2] / m, x[4] / m, x[3] / m, x[5] / m, 100 * x[6] / m)) }
        println("    thicker place: worth more (they go) %.0f%%; worth less for its food %.0f%%, its liking %.0f%%, the rest %.0f%%; no water %.0f%%; none thicker %.0f%%".format(
            100 * v[1] / w, 100 * v[2] / w, 100 * v[3] / w, 100 * v[4] / w, 100 * v[5] / w, 100 * v[6] / w))
    }
}
