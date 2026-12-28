package ir.raha.netmonitor
import java.time.Instant
import java.time.ZoneId
import org.junit.Test
import org.junit.Assert.*

class WatchTest {
    private fun time(s:String)=Instant.parse(s).toEpochMilli()
    @Test fun midnightAndPartialIntervals(){
        val zone=ZoneId.of("UTC")
        val now=time("2026-03-28T03:10:00Z")
        assertEquals(time("2026-03-27T22:00:00Z") to now,Watch.window(2,now,zone))
        assertEquals(time("2026-03-28T01:00:00Z") to now,Watch.window(1,now,zone))
    }
    @Test fun daylightSaving(){
        val (start,end)=Watch.window(0,time("2026-03-08T18:00:00Z"),ZoneId.of("America/New_York"))
        assertEquals(5*3600000L,end-start)
    }
    @Test fun boundaries(){
        assertTrue(Watch.highSend(25L*1048576,0))
        assertFalse(Watch.highSend(25L*1048576-1,0))
        assertFalse(Watch.highSend(40L*1048576,14L*1048576))
    }
}
