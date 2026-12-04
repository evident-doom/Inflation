package inflation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiagnosticsTest {
    @Test
    fun `the diagnostics read their keys once, each as its own kind of value`() {
        val keys = mapOf(
            Config.Key.MOVE_TRACE to "true", Config.Key.STATE_HASHES to "3.2-4.11", Config.Key.NAN_WATCH to " 17@5.0",
            Config.Key.DOOM_TRACE to "4, 9,x", Config.Key.FORAGE_WATCH to "12",
        )
        val d = Diagnostics { keys[it] }
        assertTrue(d.moveTrace)
        assertFalse(d.thatchTrace)
        assertFalse(d.audit)
        assertEquals(3L * 12 + 2..4L * 12 + 11, d.stateHashes)
        assertEquals(Diagnostics.NanWatch(17, 60), d.nanWatch)
        assertEquals(setOf(4, 9), d.doomTrace)
        assertEquals(12, d.forageWatch)
    }

    @Test
    fun `off is off whatever the config says`() {
        val d = Diagnostics.OFF
        assertFalse(d.moveTrace || d.thatchTrace || d.huntSteps || d.shrubDiag || d.staleCheck || d.doomList || d.perilTrace || d.audit)
        assertNull(d.stateHashes)
        assertNull(d.nanWatch)
        assertTrue(d.doomTrace.isEmpty())
        assertEquals(-1, d.forageWatch)
    }
}
