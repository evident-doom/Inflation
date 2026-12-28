package inflation.ecology

import inflation.ecology.trace.*
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import inflation.EnumFloats
import inflation.enumFloats

/**
 * The kinds of work that take a band's time, each by its line in the census of band time ([Tally.bandTime]); and its leisure.
 * [par]: how hard it is, as the energy it takes over the resting rate while it goes on (a physical activity ratio, FAO/WHO/UNU
 * 2004, Human energy requirements, table 5.1: collecting water or wood 4.4; planting, weeding, gathering 4.1; domestic chores
 * by hand 2.3; light leisure 1.4, sitting 1.5). Foraging and hunting are taken as gathering, building and digging as planting
 * and weeding, fetching materials as collecting wood, crafts, skins and the customs' cleaning and nursing as domestic chores;
 * moving camp as gathering, its walking costed apart ([walkCost]), building weirs as fetching wood (the stakes are cut and
 * carried, and driven in the stream). These pairings are estimates.
 */
enum class Activity(val label: String, val par: Float, val where: Workplace) {
    FIREWOOD("firewood", 4.4f, Workplace.OUT), FOOD("food", 4.1f, Workplace.OUT), DRYING("drying", 2.3f, Workplace.CAMP), SKINS("skins", 2.3f, Workplace.CAMP),
    SHELTER("shelter", 4.1f, Workplace.OUT), CUSTOMS("customs", 2.3f, Workplace.CAMP), TRAINING("training", 2.3f, Workplace.CAMP), TOOLS("tools", 2.3f, Workplace.CAMP),
    HOUSES("houses", 4.1f, Workplace.OUT), ORNAMENTS("ornaments", 2.3f, Workplace.CAMP), SOWING("sowing", 4.1f, Workplace.OUT), PALISADE("palisade", 4.1f, Workplace.OUT),
    WEIRS("weirs", 4.4f, Workplace.OUT),
    MATERIALS("materials", 4.4f, Workplace.OUT), CACHING("caching", 4.1f, Workplace.OUT), MOVING("moving", 4.1f, Workplace.OUT), LEISURE("leisure", 1.45f, Workplace.NONE),
    WELLS("wells", 4.4f, Workplace.OUT), TRAPS("pits and snares", 4.4f, Workplace.OUT);

    /**
     * The share of a grown person's daily need ([Species.dailyIntakeKg], taken as a day of foraging's) a day of this saves
     * against a day of foraging, as its day's average over the resting rate: 8 h asleep (1.0), [WORK_HOURS] at [par], the rest
     * about camp (1.45, between light leisure and sitting). A day foraging comes to 1.96 (Hadza adults spend about 1.8-2.3
     * times the resting rate a day, Pontzer et al. 2012); a day at rest to 1.30, saving 0.34; a day of crafts saves 0.23.
     * Below 0 for harder work (fetching wood or materials).
     */
    val restSaves: Float get() = 1f - dayRate(par) / dayRate(FOOD.par)

    companion object {
        /** Hours of a working day. */
        const val WORK_HOURS = 6f
        private fun dayRate(par: Float) = (8f * 1f + WORK_HOURS * par + (24f - 8f - WORK_HOURS) * 1.45f) / 24f
    }
}

/**
 * Where an [Activity] is done: out in the weather ([OUT]: foraging, fetching, building, walking), at camp by the fire or,
 * at home, in the houses ([CAMP]: crafts, drying, the customs), or it is no work ([NONE]). The cold and hunger slow work
 * at each as [Band.paceAt] has it.
 */
enum class Workplace { OUT, CAMP, NONE }

/**
 * A band's time through its week, person-days. At the start of the week each activity asks for the days it wants
 * ([plan]), and when the asks come to more than the week the days are shared out among them ([shareOut]): what is held
 * for an activity is kept from the others till it has had its turn. The chores then take from what is theirs and from
 * what nobody asked for ([leftFor]), in turn, each as far as it goes; what one did not use is free for those after it
 * ([release]). What each took is kept for the census of band time.
 */
class BandTime(left: Float, private val pace: EnumFloats<Activity>? = null) {
    /** Person-days in all, as it began. */
    val total = left
    /** Person-days still unspent, held or not. */
    var left = left
        private set
    private val spent = enumFloats<Activity>()
    private val worked = enumFloats<Activity>()
    private val held = enumFloats<Activity>()
    private val heldAtOne = enumFloats<Activity>()
    /** Of [held], what the [plan] held first: to keep its people warm, the week's needs and its herders. */
    private val heldFirst = enumFloats<Activity>()
    /** What each activity asked for this week, person-days (none before a [plan]). */
    val asked = enumFloats<Activity>()
    /** Of [asked], what it asked first, to keep its people warm (none before a [plan]). */
    val askedFirst = enumFloats<Activity>()
    /** Whether the asks beyond what the week needs came to more than the days left for them (false before a [plan]). */
    var short = false
        private set
    /** Person-days the [plan] held first, for warmth and for the week's needs (its fire, shelters and food). */
    var vital = 0f
        private set

    /** Person-days held for no activity: the week's rest, as planned. */
    val unheld get() = max(0f, left - held.sum())

    /** How much of a person-day spent at [a] is work this week, the rest lost to the cold and hunger ([Band.paceAt]; 1 when not given). */
    fun pace(a: Activity) = pace?.get(a)?.coerceAtLeast(PACE_LEAST) ?: 1f

    /** Person-days lost to the cold and hunger in what was spent so far (see [pace]). */
    var lost = 0f
        private set

    /**
     * Person-days of work [a] may do now: what is held for it, and what is held for no one, at its [pace]. (What each
     * activity asks, plans and spends is days of work; what the week holds and has left is its people's days.)
     */
    fun leftFor(a: Activity) = max(0f, left - held.sum() + held[a]) * pace(a)

    /**
     * Person-days of work [a] may do now when it cannot wait (fresh meat rots within days): [leftFor], and the days held for
     * the chores after it beyond what the [plan] held first for them (warmth, the week's needs, herders), which can wait a week.
     */
    fun leftBeforeLater(a: Activity) = max(0f, left - firstStillHeld(a)) * pace(a)

    /** Of what is still held for the activities other than [a], what the [plan] held first for them (spent or released, no longer). */
    private fun firstStillHeld(a: Activity) = Activity.entries.sumOf { b -> if (b == a) 0.0 else min(held[b], heldFirst[b]).toDouble() }.toFloat()

    /**
     * Takes [personDays] of work for [a], never more than [leftBeforeLater]: from what is held for it, then what is held for no
     * one, then from what is held for the chores after it beyond what was held first for them, each in proportion.
     */
    fun spendBeforeLater(a: Activity, personDays: Float) {
        val days = min(personDays, leftBeforeLater(a)) / pace(a)
        val over = days - max(0f, left - held.sum() + held[a])
        if (over > 0f) {
            val spare = held.sum() - held[a] - firstStillHeld(a)
            if (spare > 0f) { val f = min(1f, over / spare); for (b in Activity.entries) if (b != a) held[b] -= max(0f, held[b] - heldFirst[b]) * f }
        }
        spend(a, days * pace(a))
    }

    /** Takes [personDays] of work for [a]: from what is held for it first. */
    fun spend(a: Activity, personDays: Float) {
        val days = personDays / pace(a)
        spent[a] += days; worked[a] += personDays; left -= days; lost += days - personDays; held[a] = max(0f, held[a] - days)
    }

    /** Counts [personDays] as gone to [a] before this stretch began (the time foraging took, worked out apart). */
    fun took(a: Activity, personDays: Float) { spent[a] += personDays; worked[a] += personDays }

    /** What is still held for [a] after its turn is free for the activities after it. */
    fun release(a: Activity) { held[a] = 0f }

    /** Person-days of other bands' people lent to each activity this week ([lend]). */
    private val lent = enumFloats<Activity>()

    /** Adds [personDays] of other bands' people's days, held for [a] alone ([callInLabour]); what [a] does not use is taken back ([reclaim]). */
    fun lend(a: Activity, personDays: Float) {
        if (personDays <= 0f) return
        left += personDays; held[a] += personDays; lent[a] += personDays
    }

    /** What is still held of the days lent to [a] ([lend]): what other bands' people could still work at it. */
    fun lentLeft(a: Activity) = min(lent[a], held[a])

    /** Takes back what is still held of the days lent to [a] ([lend]), so that they never become this band's rest; returns them. */
    fun reclaim(a: Activity): Float {
        val back = min(lent[a], held[a])
        if (back > 0f) { held[a] -= back; left -= back }
        lent[a] = 0f
        return back
    }

    /** Sets what is left to no less than none. */
    fun noneBelowZero() { left = max(0f, left) }

    /** Days of work done at [a] so far, as [asked] counts them (the time lost to the cold and hunger left out). */
    fun workedOn(a: Activity) = worked[a]

    /** Person-days that went to [a] so far, the time lost to the cold and hunger in it included. */
    fun spentOn(a: Activity) = spent[a]

    /**
     * Holds for each activity its share of the time left (survival first): first what keeps its people [warm] this week
     * (the hearth's firewood and the camp's shelters as far as they avert deaths, [survivalDays]: a cold night without them
     * kills within the week, where a hungry week is bridged by the larder and fat), then what else it [needs] (the week's
     * food and the rest of the hearth's firewood), then what it has [kept] to tend (its herders' days: what it cannot
     * tend it culls), then of the rest its share ([shareOut]) of what else it [asks], weighed by [weights] (1 each by default).
     */
    fun plan(needs0: EnumFloats<Activity>, asks0: EnumFloats<Activity>, weights: EnumFloats<Activity>? = null, warm0: EnumFloats<Activity>? = null,
             kept: EnumFloats<Activity>? = null) {
        for (a in Activity.entries) { asked[a] = needs0[a] + asks0[a] + (warm0?.get(a) ?: 0f) + (kept?.get(a) ?: 0f); askedFirst[a] = warm0?.get(a) ?: 0f }
        // (Days of work asked, as people's days at each activity's pace.)
        val needs = FloatArray(needs0.a.size) { needs0.a[it] / pace(Activity.entries[it]) }
        val asks = FloatArray(asks0.a.size) { asks0.a[it] / pace(Activity.entries[it]) }
        val ones = FloatArray(needs.size) { 1f }
        val warmed = warm0?.let { w -> shareOut(FloatArray(w.a.size) { w.a[it] / pace(Activity.entries[it]) }, ones, max(0f, left)) }
        val fed = shareOut(needs, ones, max(0f, left - (warmed?.sum() ?: 0f)))
        vital = (warmed?.sum() ?: 0f) + fed.sum()
        val tended = kept?.let { k -> shareOut(FloatArray(k.a.size) { k.a[it] / pace(Activity.entries[it]) }, ones, max(0f, left - (warmed?.sum() ?: 0f) - fed.sum())) }
        val first = FloatArray(fed.size) { fed[it] + (warmed?.get(it) ?: 0f) + (tended?.get(it) ?: 0f) }
        short = asks.sum() > max(0f, left - first.sum())
        val then = shareOut(asks, weights?.a ?: ones, max(0f, left - first.sum()))
        if (weights != null) shareOut(asks, ones, max(0f, left - first.sum())).forEachIndexed { i, d -> heldAtOne.a[i] = first[i] + d }
        for (i in held.a.indices) { held.a[i] = first[i] + then[i]; heldFirst.a[i] = first[i]; if (weights == null) heldAtOne.a[i] = held.a[i] }
    }

    /** People's days the [plan] held for [a], and would have held were every weight 1 (for counting the weights' use, [DialUse]). */
    fun heldFor(a: Activity) = held[a]
    fun heldAtOneFor(a: Activity) = heldAtOne[a]
    /** People's days the [plan] held first for [a] (warmth, the week's needs, herders), before the rest of what it asked. */
    fun heldFirstFor(a: Activity) = heldFirst[a]

    /** Adds what went to each of [activities] to [census] (tenths of a day). */
    fun count(census: MutableMap<TallyKey, Int>, vararg activities: Activity) {
        for (a in activities) census.merge(Tally.bandTime(a), (spent[a] * 10f).roundToInt(), Int::plus)
    }

    /** Adds what went to every [Activity] to [t] (tenths of a day). */
    internal fun countEachInto(t: BandTallies) { for (a in Activity.entries) t.time(a, (spent[a] * 10f).roundToInt()) }

    /** Adds [personDays] to the census under [what]. */
    fun count(census: MutableMap<TallyKey, Int>, what: Tally.TimeTotal, personDays: Float) {
        census.merge(Tally.bandTime(what), (personDays * 10f).roundToInt(), Int::plus)
    }

    companion object {
        /** The least pace reckoned with, so that work that cannot go on asks no end of days (a guard against dividing by none). */
        const val PACE_LEAST = 0.01f

        /**
         * The days each activity gets of [total] when they [asks] for them, weighed by [weights]: all it asks while the
         * asks fit; else as if each day went where it is worth most, every activity's next day worth its weight less as
         * much again for each share of its ask it has had (days = ask x (1 - lambda / weight), the same lambda for all, as
         * many days as there are). At equal weights each gets the same share of its ask; the less weighed lose theirs first.
         */
        fun shareOut(asks: FloatArray, weights: FloatArray, total: Float): FloatArray {
            val n = asks.size
            if (asks.sum() <= total) return asks.copyOf()
            fun given(lambda: Float) = FloatArray(n) { i -> if (weights[i] > 0f) max(0f, asks[i] * (1f - lambda / weights[i])) else 0f }
            var lo = 0f; var hi = weights.max()
            repeat(40) { val mid = 0.5f * (lo + hi); if (given(mid).sum() > total) lo = mid else hi = mid }
            return given(hi)
        }
    }
}

