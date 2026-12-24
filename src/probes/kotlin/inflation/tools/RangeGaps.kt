package inflation.tools

import inflation.ecology.usualAt
import inflation.EnumFloats
import inflation.ecology.Danger
import inflation.ecology.Growth
import inflation.ecology.disease
import inflation.ecology.growthParts
import inflation.ecology.stayOdds
import inflation.ecology.FaunaKind
import inflation.ecology.foodScale
import inflation.ecology.suits
import inflation.ecology.adultShare
import inflation.ecology.arriveOdds
import inflation.ecology.climateSuits
import inflation.ecology.drinks
import inflation.ecology.fedAt
import inflation.ecology.huntersFood
import inflation.ecology.neighbourPlaces
import inflation.ecology.outranked
import inflation.ecology.pressure
import inflation.ecology.preyBiomass
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place
import kotlin.math.min

/**
 * Why each resident hunter holds so little of the country it could live in. Over the last year, every step, the places
 * where it could live (it can drink there, the climate suits it at least half, [climateSuits], and there is game of its
 * size, [preyBiomass]) are split by how far they lie from the places it holds (0.01 a km² or more, as kind-density counts
 * them): held, next door (one step), 2-3 steps, 4 or more. For each, by area: the share of that land; its heads a km²;
 * its room ([inflation.ecology.HexFauna.usualAt]); its food ([huntersFood], kg/km²); what moving reckons the place worth
 * ([inflation.ecology.HexFauna.worth]) against the held places'; its fed for a newcomer ([fedAt]); the share of a stronger
 * party putting it off ([outranked]); people's pressure ([pressure]); and the week's deaths of newcomers ([arriveOdds]) with
 * the share of them by hunger, strife, being hunted, crowding and plague, and the rest. Says whether the empty land is
 * empty because none reach it, because those that reach it die, or because it is worth less to them.
 *
 * A plant-eater named in --kinds is read the same way, its food the place's food against its country's
 * ([foodScale], 1 the mean) times 1000, with its liking for the ground ([suits]) in place of the outranked column.
 * With --country NAME (as "mediterranean woodland"), only the places of that kind of country are counted.
 *
 * Usage: range-gaps (--world NAME | --load FILE | --seed N ...) [--years N] [--kinds a,b,...] [--country NAME] (the last year is reported)
 */
fun main(args: Array<String>) {
    fun opt(name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args[it + 1] }
    val years = opt("--years")?.toInt() ?: 1
    val rest = args.toMutableList().also { i -> for (o in listOf("--years", "--kinds", "--country")) { val j = i.indexOf(o); if (j >= 0) { i.removeAt(j); i.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val fauna = sim.fauna; val n = land.n
    val kinds = fauna.kinds
    val names = opt("--kinds")?.split(",")?.map { it.trim() }
    val hunters = kinds.indices.filter { !kinds[it].human && (if (names == null) kinds[it].carnivore else kinds[it].name in names) }
    val country = opt("--country")?.let { c -> inflation.world.Biome.entries.first { it.label == c }.ordinal }
    val classes = listOf("held", "next door", "2-3 steps", "4+ steps")
    // [kind][0 land, 1 drinks, 2 and climate, 3 and game] km², what each filter keeps
    val kept = Array(kinds.size) { DoubleArray(4) }
    // [kind][class][0 km², 1 heads, 2 room, 3 food, 4 worth, 5 fed, 6 outranked, 7 pressure, 8 newcomer deaths, 9 hunger, 10 strife, 11 hunted, 12 crowd+plague, 13 rest]
    val acc = Array(kinds.size) { Array(classes.size) { DoubleArray(14) } }
    // [kind][class][0 heads km², 1 week deaths staying, 2 hunger, 3 strife, 4 hunted, 5 disease, 6 cold+heat, 7 born a grown one, 8 grown die, 9 young die, 10 net a week, 11 fed]
    val stand = Array(kinds.size) { Array(classes.size) { DoubleArray(14) } }
    val out = EnumFloats<Danger>(FloatArray(Danger.entries.size))
    val parts = EnumFloats<Growth>(FloatArray(Growth.entries.size))
    val dist = IntArray(n)
    val perYear = sim.stepsPerYear; val total = years * perYear
    // Each place's class as the year began, and the heads then and at the end in the places of each class so (moves and births and deaths all in).
    val startClass = Array(kinds.size) { IntArray(n) { -1 } }
    val startEnd = Array(kinds.size) { Array(classes.size) { DoubleArray(2) } }
    for (step in 0 until total) {
        sim.step()
        if (step < total - perYear) continue
        val weather = sim.weather
        for (k in hunters) {
            val s = kinds[k]; val fk = FaunaKind(k)
            val a = fauna.adults[k]; val y = fauna.young[k]
            // Steps from the held places, breadth first over the ways the kind walks.
            dist.fill(Int.MAX_VALUE)
            var frontier = ArrayList<Int>()
            for (p in 0 until n) if (a[p] + y[p] >= 0.01f) { dist[p] = 0; frontier.add(p) }
            var d = 0
            while (frontier.isNotEmpty() && d < 4) {
                d++
                val next = ArrayList<Int>()
                for (p in frontier) fauna.neighbourPlaces(fk, Place(p)) { q -> if (dist[q] == Int.MAX_VALUE) { dist[q] = d; next.add(q) } }
                frontier = next
            }
            if (step == total - perYear) for (p in 0 until n) { val c = when (dist[p]) { 0 -> 0; 1 -> 1; 2, 3 -> 2; else -> 3 }; startClass[k][p] = c; startEnd[k][c][0] += (a[p] + y[p]) * land.areaKm2[p].toDouble() }
            if (step == total - 1) for (p in 0 until n) { val c = startClass[k][p]; if (c >= 0) startEnd[k][c][1] += (a[p] + y[p]) * land.areaKm2[p].toDouble() }
            var heldWorth = 0.0; var heldKm2 = 0.0
            for (p in 0 until n) if (dist[p] == 0) { heldWorth += fauna.worth[k][p] * land.areaKm2[p]; heldKm2 += land.areaKm2[p] }
            val ref = if (heldKm2 > 0.0 && heldWorth > 0.0) heldWorth / heldKm2 else 1.0
            for (p in 0 until n) {
                val pl = Place(p)
                if (country != null && land.country.kind[p] != country) continue
                val km = land.areaKm2[p].toDouble(); val kk = kept[k]; kk[0] += km
                if (!fauna.drinks(s, pl)) continue; kk[1] += km
                if (fauna.climateSuits(s, pl) < 0.5f) continue; kk[2] += km
                if (s.carnivore && fauna.preyBiomass(s, pl) <= 0f) continue; kk[3] += km
                val c = when (dist[p]) { 0 -> 0; 1 -> 1; 2, 3 -> 2; else -> 3 }
                val km2 = land.areaKm2[p].toDouble()
                val v = acc[k][c]
                v[0] += km2; v[1] += km2 * (a[p] + y[p]); v[2] += km2 * fauna.usualAt(k, pl); v[3] += km2 * (if (s.carnivore) fauna.huntersFood(s, pl) else 1000f * fauna.foodScale(k, pl))
                v[4] += km2 * fauna.worth[k][p] / ref
                val f = fauna.fedAt(fk, pl, weather)
                v[5] += km2 * f; v[6] += km2 * (if (s.carnivore) fauna.outranked(s, pl) else fauna.suits(s, pl)); v[7] += km2 * fauna.pressure(fk, pl)
                out.fill(0f)
                val die = min(1f, fauna.arriveOdds(fk, pl, weather, out, f))
                if (!die.isFinite()) continue
                v[8] += km2 * die
                val crowd = out[Danger.CROWD] + out[Danger.OUTBREAK] + out[Danger.SICK]
                val named = min(1f, out[Danger.HUNGER]) + min(1f, out[Danger.STRIFE]) + min(1f, out[Danger.HUNTED]) + min(1f, crowd)
                v[9] += km2 * min(1f, out[Danger.HUNGER]); v[10] += km2 * min(1f, out[Danger.STRIFE]); v[11] += km2 * min(1f, out[Danger.HUNTED]); v[12] += km2 * min(1f, crowd)
                v[13] += km2 * (die - named).coerceAtLeast(0f)
                // Where it stands: its week as it is there, by heads.
                val heads = a[p] + y[p]; if (heads <= 0f) continue
                val hw = km2 * heads; val u = stand[k][c]
                out.fill(0f)
                val stay = min(1f, fauna.stayOdds(fk, pl, weather, out))
                u[0] += hw; u[1] += hw * stay; u[2] += hw * min(1f, out[Danger.HUNGER]); u[3] += hw * min(1f, out[Danger.STRIFE])
                u[4] += hw * min(1f, out[Danger.HUNTED]); u[5] += hw * min(1f, out.disease()); u[6] += hw * min(1f, out[Danger.COLD] + out[Danger.HEAT])
                val ypg = if (a[p] > 0f) y[p] / a[p] else 0f
                out.fill(0f)
                val net = fauna.growthParts(fk, pl, weather, out, ypg, fauna.reserve[k][p], parts, fauna.fed[k][p], heads)
                u[7] += hw * parts[Growth.BORN]; u[8] += hw * parts[Growth.GROWN_DIE]; u[9] += hw * parts[Growth.YOUNG_DIE]; u[10] += hw * net
                u[11] += hw * fauna.fed[k][p]; u[12] += km2 * a[p]; u[13] += km2 * y[p]
            }
        }
    }
    println("range-gaps: last of $years years, means over its steps, by area, over the land each hunter could live on (drinks, climate fits >= 0.5, game of its size)")
    println("  class | share of that land | heads/km² | room/km² | food kg/km² | worth (held = 1) | fed | outranked | people's pressure | newcomers' week deaths, each at most 1: all (hunger, strife, hunted, crowd+plague, rest)")
    for (k in hunters) {
        val all = acc[k].sumOf { it[0] }
        val kk = kept[k]; println(kinds[k].name + ": land kept by the filters, km² a step: all %.0f, drinks %.0f, climate %.0f, game %.0f".format(kk[0] / perYear, kk[1] / perYear, kk[2] / perYear, kk[3] / perYear))
        for (c in classes.indices) { val v = acc[k][c]; if (v[0] <= 0.0) continue; val w = v[0]
            println("  %-9s %4.0f%% | %.4f | %.4f | %7.0f | %5.2f | %.2f | %.2f | %.2f | %.4f (%.4f, %.4f, %.4f, %.4f, %.4f)".format(classes[c], 100 * w / all,
                v[1] / w, v[2] / w, v[3] / w, v[4] / w, v[5] / w, v[6] / w, v[7] / w, v[8] / w, v[9] / w, v[10] / w, v[11] / w, v[12] / w, v[13] / w)) }
        println("  heads in the places of each class as the year began, then and at its end: " + classes.indices.joinToString("; ") { c -> "%s %.0f -> %.0f".format(classes[c], startEnd[k][c][0], startEnd[k][c][1]) })
        println("  where it stands, by heads: class | young to a grown one | fed | week deaths staying, each at most 1: all (hunger, strife, hunted, disease, cold+heat) | a week: born a grown one, grown die, young die, net a head")
        for (c in classes.indices) { val u = stand[k][c]; if (u[0] <= 0.0) continue; val w = u[0]
            println("  %-9s %.2f | %.2f | %.4f (%.4f, %.4f, %.4f, %.4f, %.4f) | %.4f, %.4f, %.4f, %+.4f".format(classes[c], u[13] / u[12].coerceAtLeast(1e-12), u[11] / w, u[1] / w, u[2] / w, u[3] / w, u[4] / w, u[5] / w, u[6] / w,
                u[7] / w, u[8] / w, u[9] / w, u[10] / w)) }
    }
}
