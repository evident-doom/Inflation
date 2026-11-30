package inflation.tools

import inflation.ecology.Territories
import inflation.ecology.preyBiomass
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome
import inflation.world.Place

/**
 * Each resident hunter's density against the prey it lives on, place by place, next to its family's field line
 * ([Territories], /mnt/project-files/design/2026-11-30-territories-from-prey.md): the places binned by the prey it lives on
 * there lately ([inflation.ecology.HexFauna.gameMean], kg/km²), and for each bin its land, the hunter's heads/km² (grown and
 * young), what its territories hold there ([inflation.ecology.HexFauna.holdersAt]), the field line at the bin's mean prey
 * where one is sourced, and its density over the line. Then, by kind of country, the hunter's heads/km² against its field
 * range ([inflation.ecology.Species.fieldKm2]). For judging a run by its distance from the field, not against another arm.
 *
 * Usage: runTool -Pmain=inflation.tools.HuntersOnPreyKt -PtoolArgs="(--world NAME | --load FILE ...) [--weeks N]"
 */
fun main(args: Array<String>) {
    val weeks = args.indexOf("--weeks").takeIf { it >= 0 }?.let { args[it + 1].toInt() } ?: 4
    val rest = args.toMutableList().also { i -> val j = i.indexOf("--weeks"); if (j >= 0) { i.removeAt(j); i.removeAt(j) } }
    val sim = FaunaCheckOptions.parse(rest.toTypedArray()).start()
    repeat(weeks) { sim.step() }
    val land = sim.land; val fauna = sim.fauna; val n = land.n
    val edges = floatArrayOf(0f, 10f, 30f, 100f, 300f, 1000f, 3000f, Float.MAX_VALUE)
    val biomes = Biome.entries
    println("Hunters on their prey after $weeks weeks: by the prey each lives on (kg/km²); heads/km², holders/km², field line/km², heads over the line")
    for ((k, s) in fauna.kinds.withIndex()) {
        if (!s.carnivore || fauna.gameMean[k].isEmpty()) continue
        val nb = edges.size - 1
        val area = DoubleArray(nb); val heads = DoubleArray(nb); val holders = DoubleArray(nb); val prey = DoubleArray(nb)
        val bArea = DoubleArray(biomes.size); val bHeads = DoubleArray(biomes.size)
        for (p in 0 until n) {
            val a = land.areaKm2[p].toDouble(); if (a <= 0.0) continue
            val d = (fauna.adults[k][p] + fauna.young[k][p]).toDouble()
            val b = sim.hw.placeBiome[p]; bArea[b] += a; bHeads[b] += d * a
            val m = if (s.territories?.onGame == true) fauna.preyBiomass(s, Place(p)) else fauna.gameMean[k][p]; if (m.isNaN()) continue
            val i = (0 until nb).first { m < edges[it + 1] }
            area[i] += a; heads[i] += d * a; prey[i] += m * a; holders[i] += fauna.holdersAt(k, Place(p)) * a
        }
        val t = s.territories
        println("  ${s.name} (${t?.let { it::class.simpleName } ?: "unsourced: ${Territories.UNSOURCED_TIMES_USUAL} x usual"}; field ${s.fieldKm2})")
        for (i in 0 until nb) {
            if (area[i] <= 0.0) continue
            val mp = prey[i] / area[i]; val hd = heads[i] / area[i]
            val line = t?.holdersKm2(mp.toFloat())?.toDouble()
            val hi = if (edges[i + 1] == Float.MAX_VALUE) "+" else "-%.0f".format(edges[i + 1])
            println("    prey %.0f%s (mean %.0f), %.0f km²: heads %.4f, holders %.4f, line %s, over the line %s".format(
                edges[i], hi, mp, area[i], hd, holders[i] / area[i],
                line?.let { "%.4f".format(it) } ?: "-", line?.let { "%.2f".format(hd / it) } ?: "-"))
        }
        val f = s.fieldKm2
        println("    by country: " + biomes.indices.filter { bArea[it] > 0.0 && bHeads[it] > 0.0 }.joinToString(" | ") { b ->
            val v = bHeads[b] / bArea[b]
            val mark = if (f == null) "" else if (v < f.start) " UNDER" else if (v > f.endInclusive) " OVER" else ""
            "%s %.4f%s".format(biomes[b].name.lowercase().replace('_', ' '), v, mark)
        })
    }
}
