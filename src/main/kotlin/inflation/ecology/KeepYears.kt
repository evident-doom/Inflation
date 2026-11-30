package inflation.ecology

import kotlin.math.ln

/**
 * The years band [b] and its heirs can expect to keep the place they have kept for [Band.campWeeks] steps ([perYear] a
 * year), up to a generation ([GENERATION_YEARS]): as long as they have kept it is as likely as not, and the longer kept, the
 * longer still (Gott 1993: kept T years, still there after t more as T / (T + t)), summed over a generation:
 * T ln(1 + G / T). A band half a year at a camp reckons 2 years; 2 years, 5; 10 years, 12.5. (Gott's rule ignores the time
 * scales of what it is applied to, Caves 2000; here the generation bounds it. A split's heirs keep the weeks, so a lineage
 * counts its own.)
 */
internal fun keepYears(b: Band, perYear: Float): Float {
    val kept = (b.campWeeks + 1f) / perYear
    return kept * ln(1f + GENERATION_YEARS / kept)
}
