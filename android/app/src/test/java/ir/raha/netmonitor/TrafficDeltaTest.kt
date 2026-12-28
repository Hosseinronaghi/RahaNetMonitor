package ir.raha.netmonitor

import org.junit.Assert.*
import org.junit.Test

class TrafficDeltaTest {
    @Test fun calculatesPositiveDeltas() {
        assertEquals(25L to 10L, TrafficDelta.calculate(125L, 30L, 100L, 20L))
    }
    @Test fun returnsZeroForUnchangedCounters() {
        assertEquals(0L to 0L, TrafficDelta.calculate(100L, 20L, 100L, 20L))
    }
    @Test fun rejectsResets() {
        assertNull(TrafficDelta.calculate(10L, 100L, 200L, 50L))
        assertNull(TrafficDelta.calculate(300L, 10L, 200L, 50L))
        assertNull(TrafficDelta.calculate(-1L, 10L, 0L, 0L))
    }
}
