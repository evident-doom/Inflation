package inflation.ecology

import kotlin.math.max
import kotlin.random.Random

/*
 * A leader's standing (docs/design/leaders-and-rank.md, 8a). A band has no persons in it, so its leader is a quantity of
 * the band ([Band.lead]): the standing of whoever leads it now, won by what the leader does for others. It grows by
 * gifts and help beyond what the band owed ([helpedBy]: credit, not repayment), by feasts at meetings and on big kills,
 * by the work feasts that feed debtors called to build ([settleLabour]), and by raids that carry off a larder. Each act
 * counts as the favours it makes, or would make ([favoursOfGift]), so a fine feast outweighs many small ones by as much as
 * a fine gift does. It fades as renown does ([LEAD_FADE]), and when the leader dies it is lost ([leaderMayDie]): standing
 * ends with the person unless something carries it on (8c, inheritance, is not yet built). For now it is read only by
 * the census: nothing chooses by it.
 */

/** What a leader's standing was won by, for the census ([Band.leadWon]). */
enum class LeadFrom(val label: String) {
    GIFTS("gifts and help"), FEASTS("feasts"), WORK_FEASTS("work feasts"), RAIDS("raids"),
}

/** Share of a leader's standing that fades a year, as a band's renown does ([RENOWN_FADE]). An estimate. */
internal const val LEAD_FADE = RENOWN_FADE

/** Share of a leader's standing the next leader keeps when the leader dies: none until inheritance (8c). */
internal const val LEAD_KEPT = 0f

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
 * [dead] of band [b]'s [adults] grown people died: the leader is among them by its share of them. A leader who dies takes its
 * standing with it, all but [LEAD_KEPT]. (A draw only where there is standing to lose.)
 */
internal fun leaderMayDie(b: Band, dead: Int, adults: Int, r: Random) {
    if (b.lead <= 0f || dead <= 0 || adults <= 0) return
    if (dead < adults && r.nextFloat() >= dead.toFloat() / adults) return
    b.leadLost += b.lead * (1f - LEAD_KEPT); b.leadersDied++
    b.lead *= LEAD_KEPT
}
