package ir.raha.netmonitor
import org.junit.Test
import org.junit.Assert.*

class SharingTest {
    @Test fun accountingMatchesAndroid() {
        assertEquals(-5,TETHER_UID)
        assertEquals(-4,REMOVED_UID)
        assertEquals(Split(28L,25L),splitTraffic(listOf(-4 to 9L, -5 to 25L, 10123 to 19L)))
        assertNotEquals(sourceLabel(-5,"old"),sourceLabel(-4,"old"))
        assertNull(splitTraffic(listOf(-4 to 52L)).shared)
        assertNull(UsageReport(emptyList(),emptyList(),100,1,1).split())
    }
    @Test fun guestReadingsRejectOldOrMalformedData() {
        val r=GuestReading(10000,25000,1200)
        assertEquals(r,GuestReading.parse(r.encode(),30000))
        assertNull(GuestReading.parse(r.encode(),90000000))
        assertNull(GuestReading.parse("RN1-90-80-0",100))
        assertNull(GuestReading.parse("RN1-80-90--1",100))
        assertNull(GuestReading.parse("RN1-80-90-999999999999999999",100))
    }
    @Test fun quotaEdges() {
        assertEquals(0,budgetLevel(null,5))
        assertEquals(0,budgetLevel(100*MIB,0))
        assertEquals(0,budgetLevel(80*MIB-1,100))
        assertEquals(80,budgetLevel(80*MIB,100))
        assertEquals(100,budgetLevel(100*MIB,100))
    }
    @Test fun selectiveRulesCannotSilentlyBecomeGlobal() {
        assertFalse(ShieldPlan(Rule.BLOCK).valid)
        assertFalse(ShieldPlan(Rule.EXCEPT).valid)
        assertFalse(ShieldPlan(minutes=-1).valid)
        assertTrue(ShieldPlan().blocks("test"))
        val p=ShieldPlan(Rule.BLOCK,setOf("a"))
        assertTrue(p.blocks("a"))
        assertFalse(p.blocks("b"))
        assertFalse(p.copy(rule=Rule.EXCEPT).blocks("a"))
        assertTrue(p.copy(rule=Rule.EXCEPT).blocks("b"))
    }
    @Test fun anomalyForSystemTetheringOnly(){
        fun day(n:Int,uid:Int,mb:Int)=DailyReport(n*100L,(n+1)*100L,
            listOf(DailyAppUsage(uid,"test",mb*MIB,0,0,0,n*100L+99)),null)
        for(uid in listOf(-4,-5)){
            val signals=DailyReports.anomalies(day(4,uid,200),(1..3).map{day(it,uid,15)})
            assertEquals(uid==TETHER_UID,signals.isNotEmpty())
        }
    }
}
