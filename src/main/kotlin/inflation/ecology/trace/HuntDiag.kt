package inflation.ecology.trace

import inflation.ecology.*
import kotlin.math.roundToInt

/** Diagnostic (huntSteps): counts each step of the hunt by prey kind, into the history ("hunt diag/KIND/STEP"). */
internal val HUNT_DIAG = inflation.Config.flag(inflation.Config.Key.HUNT_STEPS, false)

/** A step of the hunt that [diag] counts. */
internal enum class HuntStep(val label: String) {
    RESIDENT_KILLS("resident kills"),
    // (A group's hunts of game in the wild, by the hunter ([huntGame]): the kills its rates gave unchecked, those left as the game
    // falls ([takenOfGame]), and the hunts that took a tenth or more of what was there.)
    HUNT_UNCHECKED("hunt kills unchecked"), HUNT_TAKEN("hunt kills as game falls"), HUNT_DEPLETING("hunts taking a tenth"), HUNT_CALLS("hunts"), RESIDENT_BANDS_MET("resident bands met"), RESIDENT_BANDS_MET_UNSEEN("resident bands met unseen"),
    // (The resident hunters' take at places where bands camp with herds, by the prey kind, kept and wild alike: heads held as
    // the week starts, summed over the weeks, and heads the residents took in them; taken over held is each one's weekly
    // share lost ([HexGroups.herdsForBeasts], [HexFauna.campTaken]).)
    KEPT_YOUNG_HELD("kept young held"), KEPT_YOUNG_TAKEN("kept young taken"), KEPT_GROWN_HELD("kept grown held"),
    KEPT_GROWN_TAKEN("kept grown taken"), WILD_YOUNG_AT_CAMPS("wild young at camps"), WILD_YOUNG_TAKEN_AT_CAMPS("wild young taken at camps"),
    WILD_GROWN_AT_CAMPS("wild grown at camps"), WILD_GROWN_TAKEN_AT_CAMPS("wild grown taken at camps");

    companion object {
        private const val PREFIX = "diag:"
        /** The hunting-ledger key of step [what] for prey [s]. */
        @OptIn(RawKey::class) fun key(s: Species, what: HuntStep) = TallyKey.raw("$PREFIX${s.name}:${what.label}")
        /** The same for step [what] of prey [s] that kind [by] made: "STEP by BY". */
        @OptIn(RawKey::class) fun key(s: Species, what: HuntStep, by: Species) = TallyKey.raw("$PREFIX${s.name}:${what.label} by ${by.name}")
        /** The history series of a hunting-ledger [key], or null if it is no hunt step's. */
        fun series(key: TallyKey) = key.text.let { k -> if (k.startsWith(PREFIX)) "hunt diag/" + k.removePrefix(PREFIX).replace(':', '/') else null }
    }
}

/** Adds [n] to the hunt-step count [what] for prey [s] (kept in hundredths, see [HexHistory]). */
internal fun GroupWorld.diag(s: Species, what: HuntStep, n: Float) {
    if (HUNT_DIAG && n > 0f) stats.keep(HuntStep.key(s, what), (n * 100f).roundToInt())
}

/** Adds [n] to the hunt-step count [what] for [s] that kind [by] made. */
internal fun GroupWorld.diag(s: Species, what: HuntStep, by: Species, n: Float) {
    if (HUNT_DIAG && n > 0f) stats.keep(HuntStep.key(s, what, by), (n * 100f).roundToInt())
}
