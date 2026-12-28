package ir.raha.netmonitor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.text.DecimalFormat
import java.util.Calendar
import java.util.Date

private val rahaFont = FontFamily(Font(R.font.vazirmatn_regular), Font(R.font.vazirmatn_bold,FontWeight.Bold))
private val typography = Typography().let { t -> t.copy(
    displayLarge=t.displayLarge.copy(fontFamily=rahaFont),displayMedium=t.displayMedium.copy(fontFamily=rahaFont),displaySmall=t.displaySmall.copy(fontFamily=rahaFont),
    headlineLarge=t.headlineLarge.copy(fontFamily=rahaFont),headlineMedium=t.headlineMedium.copy(fontFamily=rahaFont),headlineSmall=t.headlineSmall.copy(fontFamily=rahaFont),
    titleLarge=t.titleLarge.copy(fontFamily=rahaFont),titleMedium=t.titleMedium.copy(fontFamily=rahaFont),titleSmall=t.titleSmall.copy(fontFamily=rahaFont),
    bodyLarge=t.bodyLarge.copy(fontFamily=rahaFont),bodyMedium=t.bodyMedium.copy(fontFamily=rahaFont),bodySmall=t.bodySmall.copy(fontFamily=rahaFont),
    labelLarge=t.labelLarge.copy(fontFamily=rahaFont),labelMedium=t.labelMedium.copy(fontFamily=rahaFont),labelSmall=t.labelSmall.copy(fontFamily=rahaFont)
) }
private fun String.fa() = map { if (it in '0'..'9') '۰' + (it-'0') else it }.joinToString("")
private val aqua = Color(0xFF35CEAE)
private val sky = Color(0xFF72A7F8)
private val darkBase = Color(0xFF0D1522)
private val darkCard = Color(0xFF182538)
private val lightBase = Color(0xFFF4F7FA)
private val lightCard = Color.White

data class MonitorUiState(
    val permission: Boolean = false,
    val loading: Boolean = false,
    val report: UsageReport? = null,
    val error: String? = null,
    val changes: Map<Int, TrafficChange>? = null,
    val history: List<SavedSnapshot> = emptyList(),
    val snapshotCount: Long = 0L,
    val backgroundEnabled: Boolean = false,
    val thresholdMiB: Int = 100,
    val themeMode: String = "dark",
    val dailyReports: List<DailyReport> = emptyList(),
    val anomalies: List<UsageAnomaly> = emptyList(),
    val intervalMinutes: Int = 60
)

private enum class Section(val label: String) {
    Overview("خانه"), Apps("برنامه‌ها"), Alerts("امنیت"), History("گزارش"), Settings("تنظیمات")
}

internal fun humanBytes(value: Long): String {
    var amount = value.toDouble().coerceAtLeast(0.0)
    val suffixes = arrayOf("بایت","کیبی‌بایت","مبی‌بایت","گیبی‌بایت","تبی‌بایت")
    var index = 0
    while (amount >= 1024 && index < suffixes.lastIndex) { amount /= 1024; index++ }
    return "${DecimalFormat("0.#").format(amount)} ${suffixes[index]}".fa()
}

@Composable
internal fun SurfacePanel(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(modifier = modifier, shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun Intro(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun TinyBadge(value: String, urgent: Boolean = false) {
    val tint = if (urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Surface(shape = RoundedCornerShape(9.dp), color = tint.copy(alpha = 0.12f)) {
        Text(value, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp), color = tint,
            style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun OverviewMetric(
    label: String, amount: String, downward: Boolean, modifier: Modifier = Modifier
) {
    SurfacePanel(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Icon(if (downward) Icons.Outlined.SouthWest else Icons.Outlined.NorthEast, null,
                tint = if (downward) aqua else sky, modifier = Modifier.size(19.dp))
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium)
        }
        Text(amount, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("حجم تجمعی امروز", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AccessPanel(onPermission: () -> Unit, compact: Boolean = false) {
    SurfacePanel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.Shield, null, tint = MaterialTheme.colorScheme.primary)
            Text("دسترسی به آمار مصرف فعال نیست", fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TinyBadge("اقدام لازم", urgent = true)
        }
        Text(
            "خانه، تنظیمات و تاریخچه بدون مجوز هم قابل مشاهده‌اند. برای نمایش حجم مصرف برنامه‌ها، دسترسی ویژهٔ Usage Access را فعال کن.",
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall
        )
        if (!compact) {
            Text("سامسونگ: تنظیمات → برنامه‌ها → دسترسی ویژه → دسترسی به داده‌های استفاده → Raha Net Monitor",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Button(onClick = onPermission, modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)) {
            Icon(Icons.Outlined.OpenInNew, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("بازکردن تنظیمات دسترسی")
        }
    }
}

@Composable
private fun Notice(message: String, danger: Boolean = false) {
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(shape = RoundedCornerShape(16.dp),
        color = if (danger) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.fillMaxWidth().padding(13.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Info, null, tint = color, modifier = Modifier.size(18.dp))
            Text(message, color = color, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun SectionCaption(title: String, hint: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun UsageTrend(history: List<SavedSnapshot>) {
    val startToday = remember(history) {
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
    val today = remember(history, startToday) {
        history.filter { it.ts >= startToday }.sortedBy { it.ts }.takeLast(40)
    }
    SurfacePanel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("روند مصرف", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            TinyBadge("امروز")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Legend(aqua, "دانلود")
            Legend(sky, "آپلود")
        }
        if (today.size < 2) {
            Box(Modifier.fillMaxWidth().height(130.dp), contentAlignment = Alignment.Center) {
                Text("پس از ثبت حداقل دو برداشت، نمودار نمایش داده می‌شود.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall)
            }
        } else {
            val max = (today.maxOf { maxOf(it.totalRx, it.totalTx) }).coerceAtLeast(1L).toFloat()
            Canvas(Modifier.fillMaxWidth().height(138.dp)) {
                val space = size.width / (today.last().ts - today.first().ts).coerceAtLeast(1L)
                fun pathOf(values: List<Long>): Path {
                    val path = Path()
                    values.forEachIndexed { index, v ->
                        val p = Offset(space * (today[index].ts - today.first().ts), size.height * (1f - (v.toFloat() / max).coerceIn(0f, 1f)))
                        if (index == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                    }
                    return path
                }
                drawLine(Color.Gray.copy(alpha = 0.24f), Offset(0f, size.height * .5f),
                    Offset(size.width, size.height * .5f), strokeWidth = 1.dp.toPx())
                drawLine(Color.Gray.copy(alpha = 0.24f), Offset(0f, size.height - 1f),
                    Offset(size.width, size.height - 1f), strokeWidth = 1.dp.toPx())
                drawPath(pathOf(today.map { it.totalRx }), aqua, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                drawPath(pathOf(today.map { it.totalTx }), sky, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        Text("نمودار برداشت‌های تجمعی است؛ سرعت لحظه‌ای یا ترافیک تک‌اتصال را نشان نمی‌دهد.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(8.dp)).background(color))
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun AppUsageRow(app: AppTraffic, largest: Long, onClick: () -> Unit, showBar: Boolean = true) {
    val total = app.rx + app.tx
    Surface(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(17.dp)
    ) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(color = MaterialTheme.colorScheme.primary.copy(alpha = .12f),
                    shape = RoundedCornerShape(13.dp), modifier = Modifier.size(39.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Apps, null, tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(21.dp))
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(app.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("UID ${app.uid}" + if (app.packageIds.isNotEmpty()) " · ${app.packageIds.joinToString(", ")}" else " · شناسهٔ سیستم",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(humanBytes(total), style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold)
            }
            if (showBar) {
                val fraction = (total.toDouble() / largest.coerceAtLeast(1L).toDouble()).coerceIn(0.0, 1.0).toFloat()
                Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp)))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(15.dp)) {
                Text("↓ ${humanBytes(app.rx)}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                Text("↑ ${humanBytes(app.tx)}", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun OverviewScreen(
    state: MonitorUiState, onPermission: () -> Unit, onRefresh: () -> Unit,
    openApp: (AppTraffic) -> Unit, pad: PaddingValues, security: () -> Unit
) {
    val apps = state.report?.apps.orEmpty()
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(pad).testTag("screen_overview"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp)
    ) {
        item {
            val report = state.report
            val rx = apps.sumOf { it.rx }
            val tx = apps.sumOf { it.tx }
            val total = rx + tx
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF123453),Color(0xFF09575D))))
                .padding(20.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(if (report?.complete == false) "مجموع امروز • دادهٔ ناقص" else "مصرف امروز", color=Color.White)
                Text(if(report!=null) humanBytes(total) else "—",style=MaterialTheme.typography.headlineMedium,
                    fontWeight=FontWeight.Bold,color=Color.White)
                if (report!=null) {
                    val ratio = rx.toFloat()/total.coerceAtLeast(1)
                    if(total>0) Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(8.dp)).background(sky)) {
                        Box(Modifier.fillMaxWidth(ratio.coerceIn(0f,1f)).fillMaxHeight().background(aqua))
                    }
                    Text("تا " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(report.capturedAt)).fa() +
                        "   •   " + apps.size.toString().fa() + " منبع", color=Color(0xFFD2EFF4))
                }
            }
        }
        if (!state.permission) item { AccessPanel(onPermission) }
        if (state.error != null) item { Notice(state.error, true) }
        if (state.report != null && !state.report.complete) item {
            Notice("آمار ناقص است و این برداشت برای محاسبهٔ تغییرات ذخیره نشده. " +
                state.report.warnings.joinToString(" "), true)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OverviewMetric("دانلود", state.report?.let { humanBytes(it.apps.sumOf { a -> a.rx }) } ?: "—",
                    true, Modifier.weight(1f))
                OverviewMetric("آپلود", state.report?.let { humanBytes(it.apps.sumOf { a -> a.tx }) } ?: "—",
                    false, Modifier.weight(1f))
            }
        }
        if(state.anomalies.isNotEmpty()) item {
            FilledTonalButton(onClick=security,modifier=Modifier.fillMaxWidth()) {
                Text("${state.anomalies.size} افزایش مصرف برای بررسی".fa())
            }
        }
        item { BudgetPanel(state) }
        item { UsageTrend(state.history) }
        item { SectionCaption("بیشترین مصرف‌کننده‌ها", "بر اساس آمار UIDهای گزارش‌شده توسط اندروید") }
        if (apps.isEmpty()) {
            item {
                SurfacePanel {
                    Text(if (state.permission) "هنوز اطلاعاتی برای نمایش در دسترس نیست." else "پس از فعال‌شدن مجوز، فهرست برنامه‌ها اینجا دیده می‌شود.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = onRefresh, enabled = state.permission && !state.loading) {
                        Text("بازخوانی آمار")
                    }
                }
            }
        } else {
            items(apps.take(5), key = { it.uid }) { app ->
                AppUsageRow(app, apps.firstOrNull()?.let { it.rx + it.tx } ?: 1L, { openApp(app) })
            }
        }
        item { Notice("مصرف امروز براساس آمار تجمیع‌شدهٔ سیستم‌عامل است. این نسخه هنوز مقصد IP، مصرف تک‌ارتباط و سرعت لحظه‌ای هر برنامه را ثبت نمی‌کند.") }
    }
}

@Composable
private fun AppsScreen(state: MonitorUiState, openApp: (AppTraffic) -> Unit, pad: PaddingValues) {
    var query by rememberSaveable { mutableStateOf("") }
    var network by rememberSaveable { mutableIntStateOf(0) }
    var order by rememberSaveable { mutableStateOf("total") }
    val apps = remember(network,query, order, state.report) {
        val filtered = state.report?.apps.orEmpty().filter {
            it.name.contains(query, true) || it.packageIds.any { id -> id.contains(query,true) } || it.uid.toString().contains(query)
        }.map { app -> when(network) {
            1->app.copy(rx=app.wifiRx,tx=app.wifiTx)
            2->app.copy(rx=app.mobileRx,tx=app.mobileTx)
            else->app
        } }.filter { it.rx + it.tx > 0 }
        when (order) {
            "rx" -> filtered.sortedByDescending { it.rx }
            "tx" -> filtered.sortedByDescending { it.tx }
            else -> filtered.sortedByDescending { it.rx + it.tx }
        }
    }
    val maximum = apps.maxOfOrNull { it.rx + it.tx } ?: 1L
    LazyColumn(modifier = Modifier.fillMaxSize().padding(pad).testTag("screen_apps"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Intro("برنامه‌ها", "${apps.size} ردیف مصرف ثبت‌شده") }
        item {
            OutlinedTextField(value = query, onValueChange = { query = it },
                label = { Text("نام، بسته یا UID") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                singleLine = true, shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth())
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf("کل شبکه‌ها","وای‌فای","موبایل").forEachIndexed { n,title ->
                    FilterChip(selected=network==n,onClick={network=n},label={Text(title)})
                }
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf("total" to "مجموع", "rx" to "دانلود", "tx" to "آپلود").forEach { (key, label) ->
                    FilterChip(selected = order == key, onClick = { order = key },
                        label = { Text(label) }, shape = RoundedCornerShape(12.dp))
                }
            }
        }
        if (apps.isEmpty()) item {
            SurfacePanel {
                Text(if (!state.permission) "برای دیدن مصرف برنامه‌ها، مجوز آمار مصرف را در صفحهٔ خانه فعال کن."
                     else "برنامه‌ای با این مشخصات پیدا نشد.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(apps, key = { it.uid }) { app -> AppUsageRow(app, maximum, { openApp(state.report?.apps?.firstOrNull { it.uid==app.uid } ?: app) }) }
        item { Text("یک UID ممکن است متعلق به چند برنامه یا سرویس باشد.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun HistoryScreen(state: MonitorUiState, onExport: (Long?) -> Unit, pad: PaddingValues) {
    var selectedDay by rememberSaveable { mutableLongStateOf(0L) }
    val selected = state.dailyReports.firstOrNull { it.start == selectedDay }
        ?: state.dailyReports.firstOrNull()
    LazyColumn(modifier = Modifier.fillMaxSize().padding(pad).testTag("screen_history"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Intro("تاریخچه", "برداشت‌های ذخیره‌شده روی همین دستگاه") }
        item {
            SurfacePanel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${state.snapshotCount} برداشت", style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold)
                        Text("نگهداری داده‌ها تا ۳۰ روز", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FilledTonalButton(onClick = { onExport(null) }) {
                        Icon(Icons.Outlined.FileDownload, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("CSV خام")
                    }
                }
            }
        }
        item { ReportRange(state.dailyReports,selected) }
        item { SectionCaption("مصرف روزانه به تفکیک برنامه", "روز را انتخاب کن؛ هر UID فقط یک‌بار و با آخرین برداشت معتبر همان روز حساب می‌شود.") }
        item {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.dailyReports.forEach { report ->
                    FilterChip(selected = selected?.start == report.start,
                        onClick = { selectedDay = report.start },
                        label = { Text(report.label) })
                }
            }
        }
        if (selected != null) {
            item {
                SurfacePanel {
                    TextButton(onClick = { onExport(selected.start) }) { Text("خروجی CSV این روز") }
                    Text(if(selected.latestCapture == selected.end - 1) "بازخوانی کل روز" else "تا آخرین ثبت معتبر")
                    Text(selected.label, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold)
                    Text("دریافت: ${humanBytes(selected.rx)}   |   ارسال: ${humanBytes(selected.tx)}",
                        style = MaterialTheme.typography.bodyMedium)
                    Text("آخرین ثبت: " + (selected.latestCapture?.let {
                        DateFormat.getDateTimeInstance().format(Date(it))
                    } ?: "نامشخص"), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(selected.apps, key = { it.uid }) { entry ->
                SurfacePanel {
                    Text(entry.name, fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodyMedium)
                    if (entry.packageIds.isNotBlank()) {
                        Text("شناسهٔ بسته: ${entry.packageIds}", color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall)
                    }
                    Text("منبع: ${when(entry.attribution) { "PACKAGE_UID" -> "بستهٔ برنامه" ; "SHARED_UID" -> "شناسهٔ مشترک"; else -> "شناسهٔ سیستم" }}", color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall)
                    Text("UID ${entry.uid}   ↓ ${humanBytes(entry.rx)}    ↑ ${humanBytes(entry.tx)}",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall)
                    Text("وای‌فای ↓ ${humanBytes(entry.wifiRx)}   ↑ ${entry.wifiTx?.let(::humanBytes) ?: "ثبت نشده"}")
                    Text("موبایل ↓ ${humanBytes(entry.mobileRx)}    ↑ ${entry.mobileTx?.let(::humanBytes) ?: "ثبت نشده"}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        } else {
            item { Notice("هنوز برداشت روزانه‌ای ثبت نشده. ثبت دوره‌ای را فعال کن یا از خانه آمار را به‌روزرسانی کن.") }
        }
        item { SectionCaption("برداشت‌های خام", "این فهرست برای بررسی زمان برداشت‌هاست، نه جمع‌زدن مقدار آن‌ها.") }
        item { Notice("هر ردیف، مجموع تجمعی روز تا لحظهٔ ثبت است. برای محاسبهٔ مصرف، این برداشت‌ها را با هم جمع نکن.") }
        if (state.history.isEmpty()) item { SurfacePanel {
            Text("هنوز برداشت معتبری ثبت نشده است.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
        items(state.history, key = { it.ts }) { snapshot ->
            SurfacePanel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Schedule, null, tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                        .format(Date(snapshot.ts)), modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    TinyBadge("${snapshot.apps} UID")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("↓ ${humanBytes(snapshot.totalRx)}", color = aqua,
                        style = MaterialTheme.typography.bodySmall)
                    Text("↑ ${humanBytes(snapshot.totalTx)}", color = sky,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun AlertsScreen(state: MonitorUiState, pad: PaddingValues, details:(AppTraffic)->Unit) {
    val context=LocalContext.current
    val review=remember { context.getSharedPreferences("security_review",android.content.Context.MODE_PRIVATE) }
    val stamp=DailyReports.dayStart(state.report?.capturedAt?:System.currentTimeMillis())
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(pad).testTag("screen_alerts"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Intro("مرکز امنیت", "وضعیت محافظت و تغییر الگوی مصرف") }
        item { DeviceProtection() }
        item { SectionCaption("تغییر الگوی مصرف") }
        item { Notice("این هشدار آماری است، نه تشخیص بدافزار. برای تشخیص افزایش غیرمعمول باید حداقل سه روز دادهٔ قبلی برای همان UID وجود داشته باشد. مقدار روز جاری ممکن است هنوز کامل نشده باشد.") }
        if (state.anomalies.isEmpty()) {
            item {
                SurfacePanel {
                    val complete=state.dailyReports.count{it.start<stamp && it.latestCapture==it.end-1}
                    Text(when {
                        state.report?.complete!=true -> "آمار کامل امروز در دسترس نیست."
                        complete<3 -> "در حال یادگیری • $complete از ۳ روز کامل لازم ثبت شده است."
                        else -> "در منابع دارای سابقهٔ معتبر جهشی یافت نشد."
                    },
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        items(state.anomalies, key = { "${it.uid}_${it.upload}" }) { event ->
            SurfacePanel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.WarningAmber, null,
                        tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(23.dp))
                    Spacer(Modifier.width(9.dp))
                    Text(event.app, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    TinyBadge("${DecimalFormat("0.0").format(event.multiplier)}×", urgent = true)
                }
                val app=state.report?.apps?.firstOrNull { it.uid==event.uid }
                Text(if(event.upload)"افزایش ارسال" else "افزایش کل مصرف",fontWeight=FontWeight.Bold)
                Text("مقدار امروز: ${humanBytes(event.todayBytes)}",
                    style = MaterialTheme.typography.bodyMedium)
                Text("میانهٔ روزهای کامل: ${humanBytes(event.baselineBytes)}",style=MaterialTheme.typography.bodySmall)
                Text(if(event.upload)"زمان همگام‌سازی و ارسال فایل را بررسی کنید." else "به‌روزرسانی و دریافت فایل‌های بزرگ را بررسی کنید.")
                val id="review_${event.uid}_${event.upload}"
                var reviewed by remember(stamp,id){mutableStateOf(review.getLong(id,0L)==stamp)}
                if(app!=null) TextButton(onClick={details(app)}) { Text("مصرف و مجوزهای برنامه") }
                TextButton(onClick={reviewed=!reviewed;review.edit().putLong(id,if(reviewed)stamp else 0L).apply()}) {
                    Text(if(reviewed)"بررسی شد ✓  •  بازگرداندن" else "علامت‌گذاری به‌عنوان بررسی‌شده")
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    onBackup:()->Unit,onRestore:()->Unit,
    state: MonitorUiState, onPermission: () -> Unit,
    onBackground: (Boolean) -> Unit, onThreshold: (Int) -> Unit,
    onTheme: (String) -> Unit, onInterval: (Int) -> Unit, pad: PaddingValues
) {
    LazyColumn(modifier = Modifier.fillMaxSize().padding(pad).testTag("screen_settings"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Intro("تنظیمات", "دسترسی‌ها، پایش و ظاهر برنامه") }
        if (!state.permission) item { AccessPanel(onPermission, compact = true) }
        item { SurfacePanel{
            SectionCaption("پشتیبان تاریخچه","فایل محلی حاوی نام و مصرف برنامه‌هاست. در جای امن نگه دارید.")
            TextButton(onClick=onBackup){Text("ذخیرهٔ پشتیبان")}
            TextButton(onClick=onRestore){Text("بازیابی بدون جایگزینی")}
        } }
        if (state.permission) item { SurfacePanel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.VerifiedUser, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(9.dp))
                Text("دسترسی آمار مصرف فعال است", modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall)
                TinyBadge("فعال")
            }
            Text("برای تغییر یا لغو دسترسی می‌توانی تنظیمات اندروید را باز کنی.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onPermission) { Text("مدیریت مجوزها") }
        } }
        item {
            SurfacePanel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("پایش پس‌زمینه", style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                        Text("برداشت اختیاری با WorkManager؛ نه ثبت زنده و ثانیه‌ای",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = state.backgroundEnabled,
                        enabled = state.permission, onCheckedChange = onBackground)
                }
                Text("اندروید می‌تواند اجرای دوره‌ای را در حالت خواب یا صرفه‌جویی انرژی به تأخیر بیندازد.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            SurfacePanel {
                SectionCaption("فاصلهٔ به‌روزرسانی گزارش", "زمان انتخابی درخواست اجرای دوره‌ای است؛ سیستم ممکن است آن را به تأخیر بیندازد.")
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        listOf(30 to "۳۰ دقیقه", 60 to "۱ ساعت", 180 to "۳ ساعت"),
                        listOf(360 to "۶ ساعت", 720 to "۱۲ ساعت", 1440 to "۲۴ ساعت")
                    ).forEach { group ->
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            group.forEach { (minutes, label) ->
                                FilterChip(selected = state.intervalMinutes == minutes,
                                    onClick = { onInterval(minutes) }, label = { Text(label) })
                            }
                        }
                    }
                }
            }
        }
        item {
            SurfacePanel {
                SectionCaption("آستانهٔ هشدار", "افزایش هر منبع از ثبت قبلی")
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf(100, 500, 1000).forEach { number ->
                        FilterChip(selected = state.thresholdMiB == number,
                            onClick = { onThreshold(number) },
                            label = { Text("$number MiB") }, shape = RoundedCornerShape(12.dp))
                    }
                }
            }
        }
        item {
            SurfacePanel {
                SectionCaption("ظاهر", "حالت نمایش برنامه")
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf("dark" to "تاریک", "light" to "روشن", "system" to "سیستم").forEach { (key, label) ->
                        FilterChip(selected = state.themeMode == key, onClick = { onTheme(key) },
                            label = { Text(label) }, shape = RoundedCornerShape(12.dp))
                    }
                }
            }
        }
        item {
            SurfacePanel {
                SectionCaption("حریم خصوصی و دقت آمار")
                Text("اطلاعات ثبت‌شده در حافظهٔ محلی دستگاه می‌مانند. برنامه از VPN محلی استفاده نمی‌کند و ترافیک رمزنگاری‌شده یا مقصد هر اتصال را نمی‌خواند.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("نسخهٔ ۱.۰.۰-rc۱ — آزمایشی، بدون تأیید اجرای واقعی روی گوشی",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RahaMonitorApp(
    onBackup:()->Unit,onRestore:()->Unit,
    state: MonitorUiState,
    onRefresh: () -> Unit,
    onOpenPermission: () -> Unit,
    onExport: (Long?) -> Unit,
    onBackground: (Boolean) -> Unit,
    onThreshold: (Int) -> Unit,
    onTheme: (String) -> Unit,
    onInterval: (Int) -> Unit
) {
    var section by rememberSaveable { mutableStateOf(Section.Overview) }
    var selection by remember { mutableStateOf<AppTraffic?>(null) }
    val dark = when (state.themeMode) {
        "light" -> false
        "system" -> isSystemInDarkTheme()
        else -> true
    }
    val colors = if (dark) darkColorScheme(
        primary = aqua, secondary = sky, background = darkBase, surface = darkCard,
        surfaceVariant = Color(0xFF23334A), onBackground = Color(0xFFEDF5F9),
        onSurface = Color(0xFFEDF5F9), onSurfaceVariant = Color(0xFFABBFCA)
    ) else lightColorScheme(
        primary = Color(0xFF087C69), secondary = Color(0xFF3569AB),
        background = lightBase, surface = lightCard,
        surfaceVariant = Color(0xFFE5EBF0), onSurfaceVariant = Color(0xFF526372)
    )
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = colors, typography = typography) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    CenterAlignedTopAppBar(
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Surface(shape = RoundedCornerShape(11.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = .13f)) {
                                    Icon(Icons.Outlined.NetworkCheck, null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(8.dp).size(22.dp))
                                }
                                Text("رها نت‌مانیتور", style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold)
                            }
                        },
                        actions = {
                            IconButton(onClick = onRefresh, enabled = state.permission && !state.loading) {
                                if (state.loading) CircularProgressIndicator(Modifier.size(19.dp), strokeWidth = 2.dp)
                                else Icon(Icons.Outlined.Refresh, "به‌روزرسانی آمار")
                            }
                        },
                        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background)
                    )
                },
                bottomBar = {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp) {
                        Section.entries.forEach { entry ->
                            val icon = when (entry) {
                                Section.Overview -> Icons.Outlined.Home
                                Section.Apps -> Icons.Outlined.Apps
                                Section.History -> Icons.Outlined.History
                                Section.Alerts -> Icons.Outlined.Shield
                                Section.Settings -> Icons.Outlined.Tune
                            }
                            NavigationBarItem(
                                modifier = Modifier.testTag("tab_" + entry.name.lowercase()),
                                selected = section == entry,
                                onClick = { section = entry },
                                icon = { Icon(icon, null, modifier = Modifier.size(23.dp)) },
                                label = { Text(entry.label, maxLines = 1) },
                                alwaysShowLabel = true
                            )
                        }
                    }
                }
            ) { padding ->
                when (section) {
                    Section.Overview -> OverviewScreen(state, onOpenPermission, onRefresh,
                        { selection = it }, padding) { section = Section.Alerts }
                    Section.Apps -> AppsScreen(state, { selection = it }, padding)
                    Section.History -> HistoryScreen(state, onExport, padding)
                    Section.Alerts -> AlertsScreen(state, padding) { selection=it }
                    Section.Settings -> SettingsScreen(onBackup,onRestore,state, onOpenPermission, onBackground,
                        onThreshold, onTheme, onInterval, padding)
                }
            }
            val item = selection
            if (item != null) ModalBottomSheet(onDismissRequest = { selection = null }) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    Intro(item.name, "منبع ثبت مصرف: ${item.uid}")
                    PackageSecurity(item)
                    SurfacePanel {
                        SectionCaption("منبع ثبت‌شده")
                        Text("شناسهٔ سیستم: UID ${item.uid}", style = MaterialTheme.typography.bodyMedium)
                        Text("بسته‌های شناسایی‌شده: " + (item.packageIds.takeIf { it.isNotEmpty() }?.joinToString("، ")
                            ?: "اندروید شناسهٔ بسته‌ای در اختیار برنامه قرار نداده است."),
                            style = MaterialTheme.typography.bodySmall)
                        Text(item.attributionDetail, style = MaterialTheme.typography.bodySmall)
                        Text("سطح انتساب: " + when(item.attribution) {
                            "PACKAGE_UID" -> "بستهٔ شناسایی‌شده"
                            "SHARED_UID" -> "شناسهٔ مشترک چند بسته؛ سهم هرکدام تفکیک‌پذیر نیست"
                            "ANDROID_PRINCIPAL" -> "شناسهٔ سیستمی اندروید"
                            else -> "صرفاً شناسهٔ UID؛ تشخیص دقیق‌تر نیازمند دسترسی بیشتر است"
                        }, style = MaterialTheme.typography.bodySmall,
                           color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        OverviewMetric("دانلود", humanBytes(item.rx), true, Modifier.weight(1f))
                        OverviewMetric("آپلود", humanBytes(item.tx), false, Modifier.weight(1f))
                    }
                    SurfacePanel {
                        SectionCaption("تفکیک شبکه")
                        Text("Wi-Fi  ↓ ${humanBytes(item.wifiRx)}   ↑ ${humanBytes(item.wifiTx)}")
                        Text("دادهٔ موبایل  ↓ ${humanBytes(item.mobileRx)}   ↑ ${humanBytes(item.mobileTx)}")
                        state.changes?.get(item.uid)?.let {
                            Text("تغییر با برداشت قبل: ↓ ${humanBytes(it.rx)}   ↑ ${humanBytes(it.tx)}")
                        }
                    }
                    Notice("آدرس IP یا دامنهٔ مقصد از NetworkStatsManager به دست نمی‌آید. برای ثبت آن باید حالت تحلیل ارتباطات جداگانه و با اجازهٔ کاربر طراحی شود.")
                }
            }
        }
    }
}
