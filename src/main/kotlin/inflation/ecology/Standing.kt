package inflation.ecology

import kotlin.math.exp
import kotlin.math.max
import kotlin.random.Random

/*
 * A leader's standing (docs/design/leaders-and-rank.md, 8a-8c). A band has no persons in it, so its leader is a quantity of
 * the band ([Band.lead]): the standing of whoever leads it now, won by what the leader does for others. It grows by
 * gifts and help beyond what the band owed ([helpedBy]: credit, not repayment), by feasts at meetings and on big kills,
 * by the work feasts that feed debtors called to build ([settleLabour]), and by raids that carry off a larder. Each act
 * counts as the favours it makes, or would make ([favoursOfGift]), so a fine feast outweighs many small ones by as much as
 * a fine gift does. It fades as renown does ([LEAD_FADE]).
 *
 * Levelling (8b): where the band holds [Tradition.LEVELLING], standing above [LEAD_FLOOR] is cut down each year as far as
 * its people could leave an overbearing leader ([leaveEase]): freely where they have no houses lived in, little food kept
 * back and no fields sown, hardly where they are tied by all three (Boehm 1999; Woodburn 1982: from memory).
 *
 * Inheritance (8c): when the leader dies, the next keeps the share of the standing that the band's wealth is held unevenly
 * ([Band.unevenness]): what a leader's kin hold beyond the others carries their name on. Among foragers who share and keep
 * little that is near nothing, and standing ends with the person; where much is kept and not shared, it passes down and
 * builds up. A leader's grave gets ornaments by its standing, and a child's only where standing has come down two
 * leaders or more: the rich child graves by which the record reads inherited rank ([graveGoodsOf]).
 *
 * Standing in choices (8d): a headman holds his band together only while his standing is [HEADMAN_LEAD] or more, else its
 * elders do ([heldBy]); a leader's call for debtors' labour carries farther the higher it stands ([labourReachKm]); and the
 * people's network reads the band's own leader and the highest of the bands about ([BandInputs.LEAD] and after). It is an
 * input to the ways, not a reward: nothing teaches a band to seek standing for its own sake.
 */

/** What a leader's standing was won by, for the census ([Band.leadWon]). */
enum class LeadFrom(val label: String) {
    GIFTS("gifts and help"), FEASTS("feasts"), WORK_FEASTS("work feasts"), RAIDS("raids"),
}

/** Share of a leader's standing that fades a year, as a band's renown does ([RENOWN_FADE]). An estimate. */
internal const val LEAD_FADE = RENOWN_FADE

/** Standing a leader may hold and not be levelled (respected, not obeyed); and the least that counts as passed down at a death. An estimate. */
internal const val LEAD_FLOOR = 0.25f

/** Share a year of the standing above [LEAD_FLOOR] that levelling takes where leaving costs nothing. An estimate. */
internal const val LEVEL_RATE = 1f

/** Of the ease of leaving, the share left to a band with fields sown ([leaveEase]). An estimate. */
internal const val FIELDS_TIE = 0.5f

/** Standing a headman needs to hold his band together ([heldBy]). An estimate: a year's decent gifts, where nothing levels him. */
internal const val HEADMAN_LEAD = 1f

/** Standing at which a leader's call for labour carries twice as far ([labourReachKm]). An estimate. */
internal const val LEAD_REACH = 2f

/**
 * How [b]'s quarrels are settled now, which sets the size it holds together ([HexGroups.maxSize], [HexGroups.easySize]): by the
 * way it keeps ([Band.disputeWay]), but a band with a headman of less standing than [HEADMAN_LEAD] (a new one after a death, or
 * one whose name has faded) has only its elders to settle them, and parts if it is past what they hold (the Melanesian big
 * man's village, which breaks up when he dies: Sahlins 1963, from memory).
 */
internal fun heldBy(b: Band): DisputeWay =
    if (b.disputeWay == DisputeWay.HEADMAN && b.lead < HEADMAN_LEAD) DisputeWay.ELDERS else b.disputeWay

/** How far, in km of easy going, [b]'s leader can call debtors to work ([callInLabour]): [CONTACT_KM], as much again for each [LEAD_REACH] of standing. */
internal fun labourReachKm(b: Band): Float = CONTACT_KM * (1f + b.lead / LEAD_REACH)

/** A leader's standing [lead] as a network reads it: 0 for none, towards 1. */
internal fun leadSeen(lead: Float): Float = lead / (1f + lead)

/**
 * How cheaply [b]'s people could leave an overbearing leader, 0..1: less the more of its time it lives in its houses
 * ([Band.homeTime], while at home), the more food it keeps back ([kept] days; half as much at [UNEVEN_HALF_DAYS], as it
 * makes [Band.unevenness]), and with fields sown.
 */
internal fun leaveEase(b: Band, kept: Float): Float {
    val housed = if (b.atHome) b.homeTime.coerceIn(0f, 1f) else 0f
    val stored = kept / (kept + UNEVEN_HALF_DAYS)
    val fields = if (b.sownKg > 0f && b.sinceSowed < 1f) FIELDS_TIE else 1f
    return (1f - housed) * (1f - stored) * fields
}

/** [years] of levelling of [b]'s leader, where the band holds [Tradition.LEVELLING]; [kept] is the food it keeps back, in days. */
internal fun levelYear(b: Band, kept: Float, years: Float) {
    if (!b.holds(Tradition.LEVELLING) || b.lead <= LEAD_FLOOR) return
    val x = (b.lead - LEAD_FLOOR) * (1f - exp(-LEVEL_RATE * leaveEase(b, kept) * years))
    b.lead -= x; b.leadLevelled += x
}

/** Band [b]'s leader wins [f] standing by [from]. */
internal fun wonStanding(b: Band, f: Float, from: LeadFrom) {
    if (f <= 0f) return
    b.lead += f; b.leadWon[from.ordinal] += f
}

/** Band [b]'s leader wins standing for [kg] of food set before [guests]: as the favours it would make ([favoursOfGift]). */
internal fun fedStanding(b: Band, guests: HexGroup, kg: Float, from: LeadFrom) {
    if (kg <= 0f) return
    wonStanding(b, favoursOfGift(kg / max(1e-3f, FAVOUR_DAYS * guests.dailyNeedKg)), from)
}

/**
 * [dead] of band [b]'s [adults] grown people died: the leader is among them by its share of them. The next leader keeps the
 * share of its standing the band's wealth is held unevenly ([Band.unevenness]); the rest is lost. Kept at [LEAD_FLOOR] or
 * more, it has passed down ([Band.leadHeirs]). (A draw only where there is standing to lose.)
 */
internal fun leaderMayDie(b: Band, dead: Int, adults: Int, r: Random) {
    if (b.lead <= 0f || dead <= 0 || adults <= 0) return
    if (dead < adults && r.nextFloat() >= dead.toFloat() / adults) return
    val kept = b.lead * b.unevenness.coerceIn(0f, 1f)
    b.leadLost += b.lead - kept; b.leadersDied++
    b.leaderDied = max(b.leaderDied, b.lead)
    if (kept >= LEAD_FLOOR) { b.leadHeirs++; b.leadPassed++ } else b.leadHeirs = 0
    b.lead = kept
}

/** Whose grave it is, for the census ([Band.graves]). */
enum class Grave(val label: String) { LEADER("leaders"), ADULT("other grown"), CHILD("children") }

/** Heirs to standing that came down this many leaders or more are buried as heirs ([graveGoodsOf]). */
internal const val HEIR_GRAVES = 2

/**
 * The ornaments that go into the graves of [b]'s dead this week: [grown] grown and [young] young, each [GRAVE_GOODS] of what the
 * band holds; a leader who died this week ([Band.leaderDied]) as much again for each unit of its standing; and the young only where
 * standing has come down [HEIR_GRAVES] leaders or more, as heirs. Books the graves for the census and clears [Band.leaderDied].
 */
internal fun graveGoodsOf(b: Band, grown: Int, young: Int): Float {
    val each = GRAVE_GOODS * b.ornaments
    val leader = if (b.leaderDied > 0f && grown > 0) 1 else 0
    val leaderGoods = leader * each * (1f + b.leaderDied)
    val adultGoods = (grown - leader) * each
    val childGoods = if (b.leadHeirs >= HEIR_GRAVES) young * each else 0f
    fun book(k: Grave, n: Int, goods: Float) {
        if (n <= 0) return
        b.graves[k.ordinal] += n; b.graveGoodsLaid[k.ordinal] += goods
        if (goods > 0f) b.gravesWithGoods[k.ordinal] += n
    }
    book(Grave.LEADER, leader, leaderGoods); book(Grave.ADULT, grown - leader, adultGoods); book(Grave.CHILD, young, childGoods)
    b.leaderDied = 0f
    return leaderGoods + adultGoods + childGoods
}
