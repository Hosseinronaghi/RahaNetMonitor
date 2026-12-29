package ir.raha.netmonitor

import android.app.usage.NetworkStats
import android.content.Context
import android.content.SharedPreferences
import android.app.NotificationManager

internal const val TETHER_UID = NetworkStats.Bucket.UID_TETHERING
internal const val REMOVED_UID = NetworkStats.Bucket.UID_REMOVED
internal const val MIB = 1048576L

// Resolve historical labels at read time, including backups from build 20.
internal fun sourceLabel(uid:Int, fallback:String) = when (uid) {
    TETHER_UID -> tr("اشتراک اینترنت", "Tethering")
    REMOVED_UID -> tr("برنامه‌های حذف‌شده", "Removed apps")
    -3 -> tr("گروه حسابداری اندروید UID -3","Android accounting UID -3")
    else -> fallback
}

internal data class Split(val host:Long, val shared:Long?)
internal fun splitTraffic(rows:List<Pair<Int,Long>>): Split {
    val shares = rows.filter { it.first == TETHER_UID }
    return Split(rows.filter { it.first != TETHER_UID }.sumOf { it.second },
        shares.takeIf { it.isNotEmpty() }?.sumOf { it.second })
}

internal fun UsageReport?.split():Split? = this?.takeIf { it.complete }?.let {
    splitTraffic(it.apps.map { a -> a.uid to (a.rx+a.tx) })
}

internal enum class Rule { ALL, BLOCK, EXCEPT }
internal data class ShieldPlan(
    val rule:Rule = Rule.ALL,
    val packages:Set<String> = emptySet(),
    val minutes:Int = 0,
    val budget:Int = 0,
    val autoStart:Boolean = false,
    val autoStop:Boolean = false
) {
    val valid get() = (rule == Rule.ALL || packages.isNotEmpty()) &&
        minutes in 0..1440 && budget in 0..1048576
    fun blocks(pkg:String) = when(rule) {
        Rule.ALL -> true
        Rule.BLOCK -> pkg in packages
        Rule.EXCEPT -> pkg !in packages
    }
    fun save(context:Context) = prefs(context).edit().putString("rule",rule.name)
        .putStringSet("packages",packages.toSet()).putInt("minutes",minutes)
        .putInt("budget",budget).putBoolean("autoStart",autoStart)
        .putBoolean("autoStop",autoStop).apply()
    companion object {
        fun prefs(c:Context):SharedPreferences = c.getSharedPreferences("raha_sharing",Context.MODE_PRIVATE)
        fun read(c:Context) = with(prefs(c)) {
            ShieldPlan(Rule.entries.firstOrNull { it.name == getString("rule","ALL") } ?: Rule.ALL,
                getStringSet("packages",emptySet()).orEmpty().toSet(),
                getInt("minutes",0), getInt("budget",0), getBoolean("autoStart",false),getBoolean("autoStop",false))
        }
    }
}

internal fun budgetLevel(bytes:Long?, limit:Int):Int = when {
    bytes == null || limit <= 0 -> 0
    bytes >= limit*MIB -> 100
    bytes >= limit*MIB*4/5 -> 80
    else -> 0
}

internal object SharingAlerts {
    @Synchronized fun check(c:Context, report:UsageReport, delta:Map<Int,TrafficChange>?) {
        val bytes = report.split()?.shared ?: return
        if (!c.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) return
        val p = ShieldPlan.prefs(c)
        val level = budgetLevel(bytes,p.getInt("budget",0))
        val day = DailyReports.dayStart(report.capturedAt)
        val last = if(p.getLong("alertDay",0)==day) p.getInt("level",0) else 0
        if (level > last) {
            BackgroundMonitor.alert(c,tr("اشتراک اینترنت • $level٪ از سقف روزانه","Tethering • $level% of daily limit"),
                humanBytes(bytes)+tr(" مصرف شده است. وضعیت اشتراک را بررسی کنید."," used. Check sharing settings."),-50)
            p.edit().putInt("level",level).putLong("alertDay",day).apply()
        }
        val change=delta?.get(TETHER_UID) ?: return
        val volume=change.rx+change.tx
        if ((volume>=BackgroundMonitor.thresholdMiB(c)*MIB || Watch.highSend(change.tx,change.rx)) &&
            AlertThrottle.shouldNotify(c,TETHER_UID)) {
            BackgroundMonitor.alert(c,tr("افزایش مصرف اشتراک اینترنت","Tethering spike"),
                tr("از ثبت قبلی  ","Since last reading  ")+humanBytes(volume)+"  ↑ "+humanBytes(change.tx),TETHER_UID)
        }
    }
}
