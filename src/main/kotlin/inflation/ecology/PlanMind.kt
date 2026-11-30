package inflation.ecology

import inflation.Config

/**
 * How a band chooses ([Band.mind]) (review/2026-11-05-people-models-harmonize.md). Beyond the rules every band lives by
 * alike (the deaths a place would cost and the filter that never takes a place a survival step deadlier than the safest,
 * the survival pass's essentials, the chore asks, what its customs owe, the raids' gate), a band's week has these choices:
 * - where it would go: the place it scores best ([HexGroups.policyFor], a learned network, else the hand-written
 *   [GroupPlanner.scorePlace]); set by the config, not the band;
 * - whether it leaves where it is ([gate]);
 * - how it splits its week's days: its ways' weights ([BandTime.plan]);
 * - its ways' dials: the ways network ([HexGroups.ways]), the scaffold's without one.
 * [NETS], the forager, is the one mind. (The planning kind, PLANS, was dropped with t.planners, Olli 2026-11-30.)
 * Bands of two minds do not merge at a meeting; at home they may become one, choosing as the larger did.
 * (The entries' names are what a save keeps: they must not change.)
 */
enum class Mind(val label: String, private val gateAsBuilt: MoveGate) {
    NETS("nets", MoveGate.BEST);

    /**
     * Its gate as this run has it: as built, but under t.foragerSlots, a diagnostic key for the slot-by-slot A/B
     * (review/2026-11-05-people-models-harmonize.md, step 7): `gate:draw|best|surplus`. `t.foragerSlots=gate:draw` gives
     * the nets' bands back the explore draw they had before gate:best was made theirs (Olli 2026-11-06). (Read once a run,
     * from the config.)
     */
    private val slots by lazy(LazyThreadSafetyMode.PUBLICATION) {
        Slots.parse(Config.tuning(FORAGER_SLOTS), Slots(gateAsBuilt), FORAGER_SLOTS)
    }
    val gate: MoveGate get() = slots.gate
}

/** The config key that sets the nets' bands' gate ([Mind.NETS]). */
internal const val FORAGER_SLOTS = "t.foragerSlots"

/** A mind's slots ([Mind]). */
internal data class Slots(val gate: MoveGate) {
    companion object {
        /** [given] (as the config [key] has it; null or blank: none) over [base]. Stops on a slot or a value it does not know. */
        fun parse(given: String?, base: Slots, key: String = FORAGER_SLOTS): Slots {
            var out = base
            for (part in given.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }) {
                val (slot, value) = part.split(":").map { it.trim() }.takeIf { it.size == 2 }
                    ?: error("$key: \"$part\" is not slot:value (gate:draw|best|surplus)")
                out = when (slot) {
                    "gate" -> out.copy(gate = when (value) { "draw" -> MoveGate.EXPLORE_DRAW; "best" -> MoveGate.BEST; "surplus" -> MoveGate.SURPLUS; else -> error("$key: gate is draw, best or surplus, not $value") })
                    else -> error("$key: no slot \"$slot\" (gate)")
                }
            }
            return out
        }
    }
}

/** How a band decides whether to leave where it is ([Mind.gate]). */
enum class MoveGate {
    /** It goes where a draw by its will to explore over its places' scores sends it ([exploreChoice]); leaving's lives count in each place's deaths ([Band.leavingDying]). */
    EXPLORE_DRAW,
    /**
     * As [EXPLORE_DRAW], but it draws nothing: it goes to the best by its scores of the places no deadlier than the safest by
     * a step ([exploreBest]), its will to explore aside. The nets' bands' gate ([Mind.NETS]) since Olli 2026-11-06: without
     * the draw they had 5-6% more people at 10 years (gatebest, gatesurplus; review/2026-11-05-people-models-harmonize.md
     * section 11), though they then seldom move.
     */
    BEST,
    /**
     * As [BEST], but in a week its stores are above its aim and it is well fed ([hasSurplus]) it draws as [EXPLORE_DRAW]: it
     * explores for exploring's sake only with food to spare. (Diagnostic only, through t.foragerSlots; Olli 2026-11-06.)
     */
    SURPLUS,
}

/** The learned chooser group [g] weighs its places by: its kind's ([HexGroups.policies]); null for none (the hand-written score). */
internal fun HexGroups.policyFor(g: HexGroup): HexPolicy? = policies[g.species]
