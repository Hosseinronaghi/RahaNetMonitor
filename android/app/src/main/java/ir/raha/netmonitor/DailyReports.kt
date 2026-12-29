package ir.raha.netmonitor

import android.database.sqlite.SQLiteDatabase
import java.util.Calendar
import java.util.Date
import java.text.DateFormat

data class DailyAppUsage(
    val uid: Int, val name: String, val rx: Long, val tx: Long,
    val wifiRx: Long, val mobileRx: Long, val capturedAt: Long,
    val packageIds: String = "", val attribution: String = "UID_ONLY",
    val wifiTx: Long? = null, val mobileTx: Long? = null
) {
    val total: Long get() = rx + tx
}
data class DailyReport(
    val start: Long, val end: Long, val apps: List<DailyAppUsage>,
    val latestCapture: Long?
) {
    val rx: Long get() = apps.sumOf { it.rx }
    val tx: Long get() = apps.sumOf { it.tx }
    val label: String get() = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(start))
}
data class UsageAnomaly(
    val uid: Int, val app: String, val todayBytes: Long, val baselineBytes: Long,
    val multiplier: Double, val upload:Boolean=false
)

/**
 * Read a *single latest* cumulative value for each UID on a local day.
 * Summing snapshots would inflate usage, so we never do so.
 */
object DailyReports {
    fun dayStart(at: Long): Long = Calendar.getInstance().apply {
        timeInMillis = at
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun nextDay(start: Long): Long = Calendar.getInstance().apply {
        timeInMillis = start; add(Calendar.DATE, 1)
    }.timeInMillis

    fun read(db: SQLiteDatabase, day: Long): DailyReport {
        val start = dayStart(day)
        val end = nextDay(start)
        val items = linkedMapOf<Int, DailyAppUsage>()
        db.rawQuery(
            "SELECT ts,uid,label,rx,tx,wifi_rx,mobile_rx,package_ids,attribution,wifi_tx,mobile_tx FROM snapshots WHERE id IN (SELECT id FROM snapshots WHERE ts >= ? AND ts < ? GROUP BY uid HAVING MAX(ts)) ORDER BY ts DESC",
            arrayOf(start.toString(), end.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val uid = c.getInt(1)
                if (!items.containsKey(uid)) items[uid] = DailyAppUsage(
                    uid, sourceLabel(uid,c.getString(2)), c.getLong(3), c.getLong(4),
                    c.getLong(5), c.getLong(6), c.getLong(0), c.getString(7), c.getString(8),
                    if(c.isNull(9)) null else c.getLong(9), if(c.isNull(10)) null else c.getLong(10)
                )
            }
        }
        return DailyReport(start, end, items.values.sortedByDescending { it.total },
            items.values.maxOfOrNull { it.capturedAt })
    }

    fun availableDays(db: SQLiteDatabase, limit: Int = 30): List<Long> {
        val result = linkedSetOf<Long>()
        db.rawQuery("SELECT DISTINCT ts FROM snapshots ORDER BY ts DESC", null).use { c ->
            while (c.moveToNext() && result.size < limit.coerceIn(1, 90)) {
                result.add(dayStart(c.getLong(0)))
            }
        }
        return result.toList()
    }

    /**
     * Signals descriptive anomalies only after at least 3 previous complete calendar days.
     * Not malware detection. Absolute floor prevents alerts about tiny baseline values.
     */
    fun anomalies(today: DailyReport, previous: List<DailyReport>): List<UsageAnomaly> {
        if (previous.size < 3) return emptyList()
        val historic = previous.filter { it.end <= today.start }.take(7)
        val output = mutableListOf<UsageAnomaly>()
        for (a in today.apps) {
            val samples = historic.mapNotNull { day ->
                day.apps.firstOrNull { it.uid == a.uid && it.capturedAt == day.end-1 &&
                    (a.uid == TETHER_UID || (a.packageIds.isNotBlank() && it.packageIds == a.packageIds)) }
            }
            if (samples.size < 3) continue
            fun detect(values:List<Long>,current:Long,upload:Boolean) {
                val ordered=values.sorted()
                val m=ordered.size/2
                val baseline=if(ordered.size%2==0)ordered[m-1]+(ordered[m]-ordered[m-1])/2 else ordered[m]
                val threshold=maxOf(100L*1024*1024, (baseline*2.5).toLong())
                if (baseline>0L && current>=threshold) output.add(UsageAnomaly(a.uid,a.name,current,baseline,current.toDouble()/baseline,upload))
            }
            detect(samples.map { it.total },a.total,false)
            detect(samples.map { it.tx },a.tx,true)
        }
        return output.sortedByDescending { it.multiplier }
    }
}
