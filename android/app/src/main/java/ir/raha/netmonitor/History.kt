package ir.raha.netmonitor

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.Writer
import java.time.Instant
import java.util.Calendar

data class TrafficChange(val rx: Long, val tx: Long)
data class SavedSnapshot(val ts: Long, val totalRx: Long, val totalTx: Long, val apps: Int)
data class CaptureResult(val changes: Map<Int, TrafficChange>?, val saved: Boolean)

/** Keep the original schema and package identity; no destructive migration. */
class History(context: Context) : SQLiteOpenHelper(context, "raha-traffic.db", null, 3) {
    init { setWriteAheadLoggingEnabled(true) }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE snapshots (id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, uid INTEGER NOT NULL, label TEXT NOT NULL, rx INTEGER NOT NULL, tx INTEGER NOT NULL, wifi_rx INTEGER NOT NULL, mobile_rx INTEGER NOT NULL, wifi_tx INTEGER, mobile_tx INTEGER, package_ids TEXT NOT NULL DEFAULT '', source_type TEXT NOT NULL DEFAULT 'uid', attribution TEXT NOT NULL DEFAULT 'UID_ONLY')")
        db.execSQL("CREATE INDEX idx_snapshots_ts_uid ON snapshots(ts,uid)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Non-destructive upgrade.
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE snapshots ADD COLUMN wifi_tx INTEGER")
            db.execSQL("ALTER TABLE snapshots ADD COLUMN mobile_tx INTEGER")
        }
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE snapshots ADD COLUMN package_ids TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE snapshots ADD COLUMN source_type TEXT NOT NULL DEFAULT 'uid'")
            db.execSQL("ALTER TABLE snapshots ADD COLUMN attribution TEXT NOT NULL DEFAULT 'UID_ONLY'")
        }
    }

    /**
     * Compute deltas and persist as ONE transaction. UI and background workers can
     * no longer race between changes() and save().
     * Values are cumulative SINCE MIDNIGHT, not independent per-sample traffic.
     */
    fun capture(apps: List<AppTraffic>, capturedAt: Long = System.currentTimeMillis()): CaptureResult {
        if (apps.isEmpty()) return CaptureResult(null, false)
        val todayStart = Calendar.getInstance().apply {
            timeInMillis = capturedAt
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val db = writableDatabase
        db.beginTransaction()
        try {
            val latest = db.rawQuery("SELECT MAX(ts) FROM snapshots", null).use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L
            }
            val old = mutableMapOf<Int, Pair<Long, Long>>()
            // Only compare samples belonging to the same local calendar day.
            if (latest >= todayStart && latest <= capturedAt + 60_000L) {
                db.rawQuery("SELECT uid,rx,tx FROM snapshots WHERE ts = ?", arrayOf(latest.toString())).use { c ->
                    while (c.moveToNext()) old[c.getInt(0)] = c.getLong(1) to c.getLong(2)
                }
            }
            val changes: Map<Int, TrafficChange>? = if (old.isEmpty()) null else apps.mapNotNull { a ->
                val prev = old[a.uid] ?: return@mapNotNull null
                // A counter reset, timezone change, or modified OS bucket is NOT traffic.
                val diff = TrafficDelta.calculate(a.rx, a.tx, prev.first, prev.second)
                if (diff == null) return@mapNotNull null
                a.uid to TrafficChange(diff.first, diff.second)
            }.toMap()

            val same = old.size == apps.size && apps.all { a ->
                old[a.uid] == (a.rx to a.tx)
            }
            // Avoid excessive disk writes, even if OS data jitters between refreshes.
            if (same || (old.isNotEmpty() && capturedAt >= latest && capturedAt - latest < 60_000L)) {
                db.setTransactionSuccessful()
                return CaptureResult(changes, false)
            }

            if(latest>capturedAt) return CaptureResult(null,false)
            val stamp = maxOf(capturedAt, latest + 1L)
            for (a in apps) {
                db.insertOrThrow("snapshots", null, ContentValues().apply {
                    put("ts", stamp); put("uid", a.uid); put("label", a.name)
                    put("rx", a.rx); put("tx", a.tx)
                    put("wifi_tx", a.wifiTx); put("mobile_tx", a.mobileTx)
                    put("wifi_rx", a.wifiRx); put("mobile_rx", a.mobileRx)
                    put("package_ids", a.packageIds.joinToString(","))
                    put("source_type", a.sourceType); put("attribution", a.attribution)
                })
            }
            db.delete("snapshots", "ts < ?", arrayOf(
                (capturedAt - 30L * 24 * 60 * 60 * 1000).toString()
            ))
            db.setTransactionSuccessful()
            return CaptureResult(changes, true)
        } finally {
            db.endTransaction()
        }
    }

    // Re-query yesterday once, even when 24-hour work ran early. Keep partial samples on error.
    fun reconcile(stats: Stats, now: Long) {
        val end = DailyReports.dayStart(now)
        val db = writableDatabase
        if (db.rawQuery("SELECT 1 FROM snapshots WHERE ts=? LIMIT 1", arrayOf((end-1).toString())).use { it.moveToFirst() }) return
        val full = try { stats.range(end-1, true) } catch (_: Exception) { return }
        if (!full.complete || full.apps.isEmpty()) return
        db.beginTransaction()
        try {
            if (db.rawQuery("SELECT 1 FROM snapshots WHERE ts=? LIMIT 1", arrayOf((end-1).toString())).use { it.moveToFirst() }) return
            for (a in full.apps) db.insertOrThrow("snapshots",null,ContentValues().apply {
                put("ts",end-1); put("uid",a.uid); put("label",a.name)
                put("rx",a.rx); put("tx",a.tx); put("wifi_rx",a.wifiRx); put("wifi_tx",a.wifiTx)
                put("mobile_rx",a.mobileRx); put("mobile_tx",a.mobileTx)
                put("package_ids",a.packageIds.joinToString(",")); put("attribution",a.attribution); put("source_type",a.sourceType)
            })
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /** All reports are based on last cumulative UID row for each local day. */
    fun dailyReport(date: Long): DailyReport = DailyReports.read(readableDatabase, date)

    fun reportDays(): List<Long> = DailyReports.availableDays(readableDatabase)

    fun unusualUsage(reference: Long = System.currentTimeMillis()): List<UsageAnomaly> {
        val todayStart = DailyReports.dayStart(reference)
        val days = reportDays().filter { it < todayStart }.take(7)
        if (days.size < 3) return emptyList()
        return DailyReports.anomalies(
            DailyReports.read(readableDatabase, todayStart),
            days.map { DailyReports.read(readableDatabase, it) }
        )
    }

    fun snapshotCount(): Long =
        readableDatabase.rawQuery("SELECT COUNT(DISTINCT ts) FROM snapshots", null).use { c ->
            if (c.moveToFirst()) c.getLong(0) else 0L
        }

    fun recent(limit: Int = 40): List<SavedSnapshot> {
        val output = mutableListOf<SavedSnapshot>()
        readableDatabase.rawQuery(
            "SELECT ts, SUM(rx), SUM(tx), COUNT(*) FROM snapshots GROUP BY ts ORDER BY ts DESC LIMIT ?",
            arrayOf(limit.coerceIn(1, 100).toString())
        ).use { c ->
            while (c.moveToNext()) output += SavedSnapshot(
                c.getLong(0), c.getLong(1), c.getLong(2), c.getInt(3)
            )
        }
        return output
    }

    /** Stream large CSV reports; sanitize Excel formulas in labels. */
    fun exportCsv(writer: Writer, day: Long? = null) {
        writer.write("timestamp_utc,uid,app,download_bytes,upload_bytes,wifi_download_bytes,mobile_download_bytes,package_ids,attribution,wifi_upload_bytes,mobile_upload_bytes\n")
        val where = if (day == null) "" else " WHERE id IN (SELECT id FROM snapshots WHERE ts>=? AND ts<? GROUP BY uid HAVING MAX(ts))"
        readableDatabase.rawQuery(
            "SELECT ts,uid,label,rx,tx,wifi_rx,mobile_rx,package_ids,attribution,wifi_tx,mobile_tx FROM snapshots" + where + " ORDER BY ts DESC",
            day?.let { arrayOf(it.toString(), DailyReports.nextDay(it).toString()) }
        ).use { c ->
            while (c.moveToNext()) {
                val raw = sourceLabel(c.getInt(1),c.getString(2)).replace("\r", " ").replace("\n", " ")
                val first = raw.trimStart().firstOrNull()
                val dangerous = first != null && first in charArrayOf('=', '+', '-', '@', '\t')
                val safe = if (dangerous) "'" + raw else raw
                val quoted = "\"" + safe.replace("\"", "\"\"") + "\""
                val packages = "\"" + c.getString(7).replace("\"", "\"\"") + "\""
                val level = c.getString(8)
                writer.write("${Instant.ofEpochMilli(c.getLong(0))},${c.getInt(1)},$quoted,${c.getLong(3)},${c.getLong(4)},${c.getLong(5)},${c.getLong(6)},$packages,$level,${c.getString(9).orEmpty()},${c.getString(10).orEmpty()}\n")
            }
        }
    }
}
