package inflation.tools

import inflation.ecology.Species
import inflation.ecology.preyBiomass
import inflation.ecology.suits
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Hex
import inflation.world.Place

/**
 * What holds a pack hunter (leopard, cheetah) where it is, over the last year, sampled each step:
 * - its packs by how fed they were over the step (under half, half to 0.9, 0.9 and over), by grown heads: their share; how
 *   well the place suits them ([suits]); the game of their size there ([preyBiomass], kg/km²); the resident hunters much
 *   the stronger there (a usual party over twice as strong as its own, kg/km²); the other hunters of about its size (a
 *   third to three times its weight, not much the stronger: residents and other packs, kg/km²); and the shares that made
 *   no kill of their own in the step, held no ground, and had young;
 * - the land that suits it ([suits] 1 or more), by area, as it lies from its packs: in a hex a pack of it stands in, next
 *   to one, or farther; each with its share of that land and the same means. Says whether its hungry packs stand where
 *   game is short or where the stronger are, and whether the good land it leaves empty is empty for want of game, for the
 *   stronger hunters, or for being out of its reach.
 *
 * Usage: pack-room (--world NAME | --load FILE | --seed N ...) [--years N] [--kinds a,b,...]
 */
fun main(args: Array<String>) {
    fun opt(name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args[it + 1] }
    val years = opt("--years")?.toInt() ?: 1
    val rest = args.toMutableList().also { i -> for (o in listOf("--years", "--kinds")) { val j = i.indexOf(o); if (j >= 0) { i.removeAt(j); i.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val fauna = sim.fauna; val n = land.n; val kinds = fauna.kinds; val gs = sim.groups
    val names = opt("--kinds")?.split(",")?.map { it.trim() } ?: listOf("leopard", "cheetah")
    val packs = gs.kinds.filter { it.name in names && !it.human }
    fun party(s: Species) = (if (s.foragingParty > 0) minOf(s.foragingParty, s.groupSize) else s.groupSize).toFloat()
    fun strength(s: Species) = party(s) * s.massKg * s.ferocity
    val hexOf = fauna.hw.placeHex; val map = fauna.hex
    val fedNames = listOf("under half", "half to 0.9", "0.9 and over")
    val landNames = listOf("in a hex it stands in", "next to one", "farther")
    for (s in packs) println("pack-room: ${s.name}, much stronger: " + kinds.filter { it.carnivore && !it.human && strength(it) > 2f * strength(s) }.joinToString { it.name } +
        "; about its size: " + (kinds + gs.kinds).filter { it !== s && it.carnivore && !it.human && it.massKg in s.massKg / 3f..s.massKg * 3f && strength(it) <= 2f * strength(s) }.joinToString { it.name })
    // [pack][class][0 weight, 1 suits, 2 prey, 3 stronger, 4 like-sized, 5 no kill, 6 homeless, 7 with young]
    val byFed = Array(packs.size) { Array(3) { DoubleArray(8) } }
    // [pack][class][0 km², 1 suits, 2 prey, 3 stronger, 4 like-sized]
    val byLand = Array(packs.size) { Array(3) { DoubleArray(5) } }
    val heads = Array(packs.size) { FloatArray(n) }
    val perYear = sim.stepsPerYear; val total = years * perYear
    for (step in 0 until total) {
        sim.step()
        if (step < total - perYear) continue
        // Heads of each pack kind a km² at each place.
        val packKm2 = HashMap<Species, FloatArray>()
        for (g in gs.groups) { if (!g.alive || g.species.human) continue
            packKm2.getOrPut(g.species) { FloatArray(n) }[g.place.i] += g.size / land.areaKm2[g.place.i] }
        for ((pi, s) in packs.withIndex()) {
            val mine = strength(s)
            val stronger = kinds.withIndex().filter { (_, o) -> o.carnivore && !o.human && strength(o) > 2f * mine }.map { it.index }
            val like = kinds.withIndex().filter { (_, o) -> o !== s && o.carnivore && !o.human && o.massKg in s.massKg / 3f..s.massKg * 3f && strength(o) <= 2f * mine }.map { it.index }
            val likePacks = gs.kinds.filter { o -> o !== s && o.carnivore && !o.human && o.massKg in s.massKg / 3f..s.massKg * 3f && strength(o) <= 2f * mine }
            fun strongerAt(p: Int) = stronger.sumOf { ((fauna.adults[it][p] + fauna.young[it][p]) * kinds[it].massKg).toDouble() }
            fun likeAt(p: Int) = like.sumOf { ((fauna.adults[it][p] + fauna.young[it][p]) * kinds[it].massKg).toDouble() } +
                likePacks.sumOf { o -> ((packKm2[o]?.get(p) ?: 0f) * o.massKg).toDouble() }
            for (g in gs.groups) { if (!g.alive || g.species !== s) continue
                val p = g.place.i; val w = g.adults.toDouble()
                val c = if (g.fed < 0.5f) 0 else if (g.fed < 0.9f) 1 else 2
                val v = byFed[pi][c]
                v[0] += w; v[1] += w * fauna.suits(s, g.place); v[2] += w * fauna.preyBiomass(s, g.place); v[3] += w * strongerAt(p); v[4] += w * likeAt(p)
                if (!g.stepKilled) v[5] += w; if (g.home.none) v[6] += w; if (g.young > 0) v[7] += w
            }
            // Hexes it stands in, and next to them.
            val own = packKm2[s] ?: FloatArray(n)
            val stood = BooleanArray(map.size); for (p in 0 until n) if (own[p] > 0f) stood[hexOf[p].i] = true
            val near = BooleanArray(map.size)
            for (h in 0 until map.size) if (stood[h]) for (d in 0 until 6) { val q = map.neighbour(Hex(h), d); if (!q.none) near[q.i] = true }
            for (p in 0 until n) {
                val pl = Place(p); val su = fauna.suits(s, pl); if (su < 1f) continue
                val h = hexOf[p].i; val c = if (stood[h]) 0 else if (near[h]) 1 else 2
                val a = land.areaKm2[p].toDouble(); val v = byLand[pi][c]
                v[0] += a; v[1] += a * su; v[2] += a * fauna.preyBiomass(s, pl); v[3] += a * strongerAt(p); v[4] += a * likeAt(p)
            }
            for (p in 0 until n) heads[pi][p] = own[p]
        }
    }
    for ((pi, s) in packs.withIndex()) {
        println("${s.name}, its packs by how fed over the step, by grown heads: share | suits | game of its size kg/km² | much stronger hunters kg/km² | like-sized hunters kg/km² | no kill of its own, no ground, with young")
        val all = byFed[pi].sumOf { it[0] }
        for (c in 0 until 3) { val v = byFed[pi][c]; if (v[0] <= 0.0) continue; val w = v[0]
            println("  %-12s %5.1f%% | %.2f | %6.0f | %5.1f | %5.1f | %3.0f%%, %3.0f%%, %3.0f%%".format(fedNames[c], 100 * w / all, v[1] / w, v[2] / w, v[3] / w, v[4] / w, 100 * v[5] / w, 100 * v[6] / w, 100 * v[7] / w)) }
        println("${s.name}, the land that suits it (suits 1 or more), by area: share | suits | game of its size kg/km² | much stronger kg/km² | like-sized kg/km²")
        val km = byLand[pi].sumOf { it[0] }
        for (c in 0 until 3) { val v = byLand[pi][c]; if (v[0] <= 0.0) continue; val a = v[0]
            println("  %-22s %5.1f%% | %.2f | %6.0f | %5.1f | %5.1f".format(landNames[c], 100 * a / km, v[1] / a, v[2] / a, v[3] / a, v[4] / a)) }
        println("  (land that suits it: %.0f km² a step on average)".format(km / perYear))
    }
}
