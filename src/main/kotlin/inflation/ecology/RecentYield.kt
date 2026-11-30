package inflation.ecology

import inflation.world.Date
import kotlin.math.min

/** The weeks a band's yield of late is judged over ([recentYield]): about a month. (A choice: no source sets it.) */
internal const val CAMP_RECENT_WEEKS = 4

/**
 * Band [b]'s foraging yield of late, as it would tell another band: the mean of its last [CAMP_RECENT_WEEKS] weeks'
 * ([Band.weekYield]) before [date]'s week, wherever it camped. NaN if it has none.
 */
internal fun Band.recentYield(date: Date, days: Int): Float {
    val weeks = Date.stepsPerYear(days)
    if (weeks > WEEKS_KEPT) return Float.NaN
    val now = date.year * weeks + min(weeks - 1, date.dayOfYear / days)
    var sum = 0f; var n = 0
    for (j in 1..CAMP_RECENT_WEEKS) {
        val v = weekYield[ringIndex(now - j, weeks)]
        if (!v.isNaN()) { sum += v; n++ }
    }
    return if (n > 0) sum / n else Float.NaN
}

/** Where week [at] (counted from the first week of year 0) lies in a band's ring of weeks ([Band.weekSupply]). */
private fun ringIndex(at: Long, weeks: Int) = ((at / weeks) % SUPPLY_YEARS).toInt() * weeks + (at % weeks).toInt()
