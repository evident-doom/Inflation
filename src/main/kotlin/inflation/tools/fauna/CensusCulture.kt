package inflation.tools.fauna

import inflation.ecology.fareLine
import inflation.ecology.HexGroup
import inflation.ecology.searchedAtLeast
import inflation.ecology.REGION_CUSTOMS_APART
import inflation.ecology.STYLE_TRAITS
import inflation.ecology.REGION_UNDERSTOOD
import inflation.ecology.cultureRegions
import inflation.ecology.keptDays
import inflation.ecology.customsOff
import inflation.ecology.set
import inflation.ecology.get
import inflation.tools.fauna.Census.IdentityRow
import inflation.world.Hex
import inflation.Par
import inflation.ecology.trace.Met
import inflation.ecology.CustomsPart
import inflation.ecology.RiteWalk
import inflation.ecology.livelihood
import inflation.ecology.Band
import inflation.ecology.Livelihood
import inflation.ecology.homesApart
import inflation.ecology.Regard
import inflation.ecology.livesFixed
import inflation.ecology.PlaceMemory
import inflation.ecology.FRIEND_TIE
import inflation.ecology.trace.Tally
import inflation.ecology.trace.TallyKey
import inflation.world.get
import inflation.ecology.Skill
import inflation.ecology.Tool
import kotlin.math.abs
import inflation.world.set
import kotlin.math.max
import kotlin.math.sqrt
import inflation.ecology.GATHER_KM
import inflation.ecology.Language
import inflation.ecology.Tradition
import inflation.ecology.BurialWay
import inflation.ecology.DisputeWay
import inflation.ecology.heldBy

// The census of the bands' cultures: islands, cultures and how uneven they are, and the identity clusters.

fun Census.printIslands() {
    val comp = IntArray(hex.size) { -1 }; var nc = 0; val sizes = ArrayList<Int>()
    for (h0 in hex.all) {
        if (hex.heart[h0] < 0 || comp[h0] >= 0) continue
        val stack = ArrayDeque(listOf(h0)); comp[h0] = nc; var c = 0
        while (stack.isNotEmpty()) {
            val h = stack.removeLast()
            c++
            for (d in 0 until 6) {
                val b = hex.neighbour(h, d)
                if (!b.none && hex.heart[b] >= 0 && comp[b] < 0) {
                    comp[b] = nc
                    stack.addLast(b)
                }
            }
        }
        sizes += c; nc++
    }
    val main = sizes.indices.maxByOrNull { sizes[it] } ?: -1
    val islands = sizes.indices.filter { it != main && sizes[it] >= 3 }
    if (islands.isEmpty()) return
    println("islands (%d of 3 hexes or more; hexes / bands / resident kinds above 0.01 a km²): ".format(islands.size) +
        islands.sortedByDescending { sizes[it] }.take(8).joinToString("; ") { c ->
        val gs = groups.groups.filter { it.alive && comp[hw.placeHex[it.place]] == c }.map { it.species.name }.distinct()
        val res = fauna.kinds.indices.filter { k ->
            var a = 0.0
            var n = 0.0
            for (pl in 0 until land.n) if (comp[hw.placeHex[pl]] == c) {
                a += land.areaKm2[pl]
                n += (fauna.adults[k][pl] + fauna.young[k][pl]) * land.areaKm2[pl]
            }
            a > 0 && n / a > 0.01
        }.map { fauna.kinds[it].name }
        "%d / %s / %s".format(sizes[c], gs.joinToString(",").ifEmpty { "-" }, res.joinToString(",").ifEmpty { "-" }) })
}

/**
 * The identity census, three to six lines: whether bands form regions of one tongue and one set of customs, how alike bands
 * are by distance apart, and how this year's meetings went by how alike and how wary of each other the bands were
 * ([thisYear], the hunting ledger's year so far: see [Tally.meetingsBy]). Bands within [GATHER_KM] of each other are neighbours; neighbours that understand
 * each other at [REGION_UNDERSTOOD] or better and hold at most [REGION_CUSTOMS_APART] of their traditions differently are
 * of one region, and so are the neighbours of those (single linkage). A band bordering another region has a neighbour in
 * it. Neighbour pairs are counted again by how well they understand each other and how wary they are (against the year's
 * meetings, below); and each band's known bands (its ties), how many of another region, and how wide the country it knows. The rites' year, from [metYear] (the year's culture tallies summed over its weeks), counts every rite's month
 * once, held or cut short, and again by how far the band was from the site when it was (see [RiteWalk]); the raids' year counts
 * every raid and what came of it; the bands' year every split and every joining. The lines are the report's: nothing in the model reads them.
 */
/**
 * The cultures line: the largest regions ([cultureRegions]) by their own name ([regionName]), their bands and people, and the
 * ways, tools and livelihoods their bands hold most unlike the map's bands as a whole (the share of the region's bands
 * against the map's, where they differ by [CULTURE_APART] or more): what an archaeologist would map as a culture.
 */
private fun Census.printCultures() {
    val cr = sim.groups.cultureRegions(sim.groups.groups)
    val bs = cr.bands.mapNotNull { it.band }
    if (bs.size != cr.bands.size || bs.isEmpty()) return
    val traits: List<Pair<String, (Band) -> Boolean>> =
        Skill.entries.filter { !it.known }.map { s -> s.name.lowercase().replace('_', ' ') to { b: Band -> b.knowsSkill[s] } } +
        Tool.entries.filter { !it.known }.map { t -> t.name.lowercase() to { b: Band -> b.knows[t] } } +
        Livelihood.entries.map { l -> "lives by ${l.name.lowercase()}" to { b: Band -> b.livelihood() == l } }
    val mapShare = traits.map { (_, f) -> bs.count(f).toDouble() / bs.size }
    val top = cr.byPeople.take(CULTURES_SHOWN)
    println("     cultures: %d regions; the largest %d by their own name (bands, people; what they hold unlike the map's bands, %% of their bands against %% of all): ".format(cr.byPeople.size, top.size) +
        top.joinToString("; ") { (r, people) ->
            val mine = bs.indices.filter { cr.region[it] == r }.map { bs[it] }
            val apart = traits.indices.map { k -> k to mine.count(traits[k].second).toDouble() / mine.size }
                .filter { (k, sh) -> kotlin.math.abs(sh - mapShare[k]) >= CULTURE_APART }
                .sortedByDescending { (k, sh) -> kotlin.math.abs(sh - mapShare[k]) }.take(4)
                .joinToString(", ") { (k, sh) -> "%s %.0f/%.0f".format(traits[k].first, 100 * sh, 100 * mapShare[k]) }
            // (Its style: the variant most of its bands hold of each mark, and the share of its bands holding it, on the whole.)
            val modal = (0 until STYLE_TRAITS).map { t -> mine.groupingBy { it.style[t] }.eachCount().entries.maxByOrNull { it.value }?.toPair() ?: (0 to 0) }
            val style = "style %s %.0f%%".format(modal.joinToString("-") { it.first.toString() }, 100.0 * modal.sumOf { it.second } / (STYLE_TRAITS * mine.size))
            "%s (%d, %.0f; %s%s)".format(cr.name[r] ?: "-", mine.size, people, style, if (apart.isEmpty()) "" else "; $apart")
        })
}

/**
 * How unevenly fortune lies within bands ([Band.unevenness]) and between them: by the way of life each band holds, its
 * bands, mean unevenness and mean food kept back ([keptDays]); and the Gini of food kept per head across all bands, and
 * within villages (hexes where two bands or more are at home), each weighted by people.
 */
private fun Census.printUnevenness() {
    val gs = sim.groups
    val bs = gs.groups.mapNotNull { g -> g.band?.takeIf { g.alive && g.species.human }?.let { Triple(g, it, (gs.keptDays(g, it) * g.dailyNeedKg / kotlin.math.max(1, g.size)).toDouble()) } }
    if (bs.isEmpty()) return
    fun gini(xs: List<Pair<Double, Double>>): Double {
        // (Weighted Gini of values x with weights w: half the mean absolute difference over the mean.)
        val wSum = xs.sumOf { it.second }; val mean = xs.sumOf { it.first * it.second } / wSum.coerceAtLeast(1e-9)
        if (wSum <= 0.0 || mean <= 0.0) return 0.0
        var d = 0.0
        for (a in xs) for (b in xs) d += a.second * b.second * kotlin.math.abs(a.first - b.first)
        return d / (2.0 * wSum * wSum * mean)
    }
    val byLife = Livelihood.entries.joinToString("; ") { l ->
        val mine = bs.filter { it.second.heldLivelihood == l }
        if (mine.isEmpty()) "%s none".format(l.name.lowercase())
        else "%s %d, %.2f, %.0f d".format(l.name.lowercase(), mine.size, mine.map { it.second.unevenness.toDouble() }.average(),
            mine.map { gs.keptDays(it.first, it.second).toDouble() }.average())
    }
    val all = gini(bs.map { it.third to it.first.size.toDouble() })
    val villages = bs.filter { it.second.atHome }.groupBy { it.second.houseHex }.values.filter { it.size >= 2 }
    val vPeople = villages.sumOf { v -> v.sumOf { it.first.size.toDouble() } }
    val within = if (vPeople > 0.0) villages.sumOf { v -> gini(v.map { it.third to it.first.size.toDouble() }) * v.sumOf { it.first.size.toDouble() } } / vPeople else 0.0
    println("     unevenness (by way of life held: bands, mean within a band, mean food kept in days): %s; Gini of food kept a head across bands %.2f, within %d villages %.2f"
        .format(byLife, all, villages.size, within))
}

/** Fills [row] with band [i]'s pairs with every band after it ([IdentityRow]); reads the bands only. */
private fun Census.identityRow(i: Int, bands: List<Pair<inflation.ecology.HexGroup, Band>>, at: Array<Hex>, living: List<Livelihood>, row: IdentityRow) {
    val n = bands.size
    val bi = bands[i].second; val li = bi.mainLineage()
    for (j in i + 1 until n) {
        val bj = bands[j].second
        val km = hex.crowFliesKm(at[i], at[j])
        val u = Language.understanding(bi.words, bj.words)
        // (Customs as the bands reckon them, the totem one of them: see [inflation.ecology.Regard.customsApart].)
        val off = customsOff(bi, bj, hex)
        var c = 0
        while (c < IDENTITY_KM.size && km >= IDENTITY_KM[c]) c++
        row.pairs[c]++; row.understood[c] += u.toDouble(); row.apart[c] += off.toDouble()
        if (li == bj.mainLineage()) row.sameLineage[c]++
        if (!bi.totem.none && bi.totem == bj.totem) row.sameTotem[c]++
        if (bi.rite.any { it >= 0 && it in bj.rite }) row.sameRite[c]++
        if (living[i] == living[j]) row.sameLiving[c]++
        if (!bi.houseHex.none && !bj.houseHex.none && !homesApart(bi, bj, hex)) row.oneGround[c]++
        if (km <= GATHER_KM) {
            row.near.add(j)
            row.nearU[Tally.Understood.of(u).ordinal]++
            val w = maxOf(Regard(bi, bands[j].first.id, bj, u, hex).wariness, Regard(bj, bands[i].first.id, bi, u, hex).wariness)
            val wc = Tally.Wary.of(w).ordinal
            row.nearW[wc]++
            val idI = bands[i].first.id; val idJ = bands[j].first.id
            if ((idJ in bi.homes && Regard.closeOf(bi, idJ) <= 0f) || (idI in bj.homes && Regard.closeOf(bj, idI) <= 0f)) row.nearKeptOff[wc]++
            if (bi.atHome && bj.atHome) row.nearHome[wc]++
            if (idJ !in bi.ties && idI !in bj.ties) row.nearNeverMet[wc]++
            row.nearKm[wc] += km
            val mi = bands[i].first.memory.hex; val mj = bands[j].first.memory.hex
            var shared = false
            for (x in 0 until PlaceMemory.MEMORY_SLOTS) if (!mi[x].none) for (y in 0 until PlaceMemory.MEMORY_SLOTS) if (mi[x] == mj[y]) shared = true
            if (shared) row.nearSharedPlace[wc]++
            if (u >= REGION_UNDERSTOOD && off <= REGION_CUSTOMS_APART) row.region.add(j)
        }
    }
}

/**
 * How the groups fall into clusters out of each other's reach (design: order-free meetings, stage 0): groups (bands, and
 * all groups) joined when their places lie within [km] of each other, as many clusters as there are; the largest's share
 * of the groups and of the people, and how many clusters hold one group alone.
 */
fun Census.printClusters() {
    val all = groups.groups.filter { it.alive }
    for (bandsOnly in listOf(true, false)) {
        val gs = if (bandsOnly) all.filter { it.band != null } else all
        val n = gs.size
        if (n < 2) continue
        val at = Array(n) { hw.placeHex[gs[it].place] }
        val line = StringBuilder()
        for (km in doubleArrayOf(30.0, 60.0, 120.0)) {
            val parent = IntArray(n) { it }
            fun root(i: Int): Int { var r = i; while (parent[r] != r) r = parent[r]; var j = i; while (parent[j] != r) { val nx = parent[j]; parent[j] = r; j = nx }; return r }
            for (i in 0 until n) for (j in i + 1 until n) if (hex.crowFliesKm(at[i], at[j]) <= km) { val ri = root(i); val rj = root(j); if (ri != rj) parent[ri] = rj }
            val count = IntArray(n); val heads = DoubleArray(n)
            for (i in 0 until n) { val r = root(i); count[r]++; heads[r] += gs[i].size.toDouble() }
            val sizes = (0 until n).filter { count[it] > 0 }.map { count[it] }.sortedDescending()
            val big = (0 until n).maxByOrNull { count[it] } ?: 0
            line.append("; within %.0f km: %d clusters, largest %.0f%% of groups (%.0f%% of heads), next %s, %d alone".format(km, sizes.size,
                100.0 * count[big] / n, 100.0 * heads[big] / heads.sum().coerceAtLeast(1.0), sizes.drop(1).take(4).joinToString("/"), sizes.count { it == 1 }))
        }
        println("     clusters of %s (%d)%s".format(if (bandsOnly) "bands" else "all groups", n, line))
        if (bandsOnly) printClustersByGoing(gs, at)
    }
}

/**
 * As [printClusters] for bands [gs] at hexes [at], joined by the going rather than the straight line: a band joins those it
 * can reach within so many km of easy going, each by its own way over the ground and water ([searchedAtLeast]: its boats'
 * ways too, [boatEdges]). The straight-line clusters cannot show what water or rock parts (boats thread, 2026-11-21).
 */
private fun Census.printClustersByGoing(gs: List<HexGroup>, at: Array<Hex>) {
    val n = gs.size
    val byHex = HashMap<Hex, MutableList<Int>>()
    for (i in 0 until n) byHex.getOrPut(at[i]) { ArrayList() } += i
    val line = StringBuilder()
    for (km in floatArrayOf(30f, 60f)) {
        val parent = IntArray(n) { it }
        fun root(i: Int): Int { var r = i; while (parent[r] != r) r = parent[r]; var j = i; while (parent[j] != r) { val nx = parent[j]; parent[j] = r; j = nx }; return r }
        for (i in 0 until n) groups.searchedAtLeast(gs[i], at[i], km, weather).forEachWithin(km) { h, _ ->
            byHex[h]?.forEach { j -> val ri = root(i); val rj = root(j); if (ri != rj) parent[ri] = rj } }
        val count = IntArray(n)
        for (i in 0 until n) count[root(i)]++
        val sizes = (0 until n).filter { count[it] > 0 }.map { count[it] }.sortedDescending()
        line.append("; within %.0f km: %d clusters, largest %.0f%% of bands, next %s, %d alone".format(km, sizes.size,
            100.0 * sizes[0] / n, sizes.drop(1).take(4).joinToString("/"), sizes.count { it == 1 }))
    }
    println("     clusters of bands by the going (%d)%s".format(n, line))
}

fun Census.printIdentity(thisYear: Map<TallyKey, Int>, metYear: Map<TallyKey, Int>) {
    val bands = groups.groups.mapNotNull { g -> g.band?.takeIf { g.alive }?.let { g to it } }
    val n = bands.size
    if (n < 2) return
    val at = Array(n) { hw.placeHex[bands[it].first.place] }
    val parent = IntArray(n) { it }
    fun root(i: Int): Int {
        var r = i
        while (parent[r] != r) r = parent[r]
        var j = i
        while (parent[j] != r) { val next = parent[j]; parent[j] = r; j = next }
        return r
    }
    // (Every pair once: by distance class for the means, and the neighbours for the regions. Each band's row of pairs is
    // counted on all cores, then the rows are added up and the regions joined in the bands' order: the same on any cores.)
    val living = bands.map { it.second.livelihood() }
    val rows = Array(n) { IdentityRow(IDENTITY_KM.size + 1, Tally.Understood.entries.size, Tally.Wary.entries.size) }
    Par.forEach("census: identity pairs", n) { i -> identityRow(i, bands, at, living, rows[i]) }
    val pairs = LongArray(IDENTITY_KM.size + 1); val understood = DoubleArray(pairs.size); val apart = DoubleArray(pairs.size)
    val sameLineage = LongArray(pairs.size); val sameTotem = LongArray(pairs.size); val sameRite = LongArray(pairs.size)
    val sameLiving = LongArray(pairs.size); val oneGround = LongArray(pairs.size)
    val nearA = ArrayList<Int>(); val nearB = ArrayList<Int>()
    // (Neighbours by how well they understand each other and how wary the warier is, as their regard stands now: whether
    // unlike bands live within reach of each other at all, against whom the year's meetings were with.)
    val nearU = LongArray(Tally.Understood.entries.size); val nearW = LongArray(Tally.Wary.entries.size)
    // (And of those by wariness: how many have one keep off the other's home it was told of ([Regard.closeOf], as the
    // planner does), how many are both at home, and how many never met.)
    val nearKeptOff = LongArray(nearW.size); val nearHome = LongArray(nearW.size); val nearNeverMet = LongArray(nearW.size)
    // (How far apart they are, and whether any place either remembers going to is one the other remembers too.)
    val nearKm = DoubleArray(nearW.size); val nearSharedPlace = LongArray(nearW.size)
    for (i in 0 until n) {
        val r = rows[i]
        for (c in pairs.indices) {
            pairs[c] += r.pairs[c]; understood[c] += r.understood[c]; apart[c] += r.apart[c]; sameLineage[c] += r.sameLineage[c]
            sameTotem[c] += r.sameTotem[c]; sameRite[c] += r.sameRite[c]; sameLiving[c] += r.sameLiving[c]; oneGround[c] += r.oneGround[c]
        }
        for (k in nearU.indices) nearU[k] += r.nearU[k]
        for (k in nearW.indices) {
            nearW[k] += r.nearW[k]; nearKeptOff[k] += r.nearKeptOff[k]; nearHome[k] += r.nearHome[k]; nearNeverMet[k] += r.nearNeverMet[k]
            nearKm[k] += r.nearKm[k]; nearSharedPlace[k] += r.nearSharedPlace[k]
        }
        for (x in 0 until r.near.size) { val j = r.near[x]; nearA += i; nearB += j }
        for (x in 0 until r.region.size) { val ri = root(i); val rj = root(r.region[x]); if (ri != rj) parent[ri] = rj }
    }
    val people = DoubleArray(n); val members = IntArray(n)
    for (i in 0 until n) { val r = root(i); people[r] += bands[i].first.size.toDouble(); members[r]++ }
    val border = BooleanArray(n)
    for (k in nearA.indices) if (root(nearA[k]) != root(nearB[k])) { border[nearA[k]] = true; border[nearB[k]] = true }
    val all = people.sum().coerceAtLeast(1.0)
    val regions = (0 until n).filter { members[it] >= 2 }.map { people[it] }.sorted()
    fun q(f: Double) = if (regions.isEmpty()) 0.0 else regions[((regions.size - 1) * f).toInt()]
    println("     identity: %d bands; %d regions of 2 bands or more hold %.0f%% of people (people a region: median %.0f, tenth %.0f, ninetieth %.0f; largest %.0f%% of people); %d bands alone; %.0f%% of bands border another region"
        .format(n, regions.size, 100 * regions.sum() / all, q(0.5), q(0.1), q(0.9), 100 * (regions.lastOrNull() ?: 0.0) / all,
            (0 until n).count { members[root(it)] < 2 }, 100.0 * border.count { it } / n))
    printCultures()
    printUnevenness()
    val classes = List(pairs.size) { c ->
        val lo = if (c == 0) 0.0 else IDENTITY_KM[c - 1]
        if (c < IDENTITY_KM.size) "%.0f-%.0f km".format(lo, IDENTITY_KM[c]) else "%.0f km and over".format(lo)
    }
    println("     identity by distance apart (pairs: understood / customs apart / same main lineage / same totem / a rite site in common / same livelihood / homes on one ground): " + pairs.indices.filter { pairs[it] > 0 }.joinToString(", ") { c ->
        "%s %d: %.2f / %.1f / %.0f%% / %.0f%% / %.0f%% / %.0f%% / %.0f%%".format(classes[c], pairs[c], understood[c] / pairs[c], apart[c] / pairs[c], 100.0 * sameLineage[c] / pairs[c],
            100.0 * sameTotem[c] / pairs[c], 100.0 * sameRite[c] / pairs[c],
            100.0 * sameLiving[c] / pairs[c], 100.0 * oneGround[c] / pairs[c]) })
    // (Whom each band knows (its ties, met and not yet forgotten) and how far it knows the country: how wide its world is.)
    val index = HashMap<Int, Int>(n * 2); for (i in 0 until n) index[bands[i].first.id] = i
    val knownBands = IntArray(n); val knownOther = IntArray(n); val friendsOther = IntArray(n); val friends = IntArray(n)
    for (i in 0 until n) for ((id, t) in bands[i].second.ties) {
        val j = index[id] ?: continue
        knownBands[i]++; if (root(j) != root(i)) knownOther[i]++
        if (t > FRIEND_TIE) { friends[i]++; if (root(j) != root(i)) friendsOther[i]++ }
    }
    val hexKm2 = sqrt(3.0) / 2 * hex.hexKm * hex.hexKm
    val reachKm = (0 until n).map { i -> sqrt(bands[i].second.known.sumOf { java.lang.Long.bitCount(it) } * hexKm2 / Math.PI) }.sorted()
    val knownSorted = knownBands.sorted()
    println("     neighbours within %.0f km (pairs, as they stand): by understanding %s; by wariness %s"
        .format(GATHER_KM, Tally.Understood.entries.joinToString(", ") { "%s %d".format(it.label, nearU[it.ordinal]) },
            Tally.Wary.entries.joinToString(", ") { val k = it.ordinal; val m = nearW[k].coerceAtLeast(1).toDouble()
                "%s %d (%.0f km apart on average, %.0f%% with a remembered place in common, %.0f%% one keeps off the other's home, %.0f%% both at home, %.0f%% never met)".format(it.label, nearW[k],
                    nearKm[k] / m, 100 * nearSharedPlace[k] / m, 100 * nearKeptOff[k] / m, 100 * nearHome[k] / m, 100 * nearNeverMet[k] / m) }))
    println("     bands known a band (alive): median %d, ninetieth %d; %.0f%% of them of another region; friends %.1f a band, %.0f%% of them of another region; country known, as a circle: median %.0f km across, ninetieth %.0f km"
        .format(knownSorted[n / 2], knownSorted[(n * 9) / 10], 100.0 * knownOther.sum() / knownBands.sum().coerceAtLeast(1),
            friends.sum().toDouble() / n, 100.0 * friendsOther.sum() / friends.sum().coerceAtLeast(1), 2 * reachKm[n / 2], 2 * reachKm[(n * 9) / 10]))
    val kept = bands.mapNotNull { (_, b) -> b.totem.takeIf { !it.none }?.i }
    val bury = bands.filter { it.second.holds(Tradition.BURIAL) }
    println("     totems: %.0f%% of bands keep one, %d kinds kept, %.0f%% known lately to have eaten of theirs; burial: %.0f%% of bands bury their dead, %.0f%% of those carry them to their ancestors, %.1f person-days a band still owed to burials"
        .format(100.0 * kept.size / n, kept.toSet().size, 100.0 * bands.count { it.second.totemBroken > 0f } / n, 100.0 * bury.size / n,
            if (bury.isEmpty()) 0.0 else 100.0 * bury.count { it.second.burialWay == BurialWay.AT_ANCESTORS } / bury.size,
            if (bury.isEmpty()) 0.0 else bury.sumOf { it.second.burialOwed.toDouble() } / bury.size))
    // (How bands settle their quarrels, [DisputeWay]: the share holding each way and their mean size.)
    println("     ways of settling quarrels: " + DisputeWay.entries.joinToString("; ") { w ->
        val of = bands.filter { it.second.disputeWay == w }
        "%s %.0f%% of bands, %.0f people a band".format(w.name.lowercase(), 100.0 * of.size / n,
            if (of.isEmpty()) 0.0 else of.sumOf { it.first.size.toDouble() } / of.size) } +
        "; of those with a headman, %d of %d led by one with the standing to hold them".format(
            bands.count { it.second.disputeWay == DisputeWay.HEADMAN && heldBy(it.second) == DisputeWay.HEADMAN }, bands.count { it.second.disputeWay == DisputeWay.HEADMAN }))
    // (Ways of life: held ([Band.heldLivelihood]) and lived ([livelihood]), and the bands that live other than they hold.)
    val other = bands.filter { (_, b) -> b.livelihood() != b.heldLivelihood }
    println("     ways of life: held by bands %s; lived %s; %.0f%% of bands live other than they hold (%s), %.1f years so far a band of those; held firmly (0 to 1) %.2f a band; %d bands came to hold the way they live in the past year, %d took up another's"
        .format(Livelihood.entries.joinToString(" / ") { l -> "%s %.0f%%".format(l.name.lowercase(), 100.0 * bands.count { it.second.heldLivelihood == l } / n) },
            Livelihood.entries.joinToString(" / ") { l -> "%s %.0f%%".format(l.name.lowercase(), 100.0 * living.count { it == l } / n) },
            100.0 * other.size / n, Livelihood.entries.joinToString(", ") { l -> "holding %s %d".format(l.name.lowercase(), other.count { it.second.heldLivelihood == l }) },
            other.sumOf { it.second.livedOther.toDouble() } / other.size.coerceAtLeast(1), bands.sumOf { it.second.livelihoodHold.toDouble() } / n,
            metYear[Met.BANDS_CAME_TO_HOLD_THEIR_WAY_OF_LIFE.key] ?: 0, metYear[Met.BANDS_TOOK_UP_ANOTHERS_WAY_OF_LIFE.key] ?: 0))
    val now = weather.date.year * 12 + weather.date.month
    val keeping = bands.filter { (_, b) -> b.rite.any { it >= 0 } }
    val bySite = HashMap<Int, Int>()
    for ((_, b) in bands) for (p in b.rite.toSet()) if (p >= 0) bySite.merge(p, 1, Int::plus)
    val shared = bySite.values.sorted()
    val holy = land.sanctity.sortedDescending()
    println("     rites: %.0f%% of bands keep rites (%.1f sites a band), %.0f%% of those held one to the end in the past year, %.1f person-days a band still owed to rites; %d sites, bands a site median %d, largest %d, %d sites kept by 5 bands or more; holiest places' sanctity %.0f / %.0f / %.0f, %d places of 100 or more"
        .format(100.0 * keeping.size / n, if (keeping.isEmpty()) 0.0 else keeping.sumOf { (_, b) -> b.rite.count { it >= 0 } }.toDouble() / keeping.size,
            if (keeping.isEmpty()) 0.0 else 100.0 * keeping.count { (_, b) -> b.riteKept >= 0 && now - b.riteKept < 12 } / keeping.size,
            bands.sumOf { it.second.riteOwed.toDouble() } / n.coerceAtLeast(1),
            shared.size, if (shared.isEmpty()) 0 else shared[shared.size / 2], shared.lastOrNull() ?: 0, shared.count { it >= 5 },
            holy.getOrElse(0) { 0f }, holy.getOrElse(9) { 0f }, holy.getOrElse(99) { 0f }, holy.count { it >= 100f }))
    val ages = keeping.map { it.second.beliefYears }.sorted()
    println("     beliefs: %.0f%% of bands keep none, %.0f%% remember an omen; belief kept a median of %.1f years (ninetieth %.1f); strain %.2f a band against %.2f borne"
        .format(100.0 * (n - keeping.size) / n.coerceAtLeast(1), 100.0 * bands.count { it.second.omenPlace >= 0 } / n.coerceAtLeast(1), ages.getOrElse(ages.size / 2) { 0f }, ages.getOrElse((ages.size * 9) / 10) { 0f },
            keeping.sumOf { it.second.strain.toDouble() } / keeping.size.coerceAtLeast(1), keeping.sumOf { it.second.strainBorne().toDouble() } / keeping.size.coerceAtLeast(1)))
    fun met(m: Met) = metYear[m.key] ?: 0
    val held = met(Met.BANDS_HELD_A_RITE); val cut = met(Met.BANDS_CUT_A_RITE_SHORT)
    println("     rites' year: %d held, %d cut short (%.0f%% held; %d of those held in a lesser form, %d moved to a month of plenty; %d meetings at rites held together, %d of them broken by a raid; %d bands with sickness kept away; %d far rites held at the camp); omens marked: %d death tolls, %d plenty after want, %d strange signs; %d rites born of them; %d bands split over their belief"
        .format(held, cut, 100.0 * held / (held + cut).coerceAtLeast(1), met(Met.BANDS_HELD_A_RITE_IN_A_LESSER_FORM), met(Met.BANDS_MOVED_A_RITE_TO_A_BETTER_MONTH), met(Met.BANDS_GATHERED_AT_A_RITE), met(Met.RAIDS_ON_HOLY_GROUND), met(Met.SICK_BANDS_KEPT_FROM_A_RITE), met(Met.FAR_RITES_HELD_AT_CAMP), met(Met.BANDS_MARKED_A_DEATH_TOLL), met(Met.BANDS_MARKED_PLENTY_AFTER_WANT),
            met(Met.BANDS_MARKED_A_STRANGE_SIGN), met(Met.BANDS_BORE_A_RITE), met(Met.BANDS_SPLIT_OVER_THEIR_BELIEF)))
    println("     raids' year: %d at meetings, %d on homes; %d raided bands slipped away, %d larders taken, %d bands driven from their homes (%d moved a hex away, %d households went to kin, %d joined kin whole); %d times neighbours stood with the raided"
        .format(met(Met.RAIDS), met(Met.RAIDS_ON_HOMES), met(Met.RAIDED_BANDS_SLIPPED_AWAY), met(Met.LARDERS_RAIDED), met(Met.BANDS_DRIVEN_FROM_HOME),
            met(Met.BEATEN_BANDS_MOVED_AWAY), met(Met.BEATEN_HOUSEHOLDS_TO_KIN), met(Met.BEATEN_BANDS_JOINED_KIN), met(Met.NEIGHBOURS_DEFENDED)))
    // (The violence between bands against the record: people killed in raids a year per 1000, of bands living fixed and of
    // bands on the move, as they stand now; the record of mobile foragers has few killed between bands, early farmers many more.)
    run {
        val fixed = bands.filter { it.second.livesFixed() }.sumOf { it.first.size }; val mobile = bands.sumOf { it.first.size } - fixed
        println("     killed in raids this year, per 1000 people: bands living fixed %.2f (%d of %d people), bands on the move %.2f (%d of %d)"
            .format(1000.0 * met(Met.RAID_KILLED_FIXED) / fixed.coerceAtLeast(1), met(Met.RAID_KILLED_FIXED), fixed,
                1000.0 * met(Met.RAID_KILLED_MOBILE) / mobile.coerceAtLeast(1), met(Met.RAID_KILLED_MOBILE), mobile))
    }
    println("     bands' year: %d split, %d small bands joined kin, %d bands at home together became one (%d of them of the two kinds of choosing), %d with homes apart on shared ground; ways of settling quarrels: %d taken up by need, %d lapsed, %d copied"
        .format(met(Met.BANDS_SPLIT), met(Met.SMALL_BANDS_JOINED_KIN), met(Met.BANDS_BECAME_ONE), met(Met.BANDS_OF_TWO_MINDS_BECAME_ONE), met(Met.BANDS_JOINED_ON_SHARED_GROUND),
            met(Met.BANDS_TOOK_UP_A_DISPUTE_WAY), met(Met.BANDS_LET_A_DISPUTE_WAY_LAPSE), met(Met.BANDS_TOOK_UP_ANOTHERS_DISPUTE_WAY)))
    println("     how people fare by kind of hex (births less deaths per 1000 a year by the lore, hunger deaths per 1000, people-years remembered): " + groups.fareLine())
    // (Bands hold their home hex: what they did with their neighbours and their country this year.)
    println("     staying bands' year: %d neighbour meetings (all meetings of bands: %d, of them telling of the country %d), %d gatherings at appointments (%d bands came, %d let theirs go as beyond reach), %d camp shifts within the hex, %d budded into another hex and %d in their parent's, %d bands split off where their time lay beside, %d homes drifted to where their time lay, %d starving bands moved home to where they foresaw food, %d raids set out; discord past the easy size: %d bands split off (counted in budded too), %d times households joined a band with room"
        .format(met(Met.NEIGHBOURS_MET), met(Met.BANDS_MET), met(Met.BANDS_TOLD_OF_COUNTRY), met(Met.APPOINTMENTS_GATHERED), met(Met.BANDS_AT_APPOINTMENTS), met(Met.APPOINTMENTS_OUT_OF_REACH), met(Met.BANDS_SHIFTED_CAMP), met(Met.BANDS_BUDDED_OUT),
            met(Met.BANDS_BUDDED_IN_PLACE), met(Met.HOUSEHOLDS_SEEPED), met(Met.BANDS_RELOCATED), met(Met.BANDS_FLED_HUNGER), met(Met.RAIDS_SET_OUT),
            met(Met.BANDS_SPLIT_BY_DISCORD), met(Met.HOUSEHOLDS_LEFT_IN_DISCORD)))
    fun of(m: Met.Of, w: RiteWalk) = metYear[m.tally(w.label)] ?: 0
    println("     rites by the band's distance from the site: " + RiteWalk.entries.joinToString("; ") { w ->
        val h = of(Met.Of.RITES_HELD, w); val c = of(Met.Of.RITES_CUT_SHORT, w)
        "%s %d held, %d cut short (%.0f%% held, %.0f%% of their days given)".format(w.label, h, c, 100.0 * h / (h + c).coerceAtLeast(1),
            of(Met.Of.RITES_CUT_SHORT_PERCENT_GIVEN, w).toDouble() / c.coerceAtLeast(1))
    })
    fun days(m: Met.Of, part: CustomsPart) = (metYear[m.tally(part.label)] ?: 0) / 10.0
    val parts = listOf(CustomsPart.BURIALS, CustomsPart.RITES, CustomsPart.CLEANING, CustomsPart.NURSING)
    val planned = days(Met.Of.CUSTOMS_DAYS_TO_HAND, CustomsPart.HELD); val free = days(Met.Of.CUSTOMS_DAYS_TO_HAND, CustomsPart.FREE)
    println("     customs' time this year, person-days got of asked: " + parts.joinToString("; ") { part ->
        val asked = days(Met.Of.CUSTOMS_DAYS_ASKED, part); val got = days(Met.Of.CUSTOMS_DAYS_GIVEN, part)
        "%s %.0f of %.0f (%.0f%%)".format(part.label, got, asked, 100.0 * got / asked.coerceAtLeast(1e-9))
    } + "; to hand for them %.0f, %.0f%% of it held by the plan, the rest free".format(planned + free, 100.0 * planned / (planned + free).coerceAtLeast(1e-9)))
    fun line(label: String, key: (Tally.MeetingEnd) -> TallyKey): String {
        fun v(e: Tally.MeetingEnd) = thisYear[key(e)] ?: 0
        val met = v(Tally.MeetingEnd.MET)
        return "%s %d/%d/%d/%d".format(label, met, v(Tally.MeetingEnd.RAIDED), v(Tally.MeetingEnd.PARTNERS), v(Tally.MeetingEnd.RAIDED_HOME)) +
            (if (met > 0) " (%.0f raids a thousand meetings)".format(1000.0 * v(Tally.MeetingEnd.RAIDED) / met) else "")
    }
    println("     meetings this year by understanding (met / raided at meeting / exchanged partners / raided at home): " +
        Tally.Understood.entries.joinToString(", ") { u -> line(u.label) { e -> Tally.meetingsBy(u, e) } })
    println("     meetings this year by customs (met / raided at meeting / exchanged partners / raided at home): " +
        Tally.CustomsApart.entries.joinToString(", ") { c -> line(c.label) { e -> Tally.meetingsBy(c, e) } })
    println("     meetings this year by wariness (met / raided at meeting / exchanged partners / raided at home): " +
        Tally.Wary.entries.joinToString(", ") { w -> line(w.label) { e -> Tally.meetingsBy(w, e) } })
}
