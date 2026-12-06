package inflation.tools

import inflation.ecology.Hazards
import inflation.ecology.growingShare
import inflation.ecology.madeFor
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place

/**
 * What a plant-eater's hunger costs it, by how fed it is where it stands, over [--weeks] (a year by default), weighted by
 * heads and weeks: its young to a grown one, the young it brings to maturity a grown one a year (as [inflation.ecology.breedAndDie]
 * grows them: a share 1/yearsToMaturity a year, on what they eat beyond their upkeep, [inflation.ecology.growingShare]), and the share of its heads there. So: whether the
 * hungry places, at or under its hunger line ([Hazards.hungerLine]), raise their young as the well fed do. And how fed it is
 * by how hard its ground is grazed, all the plant-eaters' year's need of plants against what the place grows of them
 * ([madeFor] by kind, summed): where the ground is grazed lightly its food does not run short, so fed there is the
 * ceiling its cropping and gut set.
 *
 * Usage: fed-and-growing (--world NAME | --load FILE | --seed N ...) [--weeks N] [--kinds a,b,c]
 */
fun main(args: Array<String>) {
    fun opt(n: String) = args.indexOf(n).takeIf { it >= 0 }?.let { args[it + 1] }
    val weeksArg = opt("--weeks")?.toInt()
    val rest = args.toMutableList().also { l -> for (o in listOf("--weeks", "--kinds")) { val j = l.indexOf(o); if (j >= 0) { l.removeAt(j); l.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val f = sim.fauna; val land = sim.land; val n = land.n
    val weeks = weeksArg ?: sim.stepsPerYear
    val eaters = f.kinds.indices.filter { val s = f.kinds[it]; !s.carnivore && !s.human && s.diet.animal < s.diet.plants }
    val shown = opt("--kinds")?.split(",")?.mapNotNull { nm -> f.kinds.indexOfFirst { it.name == nm }.takeIf { it >= 0 } } ?: eaters
    val fedEdges = floatArrayOf(0.5f, 0.6f, 0.7f, 0.8f, 0.9f)
    val pressEdges = floatArrayOf(0.1f, 0.25f, 0.5f, 1f, 2f)
    fun bin(x: Float, e: FloatArray) = e.indexOfFirst { x < it }.let { if (it < 0) e.size else it }
    // [kind][fed bin]: adult-weeks, young-weeks, young-weeks x the share of their rate they grow at.
    val byFed = Array(f.kinds.size) { Array(fedEdges.size + 1) { DoubleArray(3) } }
    // [kind][pressure bin]: head-weeks, head-weeks x fed.
    val byPress = Array(f.kinds.size) { Array(pressEdges.size + 1) { DoubleArray(2) } }
    repeat(weeks) {
        sim.step()
        for (p in 0 until n) {
            val pl = Place(p); val a = land.areaKm2[p].toDouble()
            var need = 0.0; var made = 0.0
            for (k in eaters) { val s = f.kinds[k]; val h = f.adults[k][p] + 0.5f * f.young[k][p]; if (!(h > 0f)) continue
                need += h * s.dailyIntakeKg * 365.0 * s.diet.plants / s.diet.total; made += s.diet.plants / s.diet.total * f.madeFor(s, pl) * 1e6 }
            val press = if (made > 0.0) (need / made).toFloat() else Float.MAX_VALUE
            for (k in eaters) {
                val ad = f.adults[k][p]; val yo = f.young[k][p]; if (!(ad + yo > 0f)) continue
                val fd = f.fed[k][p]
                val v = byFed[k][bin(fd, fedEdges)]
                v[0] += ad * a; v[1] += yo * a; v[2] += yo * a * growingShare(f.fedByFood[k][p], sim.land.tuning.youngGrowthFull)
                val w = byPress[k][bin(press, pressEdges)]; w[0] += (ad + yo) * a; w[1] += (ad + yo) * a * fd
            }
        }
    }
    println("fed-and-growing over $weeks weeks: by how fed where it stands, the young a grown one, the young matured a grown one a year, the share of its heads; and fed by how hard its ground is grazed")
    fun fl(i: Int, e: FloatArray) = when (i) { 0 -> "<%.2f".format(e[0]); e.size -> ">%.2f".format(e.last()); else -> "%.2f-%.2f".format(e[i - 1], e[i]) }
    for (k in shown) {
        val s = f.kinds[k]
        val all = byFed[k].sumOf { it[0] + it[1] }; if (all <= 0.0) continue
        println()
        println("%s (hunger line %.2f, years to grow %.1f, most young a mother a year %.2f):".format(s.name, Hazards.hungerLine(s), s.yearsToMaturity, s.youngPerFemale))
        print("  by fed:      ")
        println(byFed[k].withIndex().filter { it.value[0] > 0.0 }.joinToString("  ") { (i, v) ->
            "%s: %.2f young, %.2f grown a yr, %.0f%%".format(fl(i, fedEdges), v[1] / v[0], v[2] / v[0] / s.yearsToMaturity, 100 * (v[0] + v[1]) / all) })
        print("  by grazing:  ")
        println(byPress[k].withIndex().filter { it.value[0] > 0.0 }.joinToString("  ") { (i, w) ->
            "need/made %s: fed %.2f, %.0f%%".format(fl(i, pressEdges), w[1] / w[0], 100 * w[0] / all) })
    }
}
