package inflation

import kotlin.math.pow

/**
 * The share that befalls over [times] goes of what befalls [share] at one go, each go taking that share of what is
 * left: 1 - (1 - [share])^[times]. A step's share of a per-week or per-tick hazard, a share over several goings or
 * deaths. Neither clamped nor short-cut at one go: a caller that keeps the one-go value to the bit (1 - (1 - p) is not
 * always p in floats) tests for it itself, as [inflation.world.StepClock.share] does. (Review A2, 2026-11-30: one
 * formula where there were inline copies.)
 */
fun compound(share: Float, times: Float): Float = 1f - (1f - share).pow(times)

/** [compound] in doubles. */
fun compound(share: Double, times: Double): Double = 1.0 - (1.0 - share).pow(times)
