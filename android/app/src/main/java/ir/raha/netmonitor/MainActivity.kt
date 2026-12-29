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
    private var openShield by mutableIntStateOf(0)
    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent)
        if(intent.action==OPEN_SHIELD) openShield++
    }
    private val collector by lazy { Stats(applicationContext) }
    private val history by lazy { History(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if(savedInstanceState==null && intent.action==OPEN_SHIELD) openShield++

        var exportDay:Long? = null
        var exportLength=1
        savedStateRegistry.registerSavedStateProvider("raha_export") { Bundle().apply { putInt("length",exportLength); exportDay?.let { putLong("day",it) } } }
        savedStateRegistry.consumeRestoredStateForKey("raha_export")?.let { exportLength=it.getInt("length",1); if(it.containsKey("day"))exportDay=it.getLong("day") }
        var pendingRestore by mutableStateOf<android.net.Uri?>(null)
        val backup=registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
            if(uri!=null)lifecycleScope.launch {
                try {
                    withContext(Dispatchers.IO){
                        requireNotNull(contentResolver.openOutputStream(uri)).bufferedWriter().use{SnapshotBackup.write(history.readableDatabase,it)}
                    }
                    Toast.makeText(this@MainActivity,tr("پشتیبان تاریخچه ذخیره شد", "Usage history backed up"),Toast.LENGTH_SHORT).show()
                } catch(e:Exception){Toast.makeText(this@MainActivity,tr("ذخیره ناموفق بود", "Could not save"),Toast.LENGTH_LONG).show()}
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
                        } ?: throw java.io.IOException(tr("فایل انتخاب‌شده قابل نوشتن نیست.", "Cannot write to the selected file."))
                    }
                    Toast.makeText(this@MainActivity, tr("گزارش ذخیره شد.", "Report saved."), Toast.LENGTH_SHORT).show()
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, tr("خطای خروجی: ${e.localizedMessage}", "Export failed · ${e.localizedMessage}"), Toast.LENGTH_LONG).show()
                }
            }
        }
        fun document(mime: String, pdf:Boolean) =
            registerForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri ->
                val day=exportDay
                val length=exportLength
                if(uri!=null && day!=null) lifecycleScope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            val start=java.util.Calendar.getInstance().apply {
                                timeInMillis=day
                                add(java.util.Calendar.DATE,1-length)
                            }.timeInMillis
                            val reports=history.reportDays().filter { it in start..day }.sorted()
                                .map { history.dailyReport(it) }.filter { it.apps.isNotEmpty() }
                            require(reports.isNotEmpty()) { tr("گزارش در دسترس نیست","Report unavailable") }
                            requireNotNull(contentResolver.openOutputStream(uri)).use { out ->
                                if(pdf) Documents.pdf(applicationContext,reports,out)
                                else Documents.workbook(applicationContext,reports,out)
                            }
                        }
                        Toast.makeText(this@MainActivity,tr("گزارش ذخیره شد","Report saved"),Toast.LENGTH_SHORT).show()
                    } catch(e:kotlinx.coroutines.CancellationException){throw e}
                    catch(e:Exception){Toast.makeText(this@MainActivity,tr("خروجی ناموفق","Export failed")+" • "+e.localizedMessage,Toast.LENGTH_LONG).show()}
                }
            }
        val pdfPicker=document("application/pdf",true)
        val excelPicker=document("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",false)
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
                            SharingAlerts.check(applicationContext,report,saved.changes)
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
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                        // Clear any stale screen values when an OS permission is revoked mid-fetch.
                        currentReport = null
                        changes = null
                        lastError = e.localizedMessage ?: tr("دریافت آمار از اندروید ناموفق بود.", "Could not read the Android counters.")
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
                if(resumeCount==0) return@LaunchedEffect
                lastError=null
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
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                        lastError = tr("خواندن تاریخچه ناموفق بود: ${e.localizedMessage}", "Could not read history · ${e.localizedMessage}")
                    }
                }
            }

            pendingRestore?.let { uri ->
                androidx.compose.material3.AlertDialog(onDismissRequest={pendingRestore=null},
                    title={androidx.compose.material3.Text(tr("بازیابی تاریخچه؟", "Restore usage history?"))},
                    text={androidx.compose.material3.Text(tr("فقط فایل خودتان را انتخاب کنید. ردیف‌های جدید ۳۰ روز اخیر افزوده می‌شوند و اطلاعات موجود باقی می‌مانند.", "Use only your own backup. New entries from the last 30 days will be added without replacing existing entries."))},
                    confirmButton={androidx.compose.material3.TextButton(onClick={
                        pendingRestore=null
                        lifecycleScope.launch {
                            try {
                                val count=withContext(Dispatchers.IO){
                                    require((contentResolver.openAssetFileDescriptor(uri,"r")?.use{it.length}?:-1L)<=100000000)
                                    requireNotNull(contentResolver.openInputStream(uri)).bufferedReader().use{SnapshotBackup.read(history.writableDatabase,it)}
                                }
                                Toast.makeText(this@MainActivity,tr("$count ردیف بازیابی شد", "Restored $count records"),Toast.LENGTH_LONG).show()
                                resumeCount++
                            } catch(e:Exception){Toast.makeText(this@MainActivity,tr("بازیابی انجام نشد. فایل را بررسی کنید.", "Restore failed. Check the file."),Toast.LENGTH_LONG).show()}
                        }
                    }){androidx.compose.material3.Text(tr("بازیابی", "Restore"))}},
                    dismissButton={androidx.compose.material3.TextButton(onClick={pendingRestore=null}){androidx.compose.material3.Text(tr("انصراف", "Cancel"))}})
            }
            RahaMonitorApp(
                openShield=openShield,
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
                        Toast.makeText(this, tr("بخش دسترسی به آمار در تنظیمات یافت نشد.", "Usage access settings are unavailable."), Toast.LENGTH_LONG).show()
                    }
                },
                onDocument = { day,length,pdf ->
                    exportDay=day
                    exportLength=length
                    val date=java.time.Instant.ofEpochMilli(day).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                    val name="Raha-$date-${length}d"
                    if(pdf) pdfPicker.launch("$name.pdf") else excelPicker.launch("$name.xlsx")
                },
                onExport = { day -> exportDay = day; filePicker.launch(if(day == null) "raha-snapshots.csv" else "raha-daily-$day.csv") },
                onBackground = { enabled ->
                    if (enabled && !permission) {
                        Toast.makeText(this, tr("برای پایش پس‌زمینه مجوز آمار مصرف لازم است.", "Usage access is required for background monitoring."), Toast.LENGTH_SHORT).show()
                    } else {
                        try {
                            BackgroundMonitor.configure(applicationContext, enabled)
                            monitoring = enabled
                            if (enabled && Build.VERSION.SDK_INT >= 33 &&
                                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                            Toast.makeText(this, tr("تغییر وضعیت پایش ناموفق بود: ${e.localizedMessage}", "Cannot update monitoring · ${e.localizedMessage}"), Toast.LENGTH_LONG).show()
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
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                        Toast.makeText(this, tr("ثبت بازهٔ جدید ناموفق بود: ${e.localizedMessage}", "Cannot change interval · ${e.localizedMessage}"), Toast.LENGTH_LONG).show()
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
