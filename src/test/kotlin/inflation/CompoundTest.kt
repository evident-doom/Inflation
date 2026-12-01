package inflation

import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals

/** [compound] gives bit for bit what the inline copies it replaced gave (review A2). */
class CompoundTest {
    @Test
    fun `same bits as the inline copies`() {
        for (p in floatArrayOf(0f, 1e-4f, 0.03f, 0.5f, 0.97f, 1f)) for (n in intArrayOf(0, 1, 2, 6, 10)) {
            assertEquals((1f - (1f - p).pow(n)).toBits(), compound(p, n.toFloat()).toBits())
            assertEquals(1.0 - (1.0 - p.toDouble()).pow(n), compound(p.toDouble(), n.toDouble()))
        }
        assertEquals((1f - (1f - 0.2f).pow(6f / 7f)).toBits(), compound(0.2f, 6f / 7f).toBits())
    }
}
