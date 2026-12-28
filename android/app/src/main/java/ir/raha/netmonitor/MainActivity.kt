package ir.raha.netmonitor

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Host lifecycle and operations; visual layout lives in NetUi.kt. */
class MainActivity : ComponentActivity() {
    private val collector by lazy { Stats(applicationContext) }
    private val history by lazy { History(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        var exportDay:Long? = null
        savedStateRegistry.registerSavedStateProvider("raha_export") { Bundle().apply { exportDay?.let { putLong("day",it) } } }
        savedStateRegistry.consumeRestoredStateForKey("raha_export")?.let { if(it.containsKey("day"))exportDay=it.getLong("day") }
        var pendingRestore by mutableStateOf<android.net.Uri?>(null)
        val backup=registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
            if(uri!=null)lifecycleScope.launch {
                try {
                    withContext(Dispatchers.IO){
                        requireNotNull(contentResolver.openOutputStream(uri)).bufferedWriter().use{SnapshotBackup.write(history.readableDatabase,it)}
                    }
                    Toast.makeText(this@MainActivity,"پشتیبان تاریخچه ذخیره شد",Toast.LENGTH_SHORT).show()
                } catch(e:Exception){Toast.makeText(this@MainActivity,"ذخیره ناموفق بود",Toast.LENGTH_LONG).show()}
            }
        }
        val restore=registerForActivityResult(ActivityResultContracts.OpenDocument()){ pendingRestore=it }
        val filePicker = registerForActivityResult(
            ActivityResultContracts.CreateDocument("text/csv")
        ) { uri ->
            if (uri != null) lifecycleScope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { writer ->
                            writer.write("\uFEFF")
                            history.exportCsv(writer, exportDay)
                        } ?: throw java.io.IOException("فایل انتخاب‌شده قابل نوشتن نیست.")
                    }
                    Toast.makeText(this@MainActivity, "گزارش ذخیره شد.", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "خطای خروجی: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                }
            }
        }
        val notificationPermission = registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { /* Denial must not disable traffic sampling. */ }

        setContent {
            val lifecycleOwner = LocalLifecycleOwner.current
            val scope = rememberCoroutineScope()
            val appPrefs = remember { getSharedPreferences("raha_appearance", MODE_PRIVATE) }

            var permission by remember { mutableStateOf(collector.hasAccess()) }
            var loading by remember { mutableStateOf(false) }
            var lastError by remember { mutableStateOf<String?>(null) }
            var currentReport by remember { mutableStateOf<UsageReport?>(null) }
            var recent by remember { mutableStateOf<List<SavedSnapshot>>(emptyList()) }
            var dailyReports by remember { mutableStateOf<List<DailyReport>>(emptyList()) }
            var unusual by remember { mutableStateOf<List<UsageAnomaly>>(emptyList()) }
            var intervalMinutes by remember { mutableIntStateOf(BackgroundMonitor.intervalMinutes(applicationContext)) }
            var snapshotCount by remember { mutableLongStateOf(0L) }
            var changes by remember { mutableStateOf<Map<Int, TrafficChange>?>(null) }
            var monitoring by remember { mutableStateOf(BackgroundMonitor.enabled(applicationContext)) }
            var threshold by remember { mutableIntStateOf(BackgroundMonitor.thresholdMiB(applicationContext)) }
            var themeMode by remember { mutableStateOf(appPrefs.getString("mode", "dark") ?: "dark") }
            var resumeCount by remember { mutableIntStateOf(0) }

            fun refresh() {
                if (loading) return
                permission = collector.hasAccess()
                if (!permission) return
                loading = true // Set synchronously before launching: no overlapping manual taps.
                lastError = null
                scope.launch {
                    try {
                        val value = withContext(Dispatchers.IO) {
                            val report = collector.today()
                            runCatching { UsageWidget.refresh(applicationContext,report) }
                            val saved = if (report.complete) {
                                history.capture(report.apps, report.capturedAt)
                            } else CaptureResult(null, false)
                            history.reconcile(collector,report.capturedAt)
                            val days = history.reportDays().map { history.dailyReport(it) }
                            val anomalies = if(report.complete) days.firstOrNull { it.start == DailyReports.dayStart(report.capturedAt) }?.let { DailyReports.anomalies(it, days) }.orEmpty() else emptyList()
                            Triple(report, saved, Triple(history.snapshotCount(), history.recent(), days to anomalies))
                        }
                        currentReport = value.first
                        changes = value.second.changes
                        snapshotCount = value.third.first
                        recent = value.third.second
                        dailyReports = value.third.third.first
                        unusual = value.third.third.second
                    } catch (e: Exception) {
                        // Clear any stale screen values when an OS permission is revoked mid-fetch.
                        currentReport = null
                        changes = null
                        lastError = e.localizedMessage ?: "دریافت آمار از اندروید ناموفق بود."
                    } finally {
                        loading = false
                    }
                }
            }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) resumeCount += 1
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            LaunchedEffect(resumeCount) {
                val granted = collector.hasAccess()
                permission = granted
                if (granted) refresh()
                else {
                    currentReport = null
                    changes = null
                    if (monitoring) {
                        BackgroundMonitor.configure(applicationContext, false)
                        monitoring = false
                    }
                    try {
                        val saved = withContext(Dispatchers.IO) {
                            Triple(history.snapshotCount(), history.recent(),
                                history.reportDays().map { history.dailyReport(it) } to history.unusualUsage())
                        }
                        snapshotCount = saved.first
                        recent = saved.second
                        dailyReports = saved.third.first
                        unusual = saved.third.second
                    } catch (e: Exception) {
                        lastError = "خواندن تاریخچه ناموفق بود: ${e.localizedMessage}"
                    }
                }
            }

            pendingRestore?.let { uri ->
                androidx.compose.material3.AlertDialog(onDismissRequest={pendingRestore=null},
                    title={androidx.compose.material3.Text("بازیابی تاریخچه؟")},
                    text={androidx.compose.material3.Text("فقط فایل خودتان را انتخاب کنید. ردیف‌های جدید ۳۰ روز اخیر افزوده می‌شوند و اطلاعات موجود باقی می‌مانند.")},
                    confirmButton={androidx.compose.material3.TextButton(onClick={
                        pendingRestore=null
                        lifecycleScope.launch {
                            try {
                                val count=withContext(Dispatchers.IO){
                                    require((contentResolver.openAssetFileDescriptor(uri,"r")?.use{it.length}?:-1L)<=100000000)
                                    requireNotNull(contentResolver.openInputStream(uri)).bufferedReader().use{SnapshotBackup.read(history.writableDatabase,it)}
                                }
                                Toast.makeText(this@MainActivity,"$count ردیف بازیابی شد",Toast.LENGTH_LONG).show()
                                resumeCount++
                            } catch(e:Exception){Toast.makeText(this@MainActivity,"بازیابی انجام نشد. فایل را بررسی کنید.",Toast.LENGTH_LONG).show()}
                        }
                    }){androidx.compose.material3.Text("بازیابی")}},
                    dismissButton={androidx.compose.material3.TextButton(onClick={pendingRestore=null}){androidx.compose.material3.Text("انصراف")}})
            }
            RahaMonitorApp(
                onBackup={backup.launch("raha-history.rnh")},
                onRestore={restore.launch(arrayOf("*/*"))},
                state = MonitorUiState(
                    permission = permission,
                    loading = loading,
                    report = currentReport,
                    error = lastError,
                    changes = changes,
                    history = recent,
                    snapshotCount = snapshotCount,
                    backgroundEnabled = monitoring,
                    thresholdMiB = threshold,
                    themeMode = themeMode,
                    dailyReports = dailyReports,
                    anomalies = unusual,
                    intervalMinutes = intervalMinutes
                ),
                onRefresh = { refresh() },
                onOpenPermission = {
                    try {
                        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(this, "بخش دسترسی به آمار در تنظیمات یافت نشد.", Toast.LENGTH_LONG).show()
                    }
                },
                onExport = { day -> exportDay = day; filePicker.launch(if(day == null) "raha-snapshots.csv" else "raha-daily-$day.csv") },
                onBackground = { enabled ->
                    if (enabled && !permission) {
                        Toast.makeText(this, "برای پایش پس‌زمینه مجوز آمار مصرف لازم است.", Toast.LENGTH_SHORT).show()
                    } else {
                        try {
                            BackgroundMonitor.configure(applicationContext, enabled)
                            monitoring = enabled
                            if (enabled && Build.VERSION.SDK_INT >= 33 &&
                                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        } catch (e: Exception) {
                            Toast.makeText(this, "تغییر وضعیت پایش ناموفق بود: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                        }
                    }
                },
                onThreshold = {
                    threshold = it
                    BackgroundMonitor.setThreshold(applicationContext, threshold)
                },
                onTheme = {
                    themeMode = it
                    appPrefs.edit().putString("mode", it).apply()
                },
                onInterval = { minutes ->
                    try {
                        BackgroundMonitor.setInterval(applicationContext, minutes)
                        intervalMinutes = minutes
                    } catch (e: Exception) {
                        Toast.makeText(this, "ثبت بازهٔ جدید ناموفق بود: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                    }
                }
            )
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        history.close()
    }
}
