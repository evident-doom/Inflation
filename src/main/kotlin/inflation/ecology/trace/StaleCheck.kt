package inflation.ecology.trace

import inflation.ecology.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.LongAdder

/**
 * A world's check, off unless its diagnostics ask for it (staleCheck=true, [on]), for reads of the step's who-is-where indexes made after groups
 * moved or were made since the index was built ([moved], [read]): the first step of making one index of who is where
 * (docs/design/consolidation-review.md, 4). Each index is stamped with [moves] when it is built, or, one that finds groups
 * by id (where they are does not matter to it), with [makes]; a read with another count is counted by index and the line that
 * read it, and the counts are printed when the run ends. Changes nothing in the run.
 */
internal class StaleCheck(val on: Boolean) {

    /** Groups moved into another hex, or made, so far (only counted when [on]). */
    private val moves = java.util.concurrent.atomic.AtomicLong()

    /** Groups made so far (only counted when [on]). */
    private val makes = java.util.concurrent.atomic.AtomicLong()

    /** A group moved into another hex. */
    fun moved() { if (on) moves.incrementAndGet() }

    /** A new group was made: it is somewhere new, too. */
    fun made() { if (on) { moves.incrementAndGet(); makes.incrementAndGet() } }

    /** The count an index of where groups are built now carries. */
    fun stamp(): Long = moves.get()

    /** The count an index of groups by id built now carries. */
    fun madeStamp(): Long = makes.get()

    /** Where an index was read: which, and the file and line that read it. */
    private data class Site(val index: String, val file: String?, val line: Int) {
        override fun toString() = "$index read at $file:$line"
    }
    private val reads = ConcurrentHashMap<Site, LongAdder>()
    private val all = ConcurrentHashMap<Site, LongAdder>()

    /** A read of [index] of where groups are, built at [stamp]: counted as stale where groups have moved or been made since. */
    fun read(index: String, stamp: Long) { if (on) count(index, stamp != moves.get(), CALLER) }

    /**
     * As [read], for a lookup made through [WhoIsWhere], counted by the line that asked [WhoIsWhere]; [byId] for one of groups by
     * id, built at [madeStamp]: stale only where groups have been made since.
     */
    fun readThrough(index: String, stamp: Long, byId: Boolean) { if (on) count(index, stamp != (if (byId) makes else moves).get(), CALLER + 1) }


    /** Counts a read by the line [depth] frames up (see [CALLER]). */
    private fun count(index: String, stale: Boolean, depth: Int) {
        val f = Throwable().stackTrace.getOrNull(depth)
        val at = Site(index, f?.fileName, f?.lineNumber ?: -1)
        all.computeIfAbsent(at) { LongAdder() }.increment()
        if (stale) reads.computeIfAbsent(at) { LongAdder() }.increment()
    }

    private companion object {
        /** The stack frame of the line that called [read], seen from [count]. */
        const val CALLER = 2
    }

    init {
        if (on) Runtime.getRuntime().addShutdownHook(Thread {
            println("stale reads of the who-is-where indexes (read after groups moved or were made since it was built: stale / all reads):")
            for ((k, n) in all.entries.sortedBy { it.key.toString() }) println("  $k: ${reads[k]?.sum() ?: 0} / ${n.sum()}")
        })
    }
}
