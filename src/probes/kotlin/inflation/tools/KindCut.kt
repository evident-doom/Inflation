package inflation.tools

import inflation.ecology.trace.Tally
import inflation.tools.fauna.FaunaCheckOptions
import inflation.ecology.*
import inflation.world.Biome
import inflation.world.Place
import inflation.world.get

/**
 * Whether a kind stays where it is put: scales [--cut] (a kind's heads, grown, young and dispersing) by [--factor] at the
 * start, then runs [--years] and each year prints, for the kinds of [--kinds], heads a km² in temperate forest and on the
 * whole map; and for the cut kind, its deaths over the year by cause (the residents' ledger, the groups' kills and its deaths
 * in meetings, as [KindBooks] counts them) and the heads of it each resident hunter killed. Run it twice, with --factor 1
 * and with a cut, to see whether a kind held low by its hunters stays low or climbs back to what its food holds.
 *
 * With [--hunter] (default lynx) it also prints each year that hunter's food (fed, its game, small prey and carrion as shares
 * of its need, the share of its party-days it hunted), its kills a head of the cut kind and of all game, its own deaths by
 * cause, and at the year's end, over the temperate forest weighted by its heads, the parts of its rate on the cut kind's grown
 * as [huntResidents] reckons them: the ground a party sweeps a day, how often it comes on a group unseen, its search image,
 * its odds of a kill, and the kills a party-day of hunting these come to. And where the hunter starves: its head-weeks,
 * how it was fed and its hunger deaths as the model reckons them ([Hazards.hunger], as [HungerByCountry] does), by the cut
 * kind's heads a km² at the place.
 *
 * Usage: kind-cut (--world NAME | --load FILE | --seed N ...) --cut NAME [--factor 0.15] [--years 5] [--kinds a,b,c] [--hunter NAME]
 */
fun main(args: Array<String>) {
    fun opt(n: String) = args.indexOf(n).takeIf { it >= 0 }?.let { args[it + 1] }
    val rest = args.toMutableList().also { l -> for (o in listOf("--cut", "--factor", "--years", "--kinds", "--hunter")) { val j = l.indexOf(o); if (j >= 0) { l.removeAt(j); l.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val f = sim.fauna; val land = sim.land; val n = land.n
    val names = f.kinds.indices.associateBy { f.kinds[it].name }
    val cut = names.getValue(opt("--cut") ?: "roe deer")
    val factor = opt("--factor")?.toFloat() ?: 0.15f
    val years = opt("--years")?.toInt() ?: 5
    val shown = (opt("--kinds") ?: "roe deer,deer,wild boar,lynx,leopard,wolf").split(",").map { names.getValue(it.trim()) }
    val hunter = names.getValue(opt("--hunter") ?: "lynx")
    for (p in 0 until n) { f.adults[cut][p] *= factor; f.young[cut][p] *= factor }
    f.dispersing?.get(cut)?.let { pool -> for (i in pool.indices) pool[i] *= factor }
    val forest = Biome.TEMPERATE_FOREST.ordinal
    fun line(label: String) {
        var forestKm2 = 0.0; for (p in 0 until n) if (land.country.kind[p] == forest) forestKm2 += land.areaKm2[p]
        var landKm2 = 0.0; for (p in 0 until n) landKm2 += land.areaKm2[p]
        println(label + shown.joinToString(" | ") { k ->
            var fh = 0.0; var all = 0.0
            for (p in 0 until n) { val h = ((f.adults[k][p] + f.young[k][p]) * land.areaKm2[p]).toDouble(); all += h; if (land.country.kind[p] == forest) fh += h }
            "%s %.3f / %.0f".format(f.kinds[k].name, fh / forestKm2, all) })
    }
    println("kind-cut: ${f.kinds[cut].name} x $factor at the start, $years years; each kind: heads/km² in temperate forest / heads on the map")
    line("  start:  ")
    val nk = f.kinds.size
    for (a in f.killsByHunter) a.sumThenReset()
    for (a in f.hunterBudget) a.sumThenReset()
    repeat(years) { y ->
        val byCause = HashMap<String, Double>(); val hunterCause = HashMap<String, Double>()
        var hunterHeadSteps = 0.0
        // [bin]: hunter head-weeks, fed x heads, modelled hunger deaths (grown, young), place-weeks, body burnt x grown, grown head-weeks
        val byRoe = Array(BINS.size + 1) { DoubleArray(7) }
        // [bin], by the hex's cut kind a km²: hunter heads at the moves, heads that left the hex at them
        val leaving = Array(BINS.size + 1) { DoubleArray(2) }; var moves = 0
        // [fed bin] on ground under the first roe bin: hunter head-weeks, modelled hunger deaths
        val byFed = Array(FED_BINS.size + 1) { DoubleArray(2) }
        // [group: hungry (fed under 0.75) and fed (0.99 and more) on ground under the first roe bin, and all on 5+]: head-weeks,
        // winter (Dec-Mar) head-weeks, small prey reached x heads, small-could-feed x heads, heads/room x heads, snow x heads, cover x heads
        val look = Array(3) { DoubleArray(7) }; val lookBiome = Array(3) { HashMap<String, Double>() }
        f.flowOf = hunter
        repeat(sim.stepsPerYear) {
            val hs = f.kinds[hunter]; val days = sim.clock.days
            for (p in 0 until n) {
                val ha = (f.adults[hunter][p] * land.areaKm2[p]).toDouble(); val h = ha + (f.young[hunter][p] * land.areaKm2[p]).toDouble()
                if (!(h > 0.0)) continue
                val roe = f.adults[cut][p] + f.young[cut][p]
                val b = byRoe[BINS.indexOfFirst { roe < it }.let { if (it < 0) BINS.size else it }]
                val fd = f.fed[hunter][p]; val odds = Hazards.hunger(hs, f.spent[hunter][p], fd, days).toDouble()
                b[0] += h; b[1] += h * fd; b[2] += ha * odds + (h - ha) * minOf(0.95, Hazards.YOUNG_HARDER * odds); b[4] += 1.0
                b[5] += ha * f.spent[hunter][p]; b[6] += ha
                val g = if (roe < BINS[0] && fd < 0.75f) 0 else if (roe < BINS[0] && fd >= 0.99f) 1 else if (roe >= 5f) 2 else -1
                if (g >= 0) { val l = look[g]; val pl = Place(p); val party = partyHeads(hs)
                    val m = sim.weather.date.month; l[0] += h; if (m == 11 || m <= 2) l[1] += h
                    l[2] += h * f.small.smallPreyReached(pl, SmallHunt.STALK)
                    l[3] += h * minOf(9f, 1f / f.smallDaysPerKg(hs, pl, party) / (party * hs.dailyIntakeKg))
                    l[4] += h * (f.adults[hunter][p] + f.young[hunter][p]) / f.roomAt(hunter, pl)
                    l[5] += h * sim.weather.snowpack[p]; l[6] += h * land.plants.cover(pl)
                    lookBiome[g].merge(Biome.entries[land.country.kind[p]].name.lowercase(), h, Double::plus) }
                if (roe < BINS[0]) { val fb = byFed[FED_BINS.indexOfFirst { fd < it }.let { if (it < 0) FED_BINS.size else it }]
                    fb[0] += h; fb[1] += ha * odds + (h - ha) * minOf(0.95, Hazards.YOUNG_HARDER * odds) }
            }
            f.flowOut.fill(0f)
            sim.step()
            if (f.flowOut.any { it > 0f }) { moves++
                for (h in f.hex.all) { val out = f.flowOut[h].toDouble()
                    var heads = 0.0; var roe = 0.0; var km2 = 0.0
                    for (q in f.hw.placesOf(h)) { heads += (f.adults[hunter][q] + f.young[hunter][q]) * land.areaKm2[q]; roe += (f.adults[cut][q] + f.young[cut][q]) * land.areaKm2[q]; km2 += land.areaKm2[q] }
                    if (heads + out <= 0.0 || km2 <= 0.0) continue
                    val d = (roe / km2).toFloat()
                    val b = leaving[BINS.indexOfFirst { d < it }.let { if (it < 0) BINS.size else it }]
                    b[0] += heads + out; b[1] += out } }
            for ((key, v) in f.deaths) if (names[Tally.kindOf(key)] == hunter) hunterCause.merge(Tally.whatOf(key), v, Double::plus)
            for ((key, v) in f.stats.deaths) if (names[Tally.kindOf(key)] == hunter) hunterCause.merge("met: " + Tally.whatOf(key), v.toDouble(), Double::plus)
            (f.stats.kills[f.kinds[hunter]] ?: 0).let { if (it > 0) hunterCause.merge("killed by groups", it.toDouble(), Double::plus) }
            var h = 0.0; for (p in 0 until n) h += f.adults[hunter][p] * land.areaKm2[p]; hunterHeadSteps += h
            for ((key, v) in f.deaths) if (names[Tally.kindOf(key)] == cut) byCause.merge(Tally.whatOf(key), v, Double::plus)
            (f.stats.kills[f.kinds[cut]] ?: 0).let { if (it > 0) byCause.merge("killed by groups", it.toDouble(), Double::plus) }
            for ((key, v) in f.stats.deaths) if (names[Tally.kindOf(key)] == cut) byCause.merge("met: " + Tally.whatOf(key), v.toDouble(), Double::plus)
        }
        val killed = DoubleArray(f.killsByHunter.size) { f.killsByHunter[it].sumThenReset() }
        line("  year %d: ".format(y + 1))
        val dead = byCause.values.sum()
        println("    deaths %.0f: ".format(dead) + byCause.entries.sortedByDescending { it.value }.take(8).joinToString(", ") { "%s %.0f%%".format(it.key, 100 * it.value / dead) })
        println("    killed by resident hunters: " + (0 until nk).map { h -> h to killed[2 * (h * nk + cut)] + killed[2 * (h * nk + cut) + 1] }
            .filter { it.second >= 1.0 }.sortedByDescending { it.second }.joinToString(", ") { "%s %.0f".format(f.kinds[it.first].name, it.second) })
        val grownHunters = hunterHeadSteps / sim.stepsPerYear
        val hn = f.kinds[hunter].name
        val o = HexFauna.BUDGET * hunter; val b = f.hunterBudget
        val need = b[o].sumThenReset(); val game = b[o + 1].sumThenReset(); val smallP = b[o + 2].sumThenReset(); val carr = b[o + 3].sumThenReset()
        val hunted = b[o + 4].sumThenReset(); val had = b[o + 5].sumThenReset()
        println("    %s: fed %.2f (game %.2f, small prey %.2f, carrion %.2f), hunted %.2f of its party-days".format(hn, (game + smallP + carr) / need, game / need, smallP / need, carr / need, hunted / had))
        val ofCut = killed[2 * (hunter * nk + cut)] + killed[2 * (hunter * nk + cut) + 1]
        var allGame = 0.0; for (j in 0 until nk) allGame += killed[2 * (hunter * nk + j)] + killed[2 * (hunter * nk + j) + 1]
        println("    %s kills a grown head a year: %s %.1f (grown %.1f), all game %.1f; grown heads %.0f".format(hn, f.kinds[cut].name, ofCut / grownHunters, killed[2 * (hunter * nk + cut)] / grownHunters, allGame / grownHunters, grownHunters))
        val hd = hunterCause.values.sum()
        println("    %s deaths %.0f: ".format(hn, hd) + hunterCause.entries.sortedByDescending { it.value }.take(8).joinToString(", ") { "%s %.0f%%".format(it.key, 100 * it.value / hd) })
        rateParts(f, sim.weather, hunter, cut, forest)
        val allH = byRoe.sumOf { it[0] }; val allD = byRoe.sumOf { it[2] }
        println("    where %s starves, by %s heads/km² at the place: share of its head-weeks | fed | share of its modelled hunger deaths | those a head a year".format(hn, f.kinds[cut].name))
        println("      " + byRoe.indices.filter { byRoe[it][0] > 0.0 }.joinToString("; ") { i -> val b = byRoe[i]
            val lo = if (i == 0) 0f else BINS[i - 1]; val label = if (i < BINS.size) "%s-%s".format(fmt(lo), fmt(BINS[i])) else "%s+".format(fmt(BINS.last()))
            "%s: %.0f%% | %.2f | %.0f%% | %.2f | burnt %.1f d".format(label, 100 * b[0] / allH, b[1] / b[0], if (allD > 0) 100 * b[2] / allD else 0.0, b[2] / b[0] * 365.0 / sim.clock.days, if (b[6] > 0) b[5] / b[6] else 0.0) })
        val fh = byFed.sumOf { it[0] }; val fdd = byFed.sumOf { it[1] }
        println("    %s where %s under %s/km², by how fed: share of its head-weeks there | share of its hunger deaths there".format(hn, f.kinds[cut].name, fmt(BINS[0])))
        println("      " + byFed.indices.filter { byFed[it][0] > 0.0 }.joinToString("; ") { i -> val lo = if (i == 0) 0f else FED_BINS[i - 1]; val hi = if (i < FED_BINS.size) FED_BINS[i] else 1f
            "fed %s-%s: %.0f%% | %.0f%%".format(fmt(lo), fmt(hi), 100 * byFed[i][0] / fh, if (fdd > 0) 100 * byFed[i][1] / fdd else 0.0) })
        println("    %s by ground and how fed: head-weeks share | winter share | small prey reached kg/km² | small alone could feed | heads/room | snow mm | cover | biomes".format(hn))
        val lw = look.sumOf { it[0] }
        for ((g, label) in listOf("hungry on roe-less", "fed on roe-less", "on roe 5+").withIndex()) { val l = look[g]; if (l[0] <= 0.0) continue
            val bs = lookBiome[g].entries.sortedByDescending { it.value }.take(4).joinToString(", ") { "%s %.0f%%".format(it.key, 100 * it.value / l[0]) }
            println("      %s: %.0f%% | %.2f | %.0f | %.2f | %.2f | %.0f | %.2f | %s".format(label, 100 * l[0] / lw, l[1] / l[0], l[2] / l[0], l[3] / l[0], l[4] / l[0], l[5] / l[0], l[6] / l[0], bs)) }
        println("    %s leaving its hex at each of %d moves, by the hex's %s heads/km²: share of the heads there that left (starves at %.0f days burnt)".format(hn, moves, f.kinds[cut].name, Hazards.starveDays(f.kinds[hunter])))
        println("      " + leaving.indices.filter { leaving[it][0] > 0.0 }.joinToString("; ") { i -> val b = leaving[i]
            val lo = if (i == 0) 0f else BINS[i - 1]; val label = if (i < BINS.size) "%s-%s".format(fmt(lo), fmt(BINS[i])) else "%s+".format(fmt(BINS.last()))
            "%s: %.3f".format(label, b[1] / b[0]) })
    }
}

/** The bins of the cut kind's heads a km² ([main]'s hunger map). */
private val BINS = floatArrayOf(0.5f, 1f, 2f, 5f, 10f, 20f, 50f)
/** The bins of the hunter's fed share on ground with almost none of the cut kind ([main]'s hunger map). */
private val FED_BINS = floatArrayOf(0.25f, 0.5f, 0.75f, 0.9f, 0.99f)
private fun fmt(v: Float) = if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString()

/**
 * [huntResidents]'s parts of hunter [hk]'s rate on kind [pk]'s grown at the temperate-forest places ([forest]), weighted by the
 * hunter's grown heads there: as that function reckons them, copied here for the read-out (keep in step with it).
 */
private fun rateParts(f: HexFauna, weather: inflation.world.Weather, hk: Int, pk: Int, forest: Int) {
    val land = f.land; val hunter = f.kinds[hk]; val prey = f.kinds[pk]; val days = f.days
    var w = 0.0; var dens = 0.0; var sweptDay = 0.0; var unseen = 0.0; var met = 0.0; var image = 0.0; var odds = 0.0; var rate = 0.0; var time = 0.0; var catch = 0.0; var lostS = 0.0
    for (pi in 0 until land.n) {
        if (land.country.kind[pi] != forest) continue
        val p = Place(pi)
        val heads = (f.adults[hk][pi] * land.areaKm2[pi]).toDouble(); if (heads <= 0.0) continue
        val area = land.areaKm2[pi]
        val partyHeads = (if (hunter.foragingParty > 0) minOf(hunter.foragingParty, hunter.groupSize) else hunter.groupSize).toFloat()
        val seen = sightAt(land, p, weather)
        val swept = kotlin.math.min(area * f.clock.ticks, hunter.dailyTravelKm * days * 2f * hunter.senseKm * SEARCHING * seen)
        val cover = land.plants.cover(p)
        val open = VIGILANCE * (1f - cover) * (1f - hunter.stalking)
        val clear = 0.5f + 0.5f * seen / (1f - SIGHT_COVER * cover).coerceAtLeast(0.1f)
        val sh = f.preyShelter(prey, p)
        val d = f.adults[pk][pi]
        val catchKg = f.catchable(hunter, prey, prey.massKg, p, sh, cover)
        val success = killChance(catchKg, 1f)
        val unseenF = (1f - seenFirst(open, clear, null, prey)) / prey.groupSize.toFloat().coerceAtLeast(1f)
        val m = Niches.meets(hunter, prey) * unseenF
        val meets = d * swept * m / days
        // (The search image by the count alone: its share of all the hunter's meetings there ([inflation.ecology.searchImage]),
        // this probe of one prey does not reckon.)
        val known = meets * SEARCH_DAYS.toFloat()
        val img = known / (known + SEARCH_HALF)
        val r = meets * success * img
        val lost = f.scavengedShare(FaunaKind(hk), p)
        val eats = 1f / (partyHeads * hunter.massKg * EATING_RATE)
        val meat1 = kotlin.math.min(prey.massKg * (1f - lost), partyHeads * hunter.dailyIntakeKg * days)
        val t = handlingDays(hunter, prey.massKg) + STALK_DAYS / success.coerceIn(1e-3f, 1f) + meat1 * eats + dangerDays(hunter, prey, prey.massKg, partyHeads)
        w += heads; dens += heads * d; sweptDay += heads * swept / days; unseen += heads * unseenF * Niches.meets(hunter, prey); met += heads * meets
        image += heads * img; odds += heads * success; catch += heads * catchKg; rate += heads * r; time += heads * t; lostS += heads * lost
    }
    if (w <= 0.0) { println("    rate parts: no ${hunter.name} in the forest"); return }
    println("    %s on %s grown, forest, by its heads: %s %.2f/km², swept %.1f km² a party-day, met unseen x %.3f, meetings %.3f a party-day, search image %.2f, catchable %.3f, kill odds %.3f -> %.4f kills a party-day searching; %.2f days a kill; scavenged %.2f"
        .format(hunter.name, prey.name, prey.name, dens / w, sweptDay / w, unseen / w, met / w, image / w, catch / w, odds / w, rate / w, time / w, lostS / w))
}
