package inflation.learning

import inflation.ecology.FutureYears
import inflation.EnumFloats
import inflation.ecology.HexGroup
import inflation.ecology.Lost
import inflation.ecology.lostSlot
import inflation.enumFloats
import kotlin.math.max
import kotlin.math.min

/**
 * What became of the members of every group in a training world, week by week, so that a choice is
 * judged by the fate of those who made it: their own births and deaths count; members a group takes in
 * from others that join it do not, and once a group joins another its members fare as that one does.
 * Offshoots take their share of a group's members with them. For bands, the luck in their own births
 * and deaths ([HexGroup.luck]) is taken out, so a choice is judged by what it made likely, not by chance.
 * Each week's foreseen survival of a band ([HexGroup.foreseen]) is kept too, for the members' share foreseen alive ([own]).
 * A band's members count by the years they have ahead ([FutureYears]: a child more than a grown one, an elder less), and
 * their growing up and growing old count as luck ([HexGroup.yearsLuck]); an animal group's count by heads.
 * The weeks no choice still waiting needs are let go, so a world can live on for ever.
 */
class Outcomes {
    private companion object { val LOST_N = Lost.entries.size }
    private class Track(var base: Int) {
        var size = FloatArray(64); var heads = IntArray(64); var gain = FloatArray(64); var luck = FloatArray(64) { Float.NaN }; var fore = FloatArray(64) { 1f }; var n = 0
        /** The week's deaths as its odds made them likely, by class ([lostSlot], as [HexGroup.lost]). */
        var lost = FloatArray(LOST_N * 64)
        private fun grow(i: Int) {
            if (i >= size.size) { val m = max(2 * size.size, i + 1); size = size.copyOf(m); heads = heads.copyOf(m); gain = gain.copyOf(m); lost = lost.copyOf(LOST_N * m); val old = luck.size; luck = luck.copyOf(m); fore = fore.copyOf(m); for (k in old until m) { luck[k] = Float.NaN; fore[k] = 1f } }
        }
        fun set(w: Int, s: Float, headCount: Int, l: Float, f: Float, week: EnumFloats<Lost>?) {
            val i = w - base; if (i < 0) return; grow(i); size[i] = s; heads[i] = headCount; luck[i] = l; fore[i] = f; n = max(n, i + 1)
            for (c in Lost.entries) lost[lostSlot(i, c)] = week?.get(c) ?: 0f
        }
        fun lost(w: Int, c: Lost) = (w - base).let { if (it in 0 until n) lost[lostSlot(it, c)] else 0f }
        fun took(w: Int, members: Float) { val i = w - base; if (i < 0) return; grow(i); gain[i] += members; n = max(n, i + 1) }
        fun size(w: Int) = (w - base).let { if (it in 0 until n) size[it] else 0f }
        /** Its members' years ahead a head in week [w] (1 if none were there). */
        fun perHead(w: Int) = (w - base).let { if (it in 0 until n && heads[it] > 0) size[it] / heads[it] else 1f }
        fun gain(w: Int) = (w - base).let { if (it in 0 until n) gain[it] else 0f }
        fun fore(w: Int) = (w - base).let { if (it in 0 until n) fore[it] else 1f }
        // (As last seen, once it is gone.)
        fun luck(w: Int): Float { var k = min(w - base, n - 1); while (k > 0 && luck[k].isNaN()) k--; return if (k < 0 || luck[k].isNaN()) 0f else luck[k] }
        fun cut(w: Int) {
            val d = w - base; if (d <= 0) return
            val keep = luck(w - 1)
            if (d >= n) { n = 0; size.fill(0f); heads.fill(0); gain.fill(0f); lost.fill(0f); luck.fill(Float.NaN); fore.fill(1f) } else { size = size.copyOfRange(d, size.size); heads = heads.copyOfRange(d, heads.size); gain = gain.copyOfRange(d, gain.size); lost = lost.copyOfRange(LOST_N * d, lost.size); luck = luck.copyOfRange(d, luck.size); fore = fore.copyOfRange(d, fore.size); n -= d; if (luck[0].isNaN()) luck[0] = keep }
            base = w
        }
    }

    /** A group joined another: in [week], into group [into], with [members] (in years ahead, as the tracks count). */
    private class Join(val into: Int, val week: Int, val members: Float)

    private val tracks = HashMap<Int, Track>()
    private val born = HashMap<Int, Int>()
    private val children = HashMap<Int, MutableList<Int>>()
    private val joined = HashMap<Int, Join>()
    /** What each band's [HexGroup.lost] stood at last week, for this week's. */
    private val lastLost = HashMap<Int, EnumFloats<Lost>>()

    /** Week [week]'s numbers: [groups] (the world's list) and [merged], those that joined another this week. */
    fun record(week: Int, groups: Collection<HexGroup>, merged: Collection<HexGroup>) {
        for (g in groups) {
            if (g.parent >= 0 && g.id !in born) { born[g.id] = week; children.getOrPut(g.parent) { ArrayList() } += g.id }
            val tr = tracks.getOrPut(g.id) { Track(week) }
            val thisWeek = if (g.species.human) lastLost.getOrPut(g.id) { enumFloats<Lost>() }.let { was -> enumFloats<Lost> { c -> (g.lost(c) - was[c]).also { was[c] = g.lost(c) } } } else null
            tr.set(week, if (g.alive) FutureYears.of(g) else 0f, if (g.alive) g.size else 0, if (g.species.human) g.yearsLuck else 0f, if (g.species.human && g.alive) g.foreseen else 1f, thisWeek)
        }
        for (g in merged) {
            if (g.id in joined || g.mergedSize < 0) continue
            if (g.mergedInto < 0) continue
            // (Its members as they were last week, in years ahead.)
            val members = g.mergedSize * (tracks[g.id]?.perHead(week - 1) ?: 1f)
            joined[g.id] = Join(g.mergedInto, week, members)
            tracks.getOrPut(g.mergedInto) { Track(week) }.took(week, members)
        }
    }

    /**
     * How the members of group [id] at week [from] fare through week [from] + [weeks]: their numbers (in years ahead, see
     * [FutureYears]) at each of those weeks (index 0 for week from+1); and into [foreseen] (if given), of those numbers, the
     * share each group they are then in foresees alive a year ahead, summed ([HexGroup.foreseen]); and into [lost] (if given, three to a
     * week), of the deaths the week's odds made likely among them, by class ([HexGroup.lost]: the members' share of their group's).
     */
    fun own(id: Int, from: Int, weeks: Int, foreseen: FloatArray? = null, lost: FloatArray? = null): FloatArray {
        val out = FloatArray(weeks)
        follow(id, from, tracks[id]?.size(from) ?: 0f, from + weeks, out, from, 0, foreseen, lost)
        return out
    }

    /** Group [id]'s members in week [w], in years ahead as [own] counts them (0 if not seen then). */
    fun members(id: Int, w: Int): Float = tracks[id]?.size(w) ?: 0f

    /** Group [id]'s foreseen survival as it stood in week [w] (1 if not a band, or not seen then). */
    fun foreseen(id: Int, w: Int): Float = tracks[id]?.fore(w) ?: 1f

    private fun follow(id0: Int, from: Int, start: Float, to: Int, out: FloatArray, base: Int, depth: Int, foreseen: FloatArray?, lost: FloatArray?) {
        var id = id0; var own = start
        for (w in from + 1..to) {
            if (own <= 0f) return
            val tr = tracks[id] ?: return
            val before = tr.size(w - 1)
            if (before <= 0f) return
            val j = joined[id]
            if (j != null && j.week == w) {
                // (Those lost this week before joining are lost; the rest go on with the group they joined.)
                own *= j.members / before
                id = j.into
            } else {
                if (depth < 3) for (c in children[id].orEmpty()) if (born[c] == w) {
                    val members = tracks[c]?.size(w) ?: 0f
                    if (members <= 0f) continue
                    val share = own / before * members
                    out[w - base - 1] += share
                    if (foreseen != null) foreseen[w - base - 1] += share * (tracks[c]?.fore(w) ?: 1f)
                    follow(c, w, share, to, out, base, depth + 1, foreseen, lost)
                }
                if (lost != null) for (k in Lost.entries) lost[lostSlot(w - base - 1, k)] += own / before * tr.lost(w, k)
                // Its own births and deaths, less those it took in and, for bands, less their luck this week.
                val kept = tr.size(w) - tr.gain(w) - (tr.luck(w) - tr.luck(w - 1))
                own *= max(0f, kept) / before
            }
            out[w - base - 1] += own
            if (foreseen != null) foreseen[w - base - 1] += own * (tracks[id]?.fore(w) ?: 1f)
        }
    }

    /** Lets go of the weeks before [oldest], and of the groups gone before it that are not in [here]. */
    fun cut(oldest: Int, here: Set<Int>) {
        val it = tracks.entries.iterator()
        while (it.hasNext()) { val (id, tr) = it.next(); if (id !in here && tr.base + tr.n <= oldest) it.remove() else tr.cut(oldest) }
        joined.keys.retainAll(tracks.keys)
        born.keys.retainAll(tracks.keys)
        lastLost.keys.retainAll(tracks.keys)
        children.keys.retainAll(tracks.keys)
    }
}
