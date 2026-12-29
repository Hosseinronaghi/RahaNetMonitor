package ir.raha.netmonitor

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** User-opt-in periodic sampling; WorkManager execution is inexact and can be delayed. */
object BackgroundMonitor {
    private const val WORK_NAME = "raha_periodic_snapshot"
    private const val CHANNEL = "raha_consumption_alerts"
    private const val PREF = "monitor_settings"
    private const val ENABLED = "periodic_enabled"
    private const val LIMIT = "alert_threshold_mib"
    private const val INTERVAL = "sample_interval_minutes"
    val intervals = listOf(30, 60, 180, 360, 720, 1440)
    fun intervalMinutes(context: Context): Int = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        .getInt(INTERVAL, 60).let { if (it in intervals) it else 60 }
    fun setInterval(context: Context, minutes: Int) {
        require(minutes in intervals) { "Unsupported capture interval" }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt(INTERVAL, minutes).apply()
        if (enabled(context)) configure(context, true)
    }

    fun enabled(context: Context): Boolean = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(ENABLED, false)
    fun thresholdMiB(context: Context): Int = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt(LIMIT, 100)
    fun setThreshold(context: Context, amount: Int) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt(LIMIT, amount.coerceIn(10, 5000)).apply()
    }
    fun configure(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(ENABLED, enabled).apply()
        val manager = WorkManager.getInstance(context)
        if (enabled) {
            val request = PeriodicWorkRequestBuilder<SampleWorker>(intervalMinutes(context).toLong(), TimeUnit.MINUTES)
                .addTag(WORK_NAME).build()
            manager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        } else manager.cancelUniqueWork(WORK_NAME)
    }
    fun alert(context: Context, title: String, message: String, uid: Int) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(NotificationChannel(CHANNEL, tr("هشدارهای مصرف اینترنت", "Usage alerts"), NotificationManager.IMPORTANCE_DEFAULT))
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title).setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true).build()
        manager.notify(uid, notification)
    }
}

class SampleWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!BackgroundMonitor.enabled(applicationContext)) return@withContext Result.success()
        try {
            val stats = Stats(applicationContext)
            if (!stats.hasAccess()) return@withContext Result.failure()
            val report = stats.today()
            runCatching { UsageWidget.refresh(applicationContext,report) }
            // Partial stats are displayable but MUST NOT overwrite complete baselines.
            if (!report.complete) return@withContext Result.success()
            History(applicationContext).use { history ->
                history.reconcile(stats, report.capturedAt)
                val capture = history.capture(report.apps, report.capturedAt)
                SharingAlerts.check(applicationContext,report,capture.changes)
                if (!capture.saved) return@use
                val budget = applicationContext.getSharedPreferences("raha_budget",Context.MODE_PRIVATE).getInt("daily",0)
                if (budget>0 && report.apps.sumOf { it.rx+it.tx } >= budget*1024L*1024L &&
                    AlertThrottle.shouldNotify(applicationContext,Int.MAX_VALUE)) {
                    BackgroundMonitor.alert(applicationContext,tr("سقف مصرف امروز", "Daily usage budget"),tr("مصرف ثبت‌شده به $budget مبی‌بایت رسید.", "You've used $budget MiB today."),Int.MAX_VALUE)
                }
                val changes = capture.changes.orEmpty()
                val threshold = BackgroundMonitor.thresholdMiB(applicationContext).toLong() * 1024 * 1024
                val canNotify = Build.VERSION.SDK_INT < 33 ||
                    applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                if(canNotify) for(app in report.apps) {
                    if(app.uid==TETHER_UID)continue
                    val delta=changes[app.uid]?:continue
                    val upload=Watch.highSend(delta.tx,delta.rx)
                    if(!upload && (delta.rx+delta.tx<threshold || Watch.trusted(applicationContext,app)))continue
                    if(!AlertThrottle.shouldNotify(applicationContext,app.uid,upload))continue
                    val title=if(upload)tr("ارسال نیازمند بررسی","Review upload") else tr("هشدار مصرف اینترنت","Usage alert")
                    val message=app.name+"  ↑ "+humanBytes(delta.tx)+"   ↓ "+humanBytes(delta.rx)+tr(" از ثبت قبلی"," since last reading")
                    BackgroundMonitor.alert(applicationContext,title,message,app.uid)
                }
            }
            Result.success()
        } catch (e:kotlinx.coroutines.CancellationException){throw e}
        catch (_: SecurityException) { Result.failure() }
        catch (_: Exception) { if (runAttemptCount < 2) Result.retry() else Result.failure() }
    }
}

/** Rate-limit automatic alerts per UID; independent of the manual refresh UI. */
internal object AlertThrottle {
    private const val PREF = "raha_alert_cooldown"
    private const val SIX_HOURS_MS = 6L * 60 * 60 * 1000
    fun shouldNotify(context: Context, uid: Int, upload:Boolean=false): Boolean {
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val key = if(upload)"upload_$uid" else "uid_$uid"
        val last = prefs.getLong(key, 0L)
        if (last > 0 && now >= last && now - last < SIX_HOURS_MS) return false
        return prefs.edit().putLong(key, now).commit()
    }
}
