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

    fun today(onlySharing:Boolean=false): UsageReport = range(System.currentTimeMillis(), onlySharing=onlySharing)
    fun range(at: Long, fullDay: Boolean = false, month:Boolean = false, from:Long? = null, onlySharing:Boolean=false): UsageReport {
        if (!hasAccess()) throw SecurityException(tr("دسترسی به آمار مصرف اینترنت فعال نشده است.", "Usage access is disabled."))
        val start = from ?: Calendar.getInstance().apply {
            timeInMillis = at
            if(month)set(Calendar.DAY_OF_MONTH,1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val end = if (fullDay) DailyReports.nextDay(start) else at
        if (end <= start) throw IllegalStateException(tr("ساعت دستگاه برای محاسبهٔ آمار معتبر نیست.", "Device time is invalid."))

        data class MutableUsage(var wifiRx: Long = 0, var wifiTx: Long = 0,
                                var mobileRx: Long = 0, var mobileTx: Long = 0)
        val usage = mutableMapOf<Int, MutableUsage>()
        val warnings = mutableListOf<String>()
        var succeeded = 0

        for (type in listOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)) {
            val title = if (type == ConnectivityManager.TYPE_WIFI) "Wi-Fi" else tr("دادهٔ موبایل", "Mobile data")
            try {
                // querySummary may return null on some devices. Never treat null as empty traffic.
                val result: NetworkStats = network.querySummary(type, null, start, end)
                    ?: throw IllegalStateException(tr("منبع آمار پاسخ معتبر برنگرداند", "Invalid source response"))
                try {
                    val bucket = NetworkStats.Bucket()
                    while (result.hasNextBucket()) {
                        result.getNextBucket(bucket)
                        if (bucket.uid == -1 || (onlySharing && bucket.uid != TETHER_UID)) continue // aggregate, not a separate consumer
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
                warnings += tr("$title: مجوز خواندن آمار کافی نیست.", "$title • access denied")
            } catch (e: Exception) {
                // Explicitly distinguish absent statistics from genuine zero traffic.
                warnings += tr("$title: خطا در خواندن آمار (${e.javaClass.simpleName}).", "$title • cannot read usage (${e.javaClass.simpleName})")
            }
        }
        if (succeeded == 0) throw IllegalStateException(
            tr("هیچ‌یک از منابع آمار قابل خواندن نیست. ", "No network statistics available. ") + warnings.joinToString(" ")
        )

        val pm = context.packageManager
        val apps = usage.map { (uid, m) ->
            // The UID is always the actual OS accounting identity, even if a name is hidden.
            val packages = if (uid < 0) emptyList() else try { pm.getPackagesForUid(uid)?.toList().orEmpty().distinct().sorted() }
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
                TETHER_UID, REMOVED_UID, -3 -> sourceLabel(uid, "UID $uid")
                0 -> tr("ریشهٔ سیستم / Root (UID 0)", "Root (UID 0)")
                1000 -> tr("سیستم‌عامل اندروید (UID 1000)", "Android OS (UID 1000)")
                1001 -> tr("سرویس تلفن (UID 1001)", "Telephony (UID 1001)")
                1002 -> tr("سرویس بلوتوث (UID 1002)", "Bluetooth (UID 1002)")
                1010 -> tr("سرویس Wi-Fi (UID 1010)", "Wi-Fi (UID 1010)")
                1013 -> tr("سرویس رسانهٔ اندروید (UID 1013)", "Media (UID 1013)")
                1016 -> tr("سرویس VPN سیستم (UID 1016)", "System VPN (UID 1016)")
                else -> null
            }
            val identity = when {
                packages.size > 1 -> names.joinToString(" / ").ifBlank { packages.joinToString(" / ") }
                packages.size == 1 -> names.firstOrNull() ?: packages.first()
                systemUid != null -> systemUid
                uid < 0 -> tr("گروه حسابداری اندروید UID $uid", "Android accounting UID $uid")
                uid < 10000 -> tr("سرویس سیستمی اندروید • UID $uid", "Android service • UID $uid")
                else -> tr("شناسهٔ برنامه یا سرویس • UID $uid", "App or service • UID $uid")
            }
            val confidence = when {
                packages.size > 1 -> tr("شناسهٔ مشترک چند بسته", "Multiple packages")
                packages.size == 1 -> tr("بستهٔ شناسایی‌شده توسط اندروید", "Android package")
                systemUid != null -> tr("شناسهٔ استاندارد سرویس سیستمی", "Known system service")
                else -> tr("فقط شناسهٔ ثبت‌شده توسط سیستم‌عامل", "OS identifier only")
            }
            val detail = when {
                uid == TETHER_UID -> tr("اشتراک اینترنت از طریق وای‌فای، USB یا بلوتوث. اندروید فقط مجموع را گزارش کرده است.", "Android reports tethered traffic across Wi-Fi, USB and Bluetooth together.")
                uid == REMOVED_UID -> tr("مجموع مصرف برنامه‌هایی که حذف شده‌اند.", "Usage of uninstalled apps.")
                packages.size > 1 -> tr("مصرف در سطح UID مشترک ثبت شده و قابل تقسیم قطعی بین این بسته‌ها نیست.", "Traffic belongs to a shared UID. Individual amounts cannot be determined.")
                packages.size == 1 -> tr("بستهٔ ثبت‌شده: ${packages.first()}", "Package   ${packages.first()}")
                else -> tr("Android نام بسته را برای این UID ارائه نکرده است. انتساب به دامنه یا IP مقصد بدون جمع‌آوری جریان شبکه ممکن نیست.", "Android did not provide a package. Destinations require separate network flow data.")
            }
            AppTraffic(uid, identity, m.wifiRx + m.mobileRx, m.wifiTx + m.mobileTx,
                m.wifiRx, m.mobileRx, m.wifiTx, m.mobileTx,
                packages, if (packages.size > 1) "shared_uid" else if (packages.size == 1) "package" else "uid",
                if (systemUid != null) "ANDROID_PRINCIPAL" else if (packages.size > 1) "SHARED_UID" else if (packages.size == 1) "PACKAGE_UID" else "UID_ONLY", detail)
        }.filter { it.rx > 0 || it.tx > 0 }
         .sortedByDescending { it.rx + it.tx }

        return UsageReport(apps, warnings, if (fullDay) end - 1 else end, succeeded, 2 - succeeded)
    }
}
