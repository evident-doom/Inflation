package inflation.tools

import inflation.ecology.Catalogue
import inflation.ecology.DOG_NOSE
import inflation.ecology.sightAmongTrees
import inflation.ecology.HUNT_PATCHES
import inflation.ecology.HuntPatch
import inflation.ecology.Niches
import inflation.ecology.PatchView
import inflation.ecology.STALK_DAYS
import inflation.ecology.SEARCH_HALF
import inflation.ecology.VIGILANCE
import inflation.ecology.View
import inflation.ecology.catchableIn
import inflation.ecology.creditShare
import inflation.ecology.forageHands
import inflation.ecology.goesOn
import inflation.ecology.groundShelterOf
import inflation.ecology.handlingDays
import inflation.ecology.has
import inflation.ecology.youngKg
import inflation.ecology.huntersShare
import inflation.ecology.killChance
import inflation.ecology.knifeCut
import inflation.ecology.openTo
import inflation.ecology.openness
import inflation.ecology.patchView
import inflation.ecology.preyShares
import inflation.ecology.seenFirst
import inflation.ecology.splitSearch
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome
import inflation.world.Place
import kotlin.math.max

/**
 * Why bands' hunts pay as they do in each kind of country, over [--years] (1 by default), every step: each band's week's
 * hunting ground ([inflation.ecology.Band.huntSeen]) is weighed again as [inflation.ecology.huntingOdds] weighs it (by patch,
 * open, wood and wet), by the kind of country of the band's camp. Per country and per game kind there: the ground a hunter
 * searches a day (km²); the heads a km² of ground searched; the meetings a km² searched, the share of them lost as the game
 * sees the party first and gets away ([seenFirst], [goesOn]), the odds a try ends in a kill ([killChance]) and the search
 * image ([inflation.ecology.HexGroup.metLately]); so the kills a km² searched, the kg a kill (as much as the band credits,
 * [creditShare]), the kg a km² searched and the stalks and handling days a kill. Expected kills from the odds, before what
 * the party's days and wants take up; the game the band's totem spares is counted too. For whether forest hunting is too easy
 * and steppe hunting too hard against the record (2026-12-27).
 *
 * Usage: hunt-odds (--world NAME | --load FILE | --seed N ...) [--years N]
 */
fun main(args: Array<String>) {
    val years = args.indexOf("--years").let { if (it >= 0) args[it + 1].toInt() else 1 }
    val sim = FaunaCheckOptions.parse((args.toList().filterIndexed { i, a -> a != "--years" && (i == 0 || args[i - 1] != "--years") } + listOf("--years", "0")).toTypedArray()).start()
    val gs = sim.groups; val land = sim.land; val fauna = sim.fauna; val perYear = sim.stepsPerYear; val days = gs.days.toFloat()
    val nb = Biome.entries.size; val nk = fauna.kinds.size; val h = Catalogue.HUMAN
    // per [country][kind or nk for all]: 0 km² searched, 1 heads x km², 2 meetings, 3 meetings hunted on (not seen first), 4 hits,
    // 5 meetings x image, 6 expected kills, 7 expected kg, 8 stalk+handling days x kills
    val s = Array(nb) { Array(nk + 1) { DoubleArray(9) } }
    // per country: hunter-days, km² searched (for km² a hunter-day)
    val hd = Array(nb) { DoubleArray(2) }
    val view = View(); var pv = PatchView()
    val catchQ = FloatArray(nk * HUNT_PATCHES); val shareQ = FloatArray(nk * HUNT_PATCHES)
    for (step in 0 until years * perYear) {
        sim.step()
        val weather = sim.weather; val today = weather.date.absoluteDay.toDouble()
        for (g in gs.groups) {
            val b = g.band ?: continue
            if (!g.alive || g.size <= 0) continue
            val ground = b.huntSeen ?: continue
            val c = land.country.kind[g.place.i]
            val hunters = huntersShare(b) * forageHands(g)
            var swept = 0.0
            val credit = creditShare(b)
            val dogScent = max(h.scent, DOG_NOSE * b.dogs.dogShare)
            fun nose(q: HuntPatch) = if (dogScent <= h.scent) 1f else sightAmongTrees(h, pv.trees[q], dogScent) / sightAmongTrees(h, pv.trees[q], h.scent).coerceAtLeast(1e-3f)
            for (j in 0 until ground.size) {
                val p = ground.place[j]; val pl = Place(p); val km2 = ground.km2[j]; if (km2 <= 0f) continue
                swept += km2
                gs.openness(h, pl, weather, view)
                pv = fauna.patchView(pl, pv)
                for (k in 0 until nk) {
                    if (fauna.adults[k][p] + fauna.young[k][p] <= 0f) continue
                    val ps = fauna.kinds[k]; if (ps === h) continue
                    fauna.preyShares(k, pl, pv); pv.shares.a.copyInto(shareQ, k * HUNT_PATCHES)
                    val gr = fauna.groundShelterOf(ps, pl)
                    for (q in HuntPatch.entries) { if (pv.shares[q] <= 0f) continue; catchQ[k * HUNT_PATCHES + q.ordinal] = fauna.catchableIn(h, ps, ps.massKg, pl, gr, pv, q) * nose(q) }
                }
                fauna.splitSearch(h, pv)
                for (k in 0 until nk) {
                    val grown = fauna.adults[k][p]; val dens = grown + fauna.young[k][p]
                    if (dens <= 0f) continue
                    val ps = fauna.kinds[k]; if (ps === h) continue
                    val edge = b.huntEdge(ps, gs.tuning)
                    val image = g.metLately(ps.index, today).let { it / (it + SEARCH_HALF) }
                    var raw = 0f; var met = 0f; var hit = 0f
                    for (q in HuntPatch.entries) {
                        val sh = shareQ[k * HUNT_PATCHES + q.ordinal]; if (sh <= 0f || !pv.has(q)) continue
                        val mq = pv.search[q] * sh / pv.area[q]
                        val open = VIGILANCE * (1f - pv.cover[q]) * openTo(h)
                        val m = mq * goesOn(seenFirst(open, view.clear, b, ps, h, ps.groupSize.toFloat()), h, ps)
                        raw += mq; met += m; hit += m * killChance(catchQ[k * HUNT_PATCHES + q.ordinal], edge)
                    }
                    if (raw <= 0f) continue
                    val meets = Niches.meets(h, ps) / ps.groupSize
                    val success = if (met > 0f) hit / met else 0f
                    val odds = success * meets * met * image
                    val kills = (dens * km2 * odds).toDouble()
                    val kgKill = (ps.massKg * credit).toDouble()
                    val handle = handlingDays(h, (grown * ps.massKg + fauna.young[k][p] * fauna.youngKg(k)) / dens) / knifeCut(b)
                    val stalks = 1f / success.coerceIn(1e-3f, 1f)
                    for (v in arrayOf(s[c][k], s[c][nk])) {
                        v[0] += km2; v[1] += dens * km2; v[2] += dens * km2 * meets * raw; v[3] += dens * km2 * meets * met
                        v[4] += dens * km2 * meets * hit; v[5] += dens * km2 * meets * met * image
                        v[6] += kills; v[7] += kills * kgKill; v[8] += kills * (handle + STALK_DAYS * stalks)
                    }
                }
            }
            // (Each kind's row counts the ground once a place it stands on; the all row counts it once a kind: keep the band's
            // own ground for km² a hunter-day and for the all row's km².)
            hd[c][0] += hunters * days; hd[c][1] += swept
        }
        // (The all row's km² is the ground searched, not once a kind.)
    }
    println("hunt-odds over $years year(s), by kind of country where bands camped (expected from the odds): km² a hunter-day | per km² searched: heads, meetings, share lost to being seen first, kill odds a try, search image, kills, kg | kg a kill, stalk+handling days a kill")
    val order = (0 until nb).sortedByDescending { hd[it][0] }
    for (c in order) {
        if (hd[c][0] <= 0.0) continue
        val area = hd[c][1]
        fun line(label: String, v: DoubleArray, km2: Double) {
            if (v[6] <= 0.0 && v[1] <= 0.0) return
            println("  %-30s heads %7.3f met %8.5f seen-lost %.2f odds %.3f image %.2f kills %8.5f kg %7.2f | kg a kill %6.1f, days a kill %.2f".format(
                label, v[1] / km2, v[2] / km2, 1.0 - v[3] / v[2].coerceAtLeast(1e-12), v[4] / v[3].coerceAtLeast(1e-12), v[5] / v[3].coerceAtLeast(1e-12),
                v[6] / km2, v[7] / km2, v[7] / v[6].coerceAtLeast(1e-12), v[8] / v[6].coerceAtLeast(1e-12)))
        }
        println("%s: %.2f km² a hunter-day, %.0f band-steps' ground".format(Biome.entries[c].label, area / hd[c][0], area))
        line("all game", s[c][nk], area)
        for (k in (0 until nk).sortedByDescending { s[c][it][7] }.take(6)) line("  " + fauna.kinds[k].name, s[c][k], area)
    }
}
