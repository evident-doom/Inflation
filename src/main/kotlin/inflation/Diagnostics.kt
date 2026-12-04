package inflation

/**
 * The diagnostics a world runs with, as the config keys ask for them: read once, when the world is made ([inflation.world.HexLand.diag]),
 * and each world its own, so worlds side by side in one process (training, ab runs) keep their checks and counts apart. A
 * diagnostic only reports: it draws nothing from the model's streams and changes nothing in the run.
 *
 * Every diagnostic a world switches on is here. The others are of two kinds and stay where they are: the sampled lines
 * on stderr ([Trace], each with its own key and share of the cases), and the reports a tool prints from a world it runs
 * (huntDiag, fedDiag, follow and the like, [inflation.tools.fauna.Diagnostics]).
 */
class Diagnostics(
    /** A key's value, as [Config] reads it (a test gives its own; [OFF] has none). */
    read: (Config.Key) -> String? = Config::string,
) {
    private val flag = { k: Config.Key -> read(k)?.toBooleanStrict() ?: false }

    /** audit: the books of water and matter are kept and checked after each phase ([Books]). */
    val audit = flag(Config.Key.AUDIT)

    /** moveTrace: a band choosing by the hand-written score books what moved it ([inflation.ecology.bookMove]). */
    val moveTrace = flag(Config.Key.MOVE_TRACE)

    /** thatchTrace: each band-week its survival pass stopped short of a thatched hut, what thatching would have done. */
    val thatchTrace = flag(Config.Key.THATCH_TRACE)

    /** huntSteps: each step of the hunt counted by prey kind, into the history ("hunt diag/KIND/STEP"). */
    val huntSteps = flag(Config.Key.HUNT_STEPS)

    /** shrubDiag: the shrubs' kg gained or lost by each process ([inflation.world.HexPlants.shrubBook]). */
    val shrubDiag = flag(Config.Key.SHRUB_DIAG)

    /** staleCheck: reads of the who-is-where indexes made after groups moved or were made, counted ([inflation.ecology.trace.StaleCheck]). */
    val staleCheck = flag(Config.Key.STALE_CHECK)

    /** doomList: each band's end, listed ([inflation.ecology.trace.DoomWatch]). */
    val doomList = flag(Config.Key.DOOM_LIST)

    /** doomTrace=ID,ID: those bands' choices, in full, as they head to their end. */
    val doomTrace: Set<Int> = read(Config.Key.DOOM_TRACE)?.split(',')?.mapNotNull { it.trim().toIntOrNull() }?.toSet() ?: emptySet()

    /** perilTrace: the bands that walk into peril, and why ([inflation.ecology.trace.PerilWatch]). */
    val perilTrace = flag(Config.Key.PERIL_TRACE)

    /**
     * stateHashes=Y.M-Y.M: the months (year × 12 + month, as the census counts them, both ends kept) after each of whose
     * phases a line of each saved field's CRC is printed, and each wave of the parties' foraging digested; null for none.
     */
    val stateHashes: LongRange? = read(Config.Key.STATE_HASHES)?.let { span ->
        val (a, b) = span.split('-').map { month(it) }
        a..b
    }

    /** forageWatch=ID: with [stateHashes], every pass of that party's foraging in full; -1 for none. */
    val forageWatch: Int = read(Config.Key.FORAGE_WATCH)?.trim()?.toInt() ?: -1

    /** nanWatch=ID@Y.M: from that month on, the fields of group ID and its band that are not finite, after every phase. */
    val nanWatch: NanWatch? = read(Config.Key.NAN_WATCH)?.let { spec ->
        val (id, at) = spec.split('@')
        NanWatch(id.trim().toInt(), month(at))
    }

    /** The group [id] whose fields [nanWatch] follows, from month [from] (year × 12 + month). */
    data class NanWatch(val id: Int, val from: Long)

    companion object {
        /** No diagnostics at all, whatever the config says. */
        val OFF = Diagnostics { null }

        /** Y.M as a month count, year × 12 + month. */
        private fun month(text: String): Long = text.trim().split('.').let { it[0].toLong() * 12 + it[1].toLong() }
    }
}
