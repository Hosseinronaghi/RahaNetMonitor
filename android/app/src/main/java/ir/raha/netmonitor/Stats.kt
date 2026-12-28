package ir.raha.netmonitor

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Process
import java.util.Calendar

/** Android system statistics: aggregated per UID, NOT packet capture or live speed. */
data class AppTraffic(
    val uid: Int,
    val name: String,
    val rx: Long,
    val tx: Long,
    val wifiRx: Long,
    val mobileRx: Long,
    val wifiTx: Long = 0,
    val mobileTx: Long = 0,
    val packageIds: List<String> = emptyList(),
    val sourceType: String = "uid",
    val attribution: String = "UID_ONLY",
    val attributionDetail: String = ""

)
data class UsageReport(
    val apps: List<AppTraffic>,
    val warnings: List<String>,
    val capturedAt: Long,
    val successfulSources: Int,
    val failedSources: Int
) {
    val complete: Boolean get() = failedSources == 0 && successfulSources == 2
}

class Stats(private val context: Context) {
    private val namesCache=android.util.LruCache<String,String>(300)
    private val appOps by lazy { context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager }
    private val network by lazy { context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager }

    fun hasAccess(): Boolean = try {
        appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
        ) == AppOpsManager.MODE_ALLOWED
    } catch (_: RuntimeException) { false }

    fun today(): UsageReport = range(System.currentTimeMillis())
    fun range(at: Long, fullDay: Boolean = false): UsageReport {
        if (!hasAccess()) throw SecurityException("دسترسی به آمار مصرف اینترنت فعال نشده است.")
        val start = Calendar.getInstance().apply {
            timeInMillis = at
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val end = if (fullDay) DailyReports.nextDay(start) else at
        if (end <= start) throw IllegalStateException("ساعت دستگاه برای محاسبهٔ آمار معتبر نیست.")

        data class MutableUsage(var wifiRx: Long = 0, var wifiTx: Long = 0,
                                var mobileRx: Long = 0, var mobileTx: Long = 0)
        val usage = mutableMapOf<Int, MutableUsage>()
        val warnings = mutableListOf<String>()
        var succeeded = 0

        for (type in listOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)) {
            val title = if (type == ConnectivityManager.TYPE_WIFI) "Wi-Fi" else "دادهٔ موبایل"
            try {
                // querySummary may return null on some devices. Never treat null as empty traffic.
                val result: NetworkStats = network.querySummary(type, null, start, end)
                    ?: throw IllegalStateException("منبع آمار پاسخ معتبر برنگرداند")
                try {
                    val bucket = NetworkStats.Bucket()
                    while (result.hasNextBucket()) {
                        result.getNextBucket(bucket)
                        if (bucket.uid == -1) continue // aggregate, not a separate consumer
                        val record = usage.getOrPut(bucket.uid) { MutableUsage() }
                        if (type == ConnectivityManager.TYPE_WIFI) {
                            record.wifiRx += bucket.rxBytes.coerceAtLeast(0L)
                            record.wifiTx += bucket.txBytes.coerceAtLeast(0L)
                        } else {
                            record.mobileRx += bucket.rxBytes.coerceAtLeast(0L)
                            record.mobileTx += bucket.txBytes.coerceAtLeast(0L)
                        }
                    }
                    succeeded++
                } finally {
                    result.close()
                }
            } catch (e: SecurityException) {
                warnings += "$title: مجوز خواندن آمار کافی نیست."
            } catch (e: Exception) {
                // Explicitly distinguish absent statistics from genuine zero traffic.
                warnings += "$title: خطا در خواندن آمار (${e.javaClass.simpleName})."
            }
        }
        if (succeeded == 0) throw IllegalStateException(
            "هیچ‌یک از منابع آمار قابل خواندن نیست. " + warnings.joinToString(" ")
        )

        val pm = context.packageManager
        val apps = usage.map { (uid, m) ->
            // The UID is always the actual OS accounting identity, even if a name is hidden.
            val packages = try { pm.getPackagesForUid(uid)?.toList().orEmpty().distinct().sorted() }
                catch (_: Exception) { emptyList() }
            val names = packages.mapNotNull { pkg ->
                try {
                    @Suppress("DEPRECATION")
                    val info = pm.getApplicationInfo(pkg, 0)
                    val key = pkg + ":" + info.sourceDir
                    namesCache.get(key) ?: pm.getApplicationLabel(info).toString().takeIf { it.isNotBlank() }?.also { namesCache.put(key,it) }
                } catch (_: PackageManager.NameNotFoundException) { null }
            }.distinct()
            val systemUid = when (uid) {
                -4 -> "ترافیک اشتراک اینترنت / Tethering (UID -4)"
                -3 -> "برنامه‌های حذف‌شده (UID -3)"
                0 -> "ریشهٔ سیستم / Root (UID 0)"
                1000 -> "سیستم‌عامل اندروید (UID 1000)"
                1001 -> "سرویس تلفن (UID 1001)"
                1002 -> "سرویس بلوتوث (UID 1002)"
                1010 -> "سرویس Wi-Fi (UID 1010)"
                1013 -> "سرویس رسانهٔ اندروید (UID 1013)"
                1016 -> "سرویس VPN سیستم (UID 1016)"
                else -> null
            }
            val identity = when {
                packages.size > 1 -> names.joinToString(" / ").ifBlank { packages.joinToString(" / ") }
                packages.size == 1 -> names.firstOrNull() ?: packages.first()
                systemUid != null -> systemUid
                uid < 0 -> "گروه حسابداری اندروید UID $uid"
                uid < 10000 -> "سرویس سیستمی اندروید • UID $uid"
                else -> "شناسهٔ برنامه یا سرویس • UID $uid"
            }
            val confidence = when {
                packages.size > 1 -> "شناسهٔ مشترک چند بسته"
                packages.size == 1 -> "بستهٔ شناسایی‌شده توسط اندروید"
                systemUid != null -> "شناسهٔ استاندارد سرویس سیستمی"
                else -> "فقط شناسهٔ ثبت‌شده توسط سیستم‌عامل"
            }
            val detail = when {
                packages.size > 1 -> "مصرف در سطح UID مشترک ثبت شده و قابل تقسیم قطعی بین این بسته‌ها نیست."
                packages.size == 1 -> "بستهٔ ثبت‌شده: ${packages.first()}"
                else -> "Android نام بسته را برای این UID ارائه نکرده است. انتساب به دامنه یا IP مقصد بدون جمع‌آوری جریان شبکه ممکن نیست."
            }
            AppTraffic(uid, identity, m.wifiRx + m.mobileRx, m.wifiTx + m.mobileTx,
                m.wifiRx, m.mobileRx, m.wifiTx, m.mobileTx,
                packages, if (packages.size > 1) "shared_uid" else if (packages.size == 1) "package" else "uid",
                if (packages.size > 1) "SHARED_UID" else if (packages.size == 1) "PACKAGE_UID" else "UID_ONLY", detail)
        }.filter { it.rx > 0 || it.tx > 0 }
         .sortedByDescending { it.rx + it.tx }

        return UsageReport(apps, warnings, if (fullDay) end - 1 else end, succeeded, 2 - succeeded)
    }
}
