package inflation.world

import inflation.Par
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The world summarised onto hexagonal cells [crowFliesKm] across (centre to centre), for a simulation
 * that moves a few cells a week. The fine terrain is kept only for generation; what the
 * simulation needs from it is carried by the cells and by the borders between them:
 *
 * - A cell knows its mix of ground: land share, its elevations from valley floor to peak, how
 *   much of it is flat, slope or crag, and its rivers.
 * - A border knows what it takes to cross it, as two separate things. The ground: the effort of the
 *   easiest way from the heart of one cell to the heart of the other over the fine terrain, rivers
 *   left aside, and the highest point on that way (a pass). The water: a river lies on the border
 *   when its course passes between the two hexes' centres, so a river that crosses the map makes a
 *   continuous line of river borders; it is graded by its depth at the best crossing along that
 *   stretch (knee deep and less is no obstacle).
 * - A hex that is mostly lake or sea is water, not land.
 *
 * Hexes are "pointy-top" in odd-row offset layout: row r is shifted half a cell right when r is odd.
 */
class HexMap(private val world: World, val hexKm: Double = 10.0) {
    private val grid = world.grid
    private val terrain = world.terrain
    /** Each thread's [cross] search, made first as the borders are worked out while the map is built. */
    @Transient private val crossScratch = ThreadLocal.withInitial { CrossScratch(grid.size) }
    @Transient private val searchers = ThreadLocal.withInitial { LeastEffort(size) }
    /** This thread's least-effort search over the map ([LeastEffort]), clean between searches. */
    fun searcher(): LeastEffort = searchers.get()
    /** Distance between the centres of two rows of hexes, km. */
    val rowKm = hexKm * sqrt(3.0) / 2
    /** Area of one hex, km² (√3/2 of [crowFliesKm] squared, [crowFliesKm] being the distance between centres). */
    val areaKm2 = hexKm * hexKm * sqrt(3.0) / 2
    val cols = (grid.width * grid.cellKm / hexKm).toInt() + 1
    val rows = (grid.height * grid.cellKm / rowKm).toInt() + 1
    val size = cols * rows
    /** Every hex, in order: `for (h in hex.all)`. */
    val all get() = HexRange(size)
    /** A value per hex, from [init]: `hex.floats { h -> ... }`. */
    inline fun floats(init: (Hex) -> Float) = FloatArray(size) { init(Hex(it)) }
    inline fun bools(init: (Hex) -> Boolean) = BooleanArray(size) { init(Hex(it)) }
    inline fun ints(init: (Hex) -> Int) = IntArray(size) { init(Hex(it)) }
    inline fun <reified T> array(init: (Hex) -> T) = Array(size) { init(Hex(it)) }
    /** The hex each fine cell belongs to. */
    val owner = HexArray(grid.size)
    /** Per hex: fine cells, of which land; the fine cell at its heart (easiest ground near its centre), -1 if all sea. */
    val cells = IntArray(size)
    val landCells = IntArray(size)
    val heart = IntArray(size) { -1 }
    /** Per hex: lowest, median and highest land elevation, m; shares of land that is flat (< 5%), slope, and crag (> 45%). */
    val lowM = FloatArray(size); val midM = FloatArray(size); val highM = FloatArray(size)
    val flat = FloatArray(size); val crag = FloatArray(size)
    /** Per way of travelling ([Travel]) and hex border (hex × 6 directions): effort over the ground, flat-ground km, rivers left aside (infinite: no way). */
    val ground = Array(Travel.entries.size) { FloatArray(size * 6) { Float.POSITIVE_INFINITY } }
    /** Per way of travelling and border: the whole effort to cross, ground and water (infinite: no way). */
    val crossings = Array(Travel.entries.size) { FloatArray(size * 6) { Float.POSITIVE_INFINITY } }
    val crossing get() = crossings[Travel.FOOT.ordinal]
    /** Per border: highest point on the way over the ground, m. */
    val passM = FloatArray(size * 6)
    /** Per border: the river on it, its flow, m³/s, and its depth at the best crossing along the border, m (0: none). */
    val riverM3s = FloatArray(size * 6)
    val riverDepthM = FloatArray(size * 6)
    /** Whether each hex is water (mostly lake or sea). */
    val water = BooleanArray(size)
    /**
     * Per way of travelling: effort per fine cell over the ground, rivers and slope left aside (the slope is of the way
     * taken across it, see [Travel.grade]), as a multiple of flat open ground: rough rock, marsh, and cliffs (infinite
     * where a way of travelling cannot go up or down them).
     */
    val costs = Array(Travel.entries.size) { FloatArray(grid.size) }
    val walk get() = costs[Travel.FOOT.ordinal]

    init {
        for (i in 0 until grid.size) {
            val base = terrain.baseCost[i]
            if (!base.isFinite() || world.isSea[i]) { for (c in costs) c[i] = Float.POSITIVE_INFINITY; continue }
            val land = terrain.landCost[i]          // without the river
            val climb = exp(3.5f * terrain.slope[i]) // already in it: the slope is the way's, see [cross]
            for (tr in Travel.entries) costs[tr.ordinal][i] = land / climb * (if (terrain.cliff[i]) tr.cliff else 1f)
        }
        val wet = IntArray(size)
        for (i in 0 until grid.size) {
            val h = hexAt(grid.x(i) * grid.cellKm + 0.5 * grid.cellKm, grid.y(i) * grid.cellKm + 0.5 * grid.cellKm)
            owner[i] = h
            cells[h]++
            if (!world.isSea[i]) landCells[h]++
            if (world.isSea[i] || world.water.isLake(i)) wet[h]++
        }
        for (h in all) water[h] = wet[h] * 2 > cells[h]
        summarise()
        for (h in all) if (water[h]) heart[h] = -1
        riversOnEdges()
        Par.forEachHex("hex map: borders", size) { a ->
            if (heart[a] < 0) return@forEachHex
            for (d in 0 until 3) {
                val b = neighbour(a, d)
                if (b.none || heart[b] < 0) continue
                for (tr in Travel.entries) {
                    cross(a, b, d, tr)
                    // The whole crossing: the ground, plus the river on the border, if any.
                    val g = ground[tr.ordinal][edge(a, d)]
                    val w = tr.water(riverDepthM[edge(a, d)])
                    val e = if (!g.isFinite() || !w.isFinite()) Float.POSITIVE_INFINITY else g + (w - 1f) * RIVER_KM
                    crossings[tr.ordinal][edge(a, d)] = e; crossings[tr.ordinal][edge(b, (d + 3) % 6)] = e
                }
            }
        }
    }

    /** The hex containing the point (x, y) km. */
    fun hexAt(xKm: Double, yKm: Double): Hex {
        // To axial coordinates (pointy-top), round in cube coordinates, back to odd-row offset.
        val q = (sqrt(3.0) / 3 * xKm - 1.0 / 3 * yKm) / (hexKm / sqrt(3.0))
        val r = (2.0 / 3 * yKm) / (hexKm / sqrt(3.0))
        val cx = q; val cz = r; val cy = -cx - cz
        var rx = cx.roundToInt().toDouble(); val ry = cy.roundToInt().toDouble(); var rz = cz.roundToInt().toDouble()
        val dx = abs(rx - cx); val dy = abs(ry - cy); val dz = abs(rz - cz)
        // (Of the three coordinates the one rounded furthest is made to fit the other two; y is not read, so is left.)
        if (dx > dy && dx > dz) rx = -ry - rz else if (!(dy > dz)) rz = -rx - ry
        val row = rz.toInt()
        val col = rx.toInt() + (row - (row and 1)) / 2
        return Hex(row.coerceIn(0, rows - 1) * cols + col.coerceIn(0, cols - 1))
    }

    /** Centre of hex [h], km. */
    fun centreKm(h: Hex): Pair<Double, Double> {
        val col = h.i % cols; val row = h.i / cols
        return hexKm * (col + 0.5 * (row and 1)) to rowKm * row
    }

    /**
     * Distance between the centres of hexes [a] and [b] as the crow flies, km. Not how far anything goes: for that, the going
     * ([inflation.ecology.findWay], [inflation.ecology.reachOf], [inflation.ecology.goingKm]). Each use is listed, with its
     * reason, in CrowFliesTest.
     */
    fun crowFliesKm(a: Hex, b: Hex): Double {
        val ra = a.i / cols; val rb = b.i / cols
        val dx = hexKm * ((a.i - ra * cols) - (b.i - rb * cols) + 0.5 * ((ra and 1) - (rb and 1)))
        val dy = rowKm * (ra - rb)
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    /**
     * The hexes within [most] km of easy going of hex [a] for those travelling as [tr], over the ground as it lies (its
     * borders' [crossings]), without the weather: [each] gets each hex and its km, the nearest first. For what should not
     * turn on a week's weather (whose homes lie apart, where a new band's forebears went); the groups' own searches, with the
     * weather, are [inflation.ecology.reachOf].
     */
    inline fun groundWithin(a: Hex, most: Float, tr: Travel = Travel.FOOT, each: (Hex, Float) -> Unit) {
        val le = searcher(); le.start(a)
        val cost = crossings[tr.ordinal]
        try { while (true) { val h = le.next(); if (h.none) break; each(h, le.dist(h)); le.across(this, h, cost, most) } } finally { le.clear() }
    }

    /** The km of easy going from hex [a] to hex [b] over the ground as it lies ([groundWithin]), if within [most]; else null. */
    fun groundKm(a: Hex, b: Hex, most: Float, tr: Travel = Travel.FOOT): Float? {
        if (a == b) return 0f
        // (The going is never shorter than the straight line: no search for a pair further apart than that.)
        if (crowFliesKm(a, b) > most) return null
        groundWithin(a, most, tr) { h, km -> if (h == b) return km }
        return null
    }

    /** The hexes next to [ring] not yet in [seen] (which takes them in), in the order they are reached: the next ring outward. */
    fun nextRing(ring: List<Hex>, seen: MutableSet<Hex>): List<Hex> {
        val next = ArrayList<Hex>()
        for (h in ring) for (d in 0 until 6) { val q = neighbour(h, d); if (!q.none && seen.add(q)) next += q }
        return next
    }

    /** The neighbour of [h] in direction [d] (0 E, 1 SE, 2 SW, 3 W, 4 NW, 5 NE), or [Hex.NONE] off the map. */
    fun neighbour(h: Hex, d: Int): Hex {
        val col = h.i % cols; val row = h.i / cols
        val odd = row and 1
        val (dc, dr) = if (odd == 1) ODD[d] else EVEN[d]
        val c = col + dc; val r = row + dr
        return if (c < 0 || r < 0 || c >= cols || r >= rows) Hex.NONE else Hex(r * cols + c)
    }

    /** Hex [h]'s column and row in the odd-row offset layout; the hex at column [col] of row [row]. */
    fun col(h: Hex): Int = h.i % cols
    fun row(h: Hex): Int = h.i / cols
    fun at(col: Int, row: Int): Hex = Hex(row * cols + col)

    /** Hex [h]'s border in direction [d], as an index into the arrays kept per border ([crossings], [passM], ...). */
    fun edge(h: Hex, d: Int): Int = h.i * 6 + d

    private fun summarise() {
        val elevs = Array(size) { ArrayList<Float>() }
        val flatN = IntArray(size); val cragN = IntArray(size)
        for (i in 0 until grid.size) {
            if (world.isSea[i]) continue
            val h = owner[i]
            elevs[h] += world.elevation[i]
            val s = terrain.slope[i]
            if (s < 0.05f) flatN[h]++
            if (s > 0.45f) cragN[h]++
        }
        for (h in all) {
            val e = elevs[h]
            if (e.isEmpty()) continue
            e.sort()
            lowM[h] = e.first(); midM[h] = e[e.size / 2]; highM[h] = e.last()
            flat[h] = flatN[h].toFloat() / e.size; crag[h] = cragN[h].toFloat() / e.size
        }
        // The heart of a hex: its easiest ground, preferring the middle, so a hex of valley and ridge
        // is entered at the valley; and on the largest stretch of its land that hangs together on
        // foot, so a scrap of land cut off by a river or a ring of cliffs is not taken for the hex.
        // (Weighed by the going as it was before the slope became the way's ([Travel.grade]), the steepest slope off
        // each cell, cliffs a scramble: so the hearts, where borders are crossed from, stay where they were.)
        val seat = FloatArray(grid.size) { i ->
            val base = terrain.baseCost[i]
            if (!base.isFinite() || world.isSea[i]) Float.POSITIVE_INFINITY else {
                val sl = terrain.slope[i]
                terrain.landCost[i] / exp(3.5f * sl) * (exp(3.5f * sl) * (if (sl > 0.35f) exp(25f * (sl - 0.35f)) else 1f)) * (if (terrain.cliff[i]) 50f else 1f)
            } }
        val part = IntArray(grid.size) { -1 }
        val partSize = ArrayList<Int>()
        val largest = IntArray(size) { -1 }
        val queue = IntArray(grid.size)
        for (s in 0 until grid.size) {
            if (part[s] >= 0 || !seat[s].isFinite()) continue
            val id = partSize.size
            var head = 0; var tail = 0
            queue[tail++] = s; part[s] = id
            while (head < tail) {
                val i = queue[head++]
                val xi = grid.x(i); val yi = grid.y(i)
                for (k in 0 until 8) {
                    val nx = xi + DX8[k]; val ny = yi + DY8[k]
                    if (!grid.inBounds(nx, ny)) continue
                    val j = grid.index(nx, ny)
                    if (part[j] >= 0 || owner[j] != owner[s] || !seat[j].isFinite()) continue
                    if (k >= 4 && (!seat[grid.index(xi + DX8[k], yi)].isFinite() || !seat[grid.index(xi, yi + DY8[k])].isFinite())) continue
                    part[j] = id; queue[tail++] = j
                }
            }
            partSize += tail
            val h = owner[s]
            if (largest[h] < 0 || tail > partSize[largest[h]]) largest[h] = id
        }
        val best = FloatArray(size) { Float.POSITIVE_INFINITY }
        for (i in 0 until grid.size) {
            if (!seat[i].isFinite()) continue
            val h = owner[i]
            if (part[i] != largest[h]) continue
            val (cx, cy) = centreKm(h)
            val off = kotlin.math.hypot(grid.x(i) * grid.cellKm - cx, grid.y(i) * grid.cellKm - cy) / hexKm
            val score = (seat[i] * (1 + 2 * off)).toFloat()
            if (score < best[h]) { best[h] = score; heart[h] = i }
        }
    }

    /** Works out the border between [a] and its neighbour [b] in direction [d], keeping to the two hexes. */
    private fun cross(a: Hex, b: Hex, d: Int, tr: Travel) {
        val walk = costs[tr.ordinal]
        val from = heart[a]; val to = heart[b]
        val sc = crossScratch.get()
        val dist = sc.dist; val via = sc.via; val q = sc.heap
        try {
        dist[from] = 0f; sc.touch(from); q.push(0f, from)
        val ck = grid.cellKm.toFloat()
        var found = false
        while (q.size > 0) {
            val dd = q.peekKey(); val i = q.pop()
            if (i == to) { found = true; break }
            if (dd > dist[i]) continue
            val xi = grid.x(i); val yi = grid.y(i)
            for (k in 0 until 8) {
                val nx = xi + DX8[k]; val ny = yi + DY8[k]
                if (!grid.inBounds(nx, ny)) continue
                val j = grid.index(nx, ny)
                if (owner[j] != a && owner[j] != b) continue
                if (!walk[j].isFinite()) continue
                // No slipping diagonally between two cells of a river or cliff line.
                if (k >= 4 && (!walk[grid.index(xi + DX8[k], yi)].isFinite() || !walk[grid.index(xi, yi + DY8[k])].isFinite())) continue
                // (The slope of the step itself, up or down, not of the steepest way off either cell: going along a
                // hillside is easy, and up a steep one the way zigzags, [Travel.grade].)
                val len = if (k < 4) 1f else 1.4142f
                val grade = (world.elevation[j] - world.elevation[i]) / (len * ck * 1000f)
                val nd = dd + len * ck * 0.5f * (walk[i] + walk[j]) * tr.grade(grade)
                if (nd < dist[j]) { if (dist[j] == Float.POSITIVE_INFINITY) sc.touch(j); dist[j] = nd; via[j] = i; q.push(nd, j) }
            }
        }
        if (!found) return
        // Along the way: its highest point.
        var top = world.elevation[to]
        var i = to
        while (i != from) { top = max(top, world.elevation[i]); i = via[i] }
        val e = dist[to]
        val back = (d + 3) % 6
        ground[tr.ordinal][edge(a, d)] = e; ground[tr.ordinal][edge(b, back)] = e
        if (tr == Travel.FOOT) { passM[edge(a, d)] = top; passM[edge(b, back)] = top }
        } finally { sc.reset() }
    }

    /** One thread's [cross] search: least effort so far per cell (infinite untouched), the way there, and the cells touched. */
    private class CrossScratch(n: Int) {
        val dist = FloatArray(n) { Float.POSITIVE_INFINITY }; val via = IntArray(n)
        val heap = FloatHeap(256); private var touched = IntArray(256); private var count = 0
        fun touch(i: Int) { if (count == touched.size) touched = touched.copyOf(2 * count); touched[count++] = i }
        fun reset() { for (k in 0 until count) dist[touched[k]] = Float.POSITIVE_INFINITY; count = 0; heap.clear() }
    }

    /**
     * Puts the rivers on the borders they run between: each reach of a river deep enough to matter
     * (over the knee where it is easiest) that passes between the centres of two neighbouring hexes
     * puts the river on their border, at the best crossing depth of the reaches doing so.
     */
    private fun riversOnEdges() {
        val recv = world.water.drainage.receiver
        val ck = grid.cellKm
        for (i in 0 until grid.size) {
            val r = recv[i]
            if (r == i || world.isSea[i] || world.riverClass(i) < RiverClass.STREAM) continue
            val depth = terrain.crossingDepthM(i)
            if (depth <= KNEE) continue
            val ax = (grid.x(i) + 0.5) * ck; val ay = (grid.y(i) + 0.5) * ck
            val bx = (grid.x(r) + 0.5) * ck; val by = (grid.y(r) + 0.5) * ck
            // The hexes near the reach, and their borders.
            val near = HashSet<Hex>()
            for (h in listOf(owner[i], owner[r])) { near += h; for (d in 0 until 6) neighbour(h, d).let { if (!it.none) near += it } }
            for (h in near) for (d in 0 until 3) {
                val n = neighbour(h, d)
                if (n.none || n !in near) continue
                val (hx, hy) = centreKm(h); val (nx, ny) = centreKm(n)
                if (!segmentsCross(ax, ay, bx, by, hx, hy, nx, ny)) continue
                val k = edge(h, d); val back = edge(n, (d + 3) % 6)
                val best = if (riverDepthM[k] == 0f) depth else min(riverDepthM[k], depth)
                riverDepthM[k] = best; riverDepthM[back] = best
                riverM3s[k] = max(riverM3s[k], world.water.discharge[i]); riverM3s[back] = riverM3s[k]
            }
        }
    }

    private fun segmentsCross(ax: Double, ay: Double, bx: Double, by: Double, cx: Double, cy: Double, dx: Double, dy: Double): Boolean {
        fun side(px: Double, py: Double, qx: Double, qy: Double, rx: Double, ry: Double) = (qx - px) * (ry - py) - (qy - py) * (rx - px)
        val d1 = side(cx, cy, dx, dy, ax, ay); val d2 = side(cx, cy, dx, dy, bx, by)
        val d3 = side(ax, ay, bx, by, cx, cy); val d4 = side(ax, ay, bx, by, dx, dy)
        return (d1 > 0) != (d2 > 0) && (d3 > 0) != (d4 > 0)
    }

    /** Least effort from hex [a] to every hex, over the borders, travelling as [tr]; infinite where there is no way. */
    fun efforts(a: Hex, tr: Travel = Travel.FOOT): FloatArray {
        val crossing = crossings[tr.ordinal]
        val le = searcher(); le.start(a)
        while (true) { val h = le.next(); if (h.none) break; le.across(this, h, crossing) }
        val dist = FloatArray(size) { Float.POSITIVE_INFINITY }
        for (i in 0 until le.reached.size) { val h = le.reached[i]; dist[h] = le.dist(h) }
        le.clear()
        return dist
    }

    /**
     * Ways of travelling, each with how hard slopes are, as Tobler's hiking rule has it for people on foot (effort grows
     * as e^(ease × |grade + 0.05|), the easiest a gentle descent), the steepest grade it keeps to by zigzagging where the
     * ground is steeper ([zig]: the way then grows longer instead of steeper, so effort grows with the grade, not as its
     * exponent), the steepest it can scramble at all ([scramble]: steeper is closed), its waters, and cliffs (a factor on
     * the going; infinite: closed). Grades are rise over run, between fine cells.
     * (Olli 2026-11-07: practically impassable barriers are real but rare; a border no one can cross must be closed, not
     * a huge number. Before, slopes above a steep grade grew as e^(25 × excess) on top of the climb, in the cell's steepest
     * direction whatever the way: 4-8% of land borders cost over 200 km, the costliest 10^34 times flat ground.)
     */
    enum class Travel(val ease: Float, val zig: Float, val scramble: Float, private val wade: Float, private val deepest: Float, val cliff: Float) {
        /** On foot and lightly loaded: most animals, hunting and raiding parties. Waist deep is hard, over the chest closed; cliffs closed. */
        FOOT(3.5f, 0.3f, 1.2f, 1f, 1.5f, Float.POSITIVE_INFINITY),
        /** Sure-footed on crags: ibex, mouflon, leopards. Water as for those on foot; cliffs only slow them. */
        CLIMB(2f, 0.6f, 3f, 1f, 1.5f, 3f),
        /** A band moving camp with its stores, children and old: slopes cost far more, water over the knee is hard, over the waist closed, and cliffs closed. */
        LADEN(5f, 0.2f, 0.8f, 0.5f, 1f, Float.POSITIVE_INFINITY),
        /** Swimmers and waders (deer, horses, hippos): a deep river slows them, only a great one stops them; cliffs closed. */
        SWIM(3.5f, 0.3f, 1.2f, 2.5f, 4f, Float.POSITIVE_INFINITY);

        /**
         * Effort factor for a step at [grade] (rise over run, up positive), against flat ground: Tobler's rule, or where
         * zigzagging at [zig] is easier, that; infinite beyond [scramble].
         */
        fun grade(grade: Float): Float {
            val g = abs(grade)
            if (g > scramble) return Float.POSITIVE_INFINITY
            fun tobler(x: Float) = exp(ease * (abs(x + 0.05f) - 0.05f))
            val direct = tobler(grade)
            if (g <= zig) return direct
            return min(direct, g / zig * tobler(if (grade > 0f) zig else -zig))
        }

        /** Effort factor for getting across water [depth] m deep at its easiest point; infinite where it cannot be crossed. */
        fun water(depth: Float): Float = when {
            depth < KNEE -> 1f
            depth < wade -> 1f + 4f * (depth - KNEE) / (wade - KNEE)
            depth < deepest -> 5f + 25f * (depth - wade) / (deepest - wade)
            else -> Float.POSITIVE_INFINITY
        }
    }

    companion object {
        /** Water up to the knee, m, is crossed without trouble. */
        const val KNEE = 0.5f
        /** How much ground the water's effort factor applies to when a river is crossed, km. */
        const val RIVER_KM = 1f
        // Neighbour offsets (col, row) for even and odd rows: E, SE, SW, W, NW, NE.
        private val EVEN = arrayOf(1 to 0, 0 to 1, -1 to 1, -1 to 0, -1 to -1, 0 to -1)
        private val ODD = arrayOf(1 to 0, 1 to 1, 0 to 1, -1 to 0, 0 to -1, 1 to -1)
        private val DX8 = intArrayOf(1, -1, 0, 0, 1, 1, -1, -1)
        private val DY8 = intArrayOf(0, 0, 1, -1, 1, -1, 1, -1)
    }
}

