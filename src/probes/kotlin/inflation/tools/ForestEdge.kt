package inflation.tools

import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome

/**
 * Whether the forest's people live in the forest or on its edge, from a saved world as it stands: the closed-woods places
 * (temperate, conifer, floodplain and swamp forest) split by how many of their neighbouring places are open country
 * (none; some; most), each with its share of the forest's land and of its people, and people per 1000 km². For the forest
 * ceiling (2026-12-31): forest bands dig most of their bulbs in open country next door, so the forest's density may be
 * the edge's. Then the same split for the whole land, by any kind of country.
 *
 * Usage: forest-edge (--world NAME | --load FILE | --seed N ...)
 */
fun main(args: Array<String>) {
    val o = FaunaCheckOptions.parse((args.toList() + listOf("--years", "0")).toTypedArray())
    val sim = o.start()
    val land = sim.land
    val woods = setOf(Biome.TEMPERATE_FOREST, Biome.CONIFER_FOREST, Biome.FLOODPLAIN_FOREST, Biome.SWAMP_FOREST)
    val people = DoubleArray(land.n)
    for (g in sim.groups.groups) if (g.alive && g.band != null) people[g.place.i] += g.size.toDouble()
    fun isWood(p: Int) = Biome.entries[land.country.kind[p]] in woods
    // (Bins: 0 = no open neighbour, 1 = under half open, 2 = half or more open.)
    val area = DoubleArray(3); val folk = DoubleArray(3)
    for (p in 0 until land.n) {
        if (land.areaKm2[p] <= 0f || Biome.entries[land.country.kind[p]] != Biome.TEMPERATE_FOREST) continue
        val nb = land.neighbours[p].filter { land.areaKm2[it] > 0f && Biome.entries[land.country.kind[it]] != Biome.ICE_AND_ROCK }
        val open = nb.count { !isWood(it) }
        val bin = if (open == 0) 0 else if (2 * open < nb.size) 1 else 2
        area[bin] += land.areaKm2[p].toDouble(); folk[bin] += people[p]
    }
    val a = area.sum(); val f = folk.sum()
    println("forest-edge, temperate forest places by their open neighbours (share of the forest's land, of its people, people per 1000 km²):")
    listOf("no open neighbour", "some open", "half or more open").forEachIndexed { i, l ->
        println("  %-20s land %4.0f%%  people %4.0f%%  %6.1f per 1000 km²".format(l, 100 * area[i] / a, 100 * folk[i] / f.coerceAtLeast(1.0), 1000 * folk[i] / area[i].coerceAtLeast(1.0)))
    }
    println("  all temperate forest %6.1f per 1000 km²".format(1000 * f / a))
}
