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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.DecimalFormat
import java.util.Date

private val bg = Color(0xFF101723)
private val surface = Color(0xFF1B2636)
private val highlight = Color(0xFF64DBBB)
private val faded = Color(0xFFADB9C9)
private val caution = Color(0xFFFFCF85)

private fun formatBytes(value: Long): String {
    var n = value.toDouble()
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var index = 0
    while (n >= 1024 && index < units.lastIndex) { n /= 1024; index++ }
    return "${DecimalFormat("0.##").format(n)} ${units[index]}"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val collector = Stats(applicationContext)
        val history = History(applicationContext)

        val filePicker = registerForActivityResult(
            ActivityResultContracts.CreateDocument("text/csv")
        ) { uri ->
            if (uri != null) lifecycleScope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { writer ->
                            writer.write("\uFEFF")
                            history.exportCsv(writer)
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
        ) { /* Rejected notifications must never disable data capture. */ }

        setContent {
            val lifecycleOwner = LocalLifecycleOwner.current
            val scope = rememberCoroutineScope()
            var resumeEpoch by remember { mutableIntStateOf(0) }
            var permission by remember { mutableStateOf(collector.hasAccess()) }
            var monitoring by remember { mutableStateOf(BackgroundMonitor.enabled(applicationContext)) }
            var threshold by remember { mutableIntStateOf(BackgroundMonitor.thresholdMiB(applicationContext)) }
            var loading by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf<String?>(null) }
            var report by remember { mutableStateOf<UsageReport?>(null) }
            var changes by remember { mutableStateOf<Map<Int, TrafficChange>?>(null) }
            var savedCount by remember { mutableLongStateOf(0L) }
            var historyRows by remember { mutableStateOf<List<SavedSnapshot>>(emptyList()) }
            var historyMode by remember { mutableStateOf(false) }
            var query by remember { mutableStateOf("") }
            var sortUploads by remember { mutableStateOf(false) }

            fun refresh() {
                if (loading || !collector.hasAccess()) return
                scope.launch {
                    loading = true
                    error = null
                    try {
                        val output = withContext(Dispatchers.IO) {
                            val collected = collector.today()
                            // A partial sample cannot be used as an alert/history baseline.
                            val stored = if (collected.complete) {
                                history.capture(collected.apps, collected.capturedAt)
                            } else CaptureResult(null, false)
                            Triple(collected, stored, history.snapshotCount() to history.recent())
                        }
                        report = output.first
                        changes = output.second.changes
                        savedCount = output.third.first
                        historyRows = output.third.second
                    } catch (e: Exception) {
                        error = e.localizedMessage ?: "خطا در خواندن آمار دستگاه"
                    } finally { loading = false }
                }
            }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) resumeEpoch++
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            LaunchedEffect(resumeEpoch) {
                permission = collector.hasAccess()
                if (permission) refresh()
                else {
                    // Old data may remain visible as history, but never mislabel it as today.
                    report = null
                    changes = null
                    savedCount = withContext(Dispatchers.IO) { history.snapshotCount() }
                    historyRows = withContext(Dispatchers.IO) { history.recent() }
                }
            }

            val visible = report?.apps.orEmpty()
                .filter { it.name.contains(query, true) || it.uid.toString().contains(query) }
                .let { data -> if (sortUploads) data.sortedByDescending { it.tx } else data.sortedByDescending { it.rx + it.tx } }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(colorScheme = darkColorScheme(primary = highlight, background = bg, surface = surface)) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().background(bg),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("رها | پایش اینترنت", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                                Text("Raha Net Monitor 0.6.2 RC3  •  آمار تجمعی امروز", color = faded, fontSize = 11.sp)
                            }
                        }
                        if (!permission) {
                            item {
                                Column(Modifier.fillMaxWidth().background(surface, RoundedCornerShape(16.dp)).padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("دسترسی به آمار مصرف فعال نیست", color = caution, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                    Text("داشبورد و تاریخچه در دسترس‌اند؛ برای نمایش مصرف برنامه‌ها باید Usage Access فعال شود. این مجوز به محتوای پیام‌ها دسترسی نمی‌دهد.", color = Color.White, fontSize = 13.sp)
                                    Text("در سامسونگ: تنظیمات → برنامه‌ها → دسترسی ویژه → دسترسی به داده‌های استفاده → Raha Net Monitor. اگر گزینه غیرفعال بود، محدودیت‌های امنیتی نصب APK را در اطلاعات همین برنامه بررسی کنید.", color = faded, fontSize = 12.sp)
                                    Button(onClick = {
                                        try { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                                        catch (_: ActivityNotFoundException) {
                                            Toast.makeText(this@MainActivity, "این صفحه در تنظیمات دستگاه پیدا نشد.", Toast.LENGTH_LONG).show()
                                        }
                                    }) { Text("بازکردن تنظیمات دسترسی") }
                                    OutlinedButton(onClick = {
                                        permission = collector.hasAccess()
                                        if (permission) refresh()
                                    }) { Text("بررسی دوبارهٔ مجوز") }
                                }
                            }
                        }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                MetricCard("دانلود امروز", if (report != null) formatBytes(report!!.apps.sumOf { it.rx }) else "—", Modifier.weight(1f))
                                MetricCard("آپلود امروز", if (report != null) formatBytes(report!!.apps.sumOf { it.tx }) else "—", Modifier.weight(1f))
                            }
                        }
                        item {
                            Text("این اعداد تخمینی و مربوط به UIDهای گزارش‌شدهٔ اندروید هستند؛ سرعت زنده یا مصرف صورتحساب اینترنت نیستند.", color = faded, fontSize = 11.sp)
                        }
                        if (report != null && !report!!.complete) {
                            item {
                                Text("هشدار: آمار ناقص است؛ برای جلوگیری از محاسبهٔ اشتباه، این برداشت ذخیره نشده است. " +
                                    report!!.warnings.joinToString(" "), color = caution, fontSize = 12.sp)
                            }
                        }
                        if (error != null) {
                            item { Text("خطای خواندن اطلاعات: $error", color = Color(0xFFFFA5A5), fontSize = 13.sp) }
                        }
                        if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }

                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { refresh() }, enabled = permission && !loading) { Text("بازخوانی آمار") }
                                OutlinedButton(onClick = { historyMode = !historyMode }) {
                                    Text(if (historyMode) "برنامه‌ها" else "تاریخچه")
                                }
                            }
                        }
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("ثبت دوره‌ای در پس‌زمینه", color = Color.White, modifier = Modifier.weight(1f), fontSize = 13.sp)
                                Switch(checked = monitoring, onCheckedChange = { enabled ->
                                    if (enabled && !permission) {
                                        Toast.makeText(this@MainActivity, "ابتدا دسترسی آمار مصرف را فعال کنید.", Toast.LENGTH_SHORT).show()
                                    } else {
                                        monitoring = enabled
                                        BackgroundMonitor.configure(applicationContext, enabled)
                                    }
                                    if (enabled && permission && Build.VERSION.SDK_INT >= 33 &&
                                        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                })
                            }
                        }
                        item {
                            Text("پایش اختیاری با WorkManager است؛ اندروید زمان دقیق اجرای ۱۵ دقیقه‌ای را تضمین نمی‌کند.", color = faded, fontSize = 11.sp)
                        }
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("آستانهٔ هشدار: $threshold MiB", color = Color.White, modifier = Modifier.weight(1f), fontSize = 13.sp)
                                OutlinedButton(onClick = {
                                    threshold = when (threshold) { 100 -> 500; 500 -> 1000; else -> 100 }
                                    BackgroundMonitor.setThreshold(applicationContext, threshold)
                                }) { Text("تغییر") }
                            }
                        }
                        item { Text("برداشت‌های ذخیره‌شده: $savedCount", color = faded, fontSize = 12.sp) }

                        if (historyMode) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text("تاریخچهٔ برداشت‌ها", color = Color.White, fontWeight = FontWeight.SemiBold)
                                    Text("هر ردیف مجموع تجمعی همان روز تا زمان برداشت است؛ ردیف‌ها را با هم جمع نکنید.", color = faded, fontSize = 11.sp)
                                    OutlinedButton(onClick = { filePicker.launch("raha-net-history.csv") }) {
                                        Text("خروجی CSV")
                                    }
                                }
                            }
                            if (historyRows.isEmpty()) item { Text("هنوز تاریخی ذخیره نشده است.", color = faded) }
                            items(historyRows, key = { it.ts }) { item ->
                                Column(Modifier.fillMaxWidth().background(surface, RoundedCornerShape(12.dp)).padding(12.dp)) {
                                    Text(DateFormat.getDateTimeInstance().format(Date(item.ts)), color = Color.White)
                                    Text("دریافت: ${formatBytes(item.totalRx)}  |  ارسال: ${formatBytes(item.totalTx)}  |  ${item.apps} UID",
                                        color = highlight, fontSize = 12.sp)
                                }
                            }
                        } else {
                            item {
                                OutlinedTextField(
                                    value = query, onValueChange = { query = it },
                                    label = { Text("نام برنامه یا UID") }, singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            item {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("مرتب‌سازی بر اساس آپلود", color = Color.White, modifier = Modifier.weight(1f), fontSize = 12.sp)
                                    Switch(checked = sortUploads, onCheckedChange = { sortUploads = it })
                                }
                            }
                            item { Text("برنامه‌ها (${visible.size})", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                            if (visible.isEmpty() && permission && !loading) {
                                item { Text("داده‌ای برای این بازه پیدا نشد؛ ممکن است سیستم هنوز آمار را تجمیع نکرده باشد.", color = caution, fontSize = 12.sp) }
                            }
                            items(visible, key = { it.uid }) { app ->
                                Column(Modifier.fillMaxWidth().background(surface, RoundedCornerShape(12.dp)).padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(app.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text("UID ${app.uid}  •  دریافت ${formatBytes(app.rx)}  •  ارسال ${formatBytes(app.tx)}", color = highlight, fontSize = 12.sp)
                                    Text("Wi-Fi: ↓ ${formatBytes(app.wifiRx)} / ↑ ${formatBytes(app.wifiTx)}", color = faded, fontSize = 11.sp)
                                    Text("دادهٔ موبایل: ↓ ${formatBytes(app.mobileRx)} / ↑ ${formatBytes(app.mobileTx)}", color = faded, fontSize = 11.sp)
                                    changes?.get(app.uid)?.let { difference ->
                                        Text("اختلاف با آخرین برداشت: ↓ ${formatBytes(difference.rx)} / ↑ ${formatBytes(difference.tx)}",
                                            color = caution, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                        item {
                            Text("تمام داده‌ها محلی هستند. نسخهٔ RC3 هنوز نیازمند آزمون عملی روی گوشی و تأیید دقت مصرف است.",
                                color = faded, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricCard(title: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.background(surface, RoundedCornerShape(14.dp)).padding(14.dp)) {
        Text(title, color = faded, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Text(value, color = highlight, fontSize = 19.sp, fontWeight = FontWeight.Bold)
    }
}
