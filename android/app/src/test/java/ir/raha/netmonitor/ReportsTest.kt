package ir.raha.netmonitor
import org.junit.Assert.*
import org.junit.Test
class ReportsTest {
    private fun day(n:Int,mb:Int=20,pkg:String="app",complete:Boolean=true):DailyReport {
        val app=DailyAppUsage(10101,"sample",mb*1048576L,0,0,0,n*100L+if(complete)99L else 50L,pkg)
        return DailyReport(n*100L,(n+1)*100L,listOf(app),app.capturedAt)
    }
    @Test fun knownSpike(){
        val found=DailyReports.anomalies(day(4,120),listOf(day(3),day(2),day(1)))
        assertEquals(6.0,found.single().multiplier,0.01)
    }
    @Test fun ignorePartialAndRecycledIds(){
        for(other in listOf(day(1,complete=false),day(1,pkg="other"),day(1,pkg=""))){
            assertTrue(DailyReports.anomalies(day(4,120),listOf(day(3),day(2),other)).isEmpty())
        }
    }
    @Test fun ignoreSmall(){ assertTrue(DailyReports.anomalies(day(4,99),listOf(day(3),day(2),day(1))).isEmpty()) }
}
