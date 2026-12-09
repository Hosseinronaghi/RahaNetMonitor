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
    val attribution: String = "UID_ONLY"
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
    private val appOps by lazy { context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager }
    private val network by lazy { context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager }

    fun hasAccess(): Boolean = try {
        appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
        ) == AppOpsManager.MODE_ALLOWED
    } catch (_: RuntimeException) { false }

    fun today(): UsageReport {
        if (!hasAccess()) throw SecurityException("دسترسی به آمار مصرف اینترنت فعال نشده است.")
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val end = System.currentTimeMillis()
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
                        if (bucket.uid < 0) continue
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
            val packages = try {
                pm.getPackagesForUid(uid)?.toList().orEmpty().distinct().sorted()
            } catch (_: Exception) { emptyList() }
            val labels = packages.map { pkg ->
                val readable = try {
                    @Suppress("DEPRECATION")
                    val info = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(info).toString().takeIf { it.isNotBlank() }
                } catch (_: Exception) { null }
                readable ?: pkg
            }
            // getNameForUid may return a platform principal such as android.uid.system:1000
            // even when package visibility makes individual packages unavailable.
            val principal = try {
                @Suppress("DEPRECATION")
                pm.getNameForUid(uid)?.takeIf { it.isNotBlank() }
            } catch (_: Exception) { null }
            val shared = packages.size > 1
            val type = when {
                shared -> "shared_uid"
                packages.size == 1 -> "package"
                uid < 10000 -> "android_system_uid"
                else -> "app_uid"
            }
            val attribution = when {
                shared -> "SHARED_UID"
                packages.size == 1 -> "PACKAGE_UID"
                principal != null -> "ANDROID_PRINCIPAL"
                else -> "UID_ONLY"
            }
            val title = when {
                labels.isNotEmpty() -> labels.joinToString(" / ")
                !principal.isNullOrBlank() -> "سرویس اندروید: $principal"
                uid < 10000 -> "شناسهٔ سیستمی اندروید UID $uid"
                else -> "شناسهٔ برنامه UID $uid"
            }
            AppTraffic(
                uid, title, m.wifiRx + m.mobileRx, m.wifiTx + m.mobileTx,
                m.wifiRx, m.mobileRx, m.wifiTx, m.mobileTx,
                packages, type, attribution
            )
        }.filter { it.rx > 0 || it.tx > 0 }
         .sortedByDescending { it.rx + it.tx }

        return UsageReport(apps, warnings, end, succeeded, 2 - succeeded)
    }
}
