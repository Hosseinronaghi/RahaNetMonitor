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
internal fun String.fa() = if(Lang.english)this else map { if (it in '0'..'9') '۰' + (it-'0') else it }.joinToString("")
private val aqua = Color(0xFF69E9C0)
private val sky = Color(0xFFACB9FF)
private val darkBase = Color(0xFF0B111B)
private val darkCard = Color(0xFF141F2F)
private val lightBase = Color(0xFFF2F5FA)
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
    Overview("خانه"), Apps("برنامه‌ها"), Sharing("هات‌اسپات"), Alerts("امنیت"), History("گزارش"), Settings("تنظیمات")
}

internal fun humanBytes(value: Long): String {
    var amount = value.toDouble().coerceAtLeast(0.0)
    val suffixes = arrayOf(tr("بایت", "B"),tr("کیبی‌بایت", "KiB"),tr("مبی‌بایت", "MiB"),tr("گیبی‌بایت", "GiB"),tr("تبی‌بایت", "TiB"))
    var index = 0
    while (amount >= 1024 && index < suffixes.lastIndex) { amount /= 1024; index++ }
    return "${DecimalFormat("0.#").format(amount)} ${suffixes[index]}".fa()
}

@Composable
internal fun SurfacePanel(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        border=androidx.compose.foundation.BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant.copy(alpha=.22f)),
        color = MaterialTheme.colorScheme.surface) {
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
                tint = if (downward) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary, modifier = Modifier.size(19.dp))
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium)
        }
        Text(amount, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun AccessPanel(onPermission: () -> Unit, compact: Boolean = false) {
    SurfacePanel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.Shield, null, tint = MaterialTheme.colorScheme.primary)
            Text(tr("دسترسی به آمار مصرف فعال نیست", "Usage access is off"), fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TinyBadge(tr("اقدام لازم", "Action needed"), urgent = true)
        }
        Text(
            tr("خانه، تنظیمات و تاریخچه بدون مجوز هم قابل مشاهده‌اند. برای نمایش حجم مصرف برنامه‌ها، دسترسی ویژهٔ Usage Access را فعال کن.", "Grant Usage Access to view per-app traffic. Home, history and settings remain available."),
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall
        )
        if (!compact) {
            Text(tr("سامسونگ: تنظیمات → برنامه‌ها → دسترسی ویژه → دسترسی به داده‌های استفاده → Raha Net Monitor", "Samsung → Settings → Apps → Special access → Usage data access → Raha Net Monitor"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Button(onClick = onPermission, modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)) {
            Icon(Icons.Outlined.OpenInNew, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(tr("بازکردن تنظیمات دسترسی", "Open usage access"))
        }
    }
}

@Composable
internal fun Notice(message: String, danger: Boolean = false) {
    val color = if (danger) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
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
internal fun SectionCaption(title: String, hint: String? = null) {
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
            Text(tr("روند مصرف", "Usage trend"), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            TinyBadge(tr("امروز", "Today"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Legend(aqua, tr("دانلود", "Download"))
            Legend(sky, tr("آپلود", "Upload"))
        }
        if (today.size < 2) {
            Box(Modifier.fillMaxWidth().height(130.dp), contentAlignment = Alignment.Center) {
                Text(tr("پس از ثبت حداقل دو برداشت، نمودار نمایش داده می‌شود.", "At least two samples are required."),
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
        Text(tr("نمودار برداشت‌های تجمعی است؛ سرعت لحظه‌ای یا ترافیک تک‌اتصال را نشان نمی‌دهد.", "Cumulative readings for today. Live speeds and individual connections are not measured."),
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
                AppGlyph(app)
                Column(Modifier.weight(1f)) {
                    Text(app.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("UID ${app.uid}" + if (app.packageIds.isNotEmpty()) " · ${app.packageIds.joinToString(", ")}" else tr(" · شناسهٔ سیستم", " · System UID"),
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
    openApp: (AppTraffic) -> Unit, pad: PaddingValues, sharing:()->Unit, security: () -> Unit
) {
    val apps = state.report?.apps.orEmpty()
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(pad).testTag("screen_overview"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp)
    ) {
        item { DashHero(state.report,state.loading) }
        item { SharingEntry(state,sharing) }
        if (!state.permission) item { AccessPanel(onPermission) }
        if (state.error != null) item { Notice(state.error, true) }
        if (state.report != null && !state.report.complete) item {
            Notice(tr("آمار ناقص است و این برداشت برای محاسبهٔ تغییرات ذخیره نشده. ", "Partial statistics. This sample was not saved. ") +
                state.report.warnings.joinToString(" "), true)
        }
        if(state.report!=null) item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OverviewMetric(tr("دانلود", "Download"), humanBytes(apps.sumOf { it.rx }), true, Modifier.weight(1f))
                OverviewMetric(tr("آپلود", "Upload"), humanBytes(apps.sumOf { it.tx }), false, Modifier.weight(1f))
            }
        }
        if(state.anomalies.isNotEmpty()) item {
            FilledTonalButton(onClick=security,modifier=Modifier.fillMaxWidth()) {
                Text(tr("${state.anomalies.size} افزایش مصرف برای بررسی", "${state.anomalies.size} changes to review").fa())
            }
        }
        if(!state.permission && state.history.isEmpty()) return@LazyColumn
        if(state.history.size>1) item { UsageTrend(state.history) }
        item { BudgetPanel(state) }
        item { SectionCaption(tr("بیشترین مصرف‌کننده‌ها", "Top consumers"), tr("بر اساس آمار UIDهای گزارش‌شده توسط اندروید", "Usage by Android UID")) }
        if (apps.isEmpty()) {
            item {
                SurfacePanel {
                    Text(if (state.permission) tr("هنوز اطلاعاتی برای نمایش در دسترس نیست.", "No traffic data is available yet.") else tr("پس از فعال‌شدن مجوز، فهرست برنامه‌ها اینجا دیده می‌شود.", "Grant usage access to view apps here."),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = onRefresh, enabled = state.permission && !state.loading) {
                        Text(tr("بازخوانی آمار", "Refresh"))
                    }
                }
            }
        } else {
            items(apps.take(5), key = { it.uid }) { app ->
                AppUsageRow(app, apps.firstOrNull()?.let { it.rx + it.tx } ?: 1L, { openApp(app) })
            }
        }
        item { Notice(tr("مصرف امروز براساس آمار تجمیع‌شدهٔ سیستم‌عامل است. این نسخه هنوز مقصد IP، مصرف تک‌ارتباط و سرعت لحظه‌ای هر برنامه را ثبت نمی‌کند.", "Based on Android usage counters. Per-connection destinations and live app speeds are unavailable.")) }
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
        item { Intro(tr("برنامه‌ها","Apps"), tr("${apps.size} ردیف مصرف ثبت‌شده", "${apps.size} records")) }
        item {
            OutlinedTextField(value = query, onValueChange = { query = it },
                label = { Text(tr("نام، بسته یا UID", "Name, package or UID")) },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                singleLine = true, shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth())
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf(tr("کل شبکه‌ها", "All networks"),tr("وای‌فای", "Wi-Fi"),tr("موبایل", "Mobile")).forEachIndexed { n,title ->
                    FilterChip(selected=network==n,onClick={network=n},label={Text(title)})
                }
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf("total" to tr("مجموع", "Total"), "rx" to tr("دانلود", "Download"), "tx" to tr("آپلود", "Upload")).forEach { (key, label) ->
                    FilterChip(selected = order == key, onClick = { order = key },
                        label = { Text(label) }, shape = RoundedCornerShape(12.dp))
                }
            }
        }
        if (apps.isEmpty()) item {
            SurfacePanel {
                Text(if (!state.permission) tr("برای دیدن مصرف برنامه‌ها، مجوز آمار مصرف را در صفحهٔ خانه فعال کن.", "Grant usage access on Home to see app traffic.")
                     else tr("برنامه‌ای با این مشخصات پیدا نشد.", "No matching apps."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(apps, key = { it.uid }) { app -> AppUsageRow(app, maximum, { openApp(state.report?.apps?.firstOrNull { it.uid==app.uid } ?: app) }) }
        item { Text(tr("یک UID ممکن است متعلق به چند برنامه یا سرویس باشد.", "Several apps or services may share a UID."),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun HistoryScreen(state: MonitorUiState, onDocument: (Long,Int,Boolean)->Unit, onExport: (Long?) -> Unit, pad: PaddingValues) {
    var selectedDay by rememberSaveable { mutableLongStateOf(0L) }
    val selected = state.dailyReports.firstOrNull { it.start == selectedDay }
        ?: state.dailyReports.firstOrNull()
    LazyColumn(modifier = Modifier.fillMaxSize().padding(pad).testTag("screen_history"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Intro(tr("تاریخچه", "History"), tr("برداشت‌های ذخیره‌شده روی همین دستگاه", "Readings on this device")) }
        item {
            SurfacePanel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("${state.snapshotCount} برداشت", "${state.snapshotCount} samples"), style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold)
                        Text(tr("نگهداری داده‌ها تا ۳۰ روز", "Stored for up to 30 days"), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FilledTonalButton(onClick = { onExport(null) }) {
                        Icon(Icons.Outlined.FileDownload, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("CSV خام", "Raw CSV"))
                    }
                }
            }
        }
        item { ReportRange(state.dailyReports,selected,onDocument) }
        if(state.permission) item { MonthlyPlan() }
        item { SectionCaption(tr("مصرف روزانه به تفکیک برنامه", "Daily usage by app"), tr("روز را انتخاب کن؛ هر UID فقط یک‌بار و با آخرین برداشت معتبر همان روز حساب می‌شود.", "Select a date. Each UID contributes its last valid reading once.")) }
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
                    SplitNumbers(splitTraffic(selected.apps.map { it.uid to it.total }))
                    HorizontalDivider()
                    Text(tr("خروجی این روز", "Export day"))
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton(onClick = { onExport(selected.start) }) { Text("CSV") }
                        TextButton(onClick = { onDocument(selected.start,1,false) }) { Text("Excel") }
                        TextButton(onClick = { onDocument(selected.start,1,true) }) { Text("PDF") }
                    }
                    Text(if(selected.latestCapture == selected.end - 1) tr("بازخوانی کل روز", "Full-day query") else tr("تا آخرین ثبت معتبر", "Through last valid reading"))
                    Text(selected.label, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold)
                    Text(tr("دریافت: ${humanBytes(selected.rx)}   |   ارسال: ${humanBytes(selected.tx)}", "Received ${humanBytes(selected.rx)}  •  Sent ${humanBytes(selected.tx)}"),
                        style = MaterialTheme.typography.bodyMedium)
                    Text(tr("آخرین ثبت: ", "Last reading   ") + (selected.latestCapture?.let {
                        DateFormat.getDateTimeInstance().format(Date(it))
                    } ?: tr("نامشخص", "Not recorded")), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(selected.apps, key = { it.uid }) { entry ->
                SurfacePanel {
                    Text(entry.name, fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodyMedium)
                    if (entry.packageIds.isNotBlank()) {
                        Text(tr("شناسهٔ بسته: ${entry.packageIds}", "Package   ${entry.packageIds}"), color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall)
                    }
                    Text(tr("منبع  ", "Source  ") + when(entry.attribution) { "PACKAGE_UID" -> tr("بستهٔ برنامه","App") ; "SHARED_UID" -> tr("شناسهٔ مشترک","Shared UID"); else -> tr("شناسهٔ سیستم","System UID") }, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall)
                    Text("UID ${entry.uid}   ↓ ${humanBytes(entry.rx)}    ↑ ${humanBytes(entry.tx)}",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall)
                    Text(tr("وای‌فای","Wi-Fi")+" ↓ ${humanBytes(entry.wifiRx)}   ↑ ${entry.wifiTx?.let(::humanBytes) ?: tr("ثبت نشده","Not recorded")}")
                    Text(tr("موبایل","Mobile")+" ↓ ${humanBytes(entry.mobileRx)}    ↑ ${entry.mobileTx?.let(::humanBytes) ?: tr("ثبت نشده","Not recorded")}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        } else {
            item { Notice(tr("هنوز برداشت روزانه‌ای ثبت نشده. ثبت دوره‌ای را فعال کن یا از خانه آمار را به‌روزرسانی کن.", "No daily report yet. Enable monitoring or refresh Home.")) }
        }
        item { SectionCaption(tr("برداشت‌های خام", "Raw readings"), tr("این فهرست برای بررسی زمان برداشت‌هاست، نه جمع‌زدن مقدار آن‌ها.", "Timestamps for diagnostic use")) }
        item { Notice(tr("هر ردیف، مجموع تجمعی روز تا لحظهٔ ثبت است. برای محاسبهٔ مصرف، این برداشت‌ها را با هم جمع نکن.", "Each row is cumulative. Do not sum multiple snapshots from a single day.")) }
        if (state.history.isEmpty()) item { SurfacePanel {
            Text(tr("هنوز برداشت معتبری ثبت نشده است.", "No valid readings yet."), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    Text("↓ ${humanBytes(snapshot.totalRx)}", color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall)
                    Text("↑ ${humanBytes(snapshot.totalTx)}", color = MaterialTheme.colorScheme.secondary,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun AlertsScreen(state: MonitorUiState, pad: PaddingValues, sharing:()->Unit, details:(AppTraffic)->Unit) {
    val context=LocalContext.current
    val review=remember { context.getSharedPreferences("security_review",android.content.Context.MODE_PRIVATE) }
    val stamp=DailyReports.dayStart(state.report?.capturedAt?:System.currentTimeMillis())
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(pad).testTag("screen_alerts"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Intro(tr("مرکز امنیت", "Security"), tr("وضعیت محافظت و تغییر الگوی مصرف", "Device protection and traffic changes")) }
        item { ShareAlertPanel(state,sharing) }
        item { QuietPanel(state,details) }
        item { TrustedApps() }
        item { DeviceProtection() }
        item { SectionCaption(tr("تغییر الگوی مصرف", "Usage changes")) }
        item { Notice(tr("این هشدار آماری است، نه تشخیص بدافزار. برای تشخیص افزایش غیرمعمول باید حداقل سه روز دادهٔ قبلی برای همان UID وجود داشته باشد. مقدار روز جاری ممکن است هنوز کامل نشده باشد.", "Usage patterns alone cannot identify malware. Comparison requires three complete days with the same package and UID.")) }
        if (state.anomalies.isEmpty()) {
            item {
                SurfacePanel {
                    val complete=state.dailyReports.count{it.start<stamp && it.latestCapture==it.end-1}
                    Text(when {
                        state.report?.complete!=true -> tr("آمار کامل امروز در دسترس نیست.", "Today's full statistics are unavailable.")
                        complete<3 -> tr("در حال یادگیری • $complete از ۳ روز کامل لازم ثبت شده است.", "Learning • $complete of 3 complete days")
                        else -> tr("در منابع دارای سابقهٔ معتبر جهشی یافت نشد.", "No spikes for sources with sufficient history.")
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
                Text(if(event.upload)tr("افزایش ارسال", "Upload spike") else tr("افزایش کل مصرف", "Total usage spike"),fontWeight=FontWeight.Bold)
                Text(tr("مقدار امروز: ${humanBytes(event.todayBytes)}", "Today   ${humanBytes(event.todayBytes)}"),
                    style = MaterialTheme.typography.bodyMedium)
                Text(tr("میانهٔ روزهای کامل: ${humanBytes(event.baselineBytes)}", "Daily median   ${humanBytes(event.baselineBytes)}"),style=MaterialTheme.typography.bodySmall)
                Text(if(event.upload)tr("زمان همگام‌سازی و ارسال فایل را بررسی کنید.", "Check recent backups and uploads.") else tr("به‌روزرسانی و دریافت فایل‌های بزرگ را بررسی کنید.", "Review updates and large downloads."))
                val id="review_${event.uid}_${event.upload}"
                var reviewed by remember(stamp,id){mutableStateOf(review.getLong(id,0L)==stamp)}
                if(app!=null) TextButton(onClick={details(app)}) { Text(tr("مصرف و مجوزهای برنامه", "App usage and permissions")) }
                TextButton(onClick={reviewed=!reviewed;review.edit().putLong(id,if(reviewed)stamp else 0L).apply()}) {
                    Text(if(reviewed)tr("بررسی شد ✓  •  بازگرداندن", "Reviewed ✓ • Undo") else tr("علامت‌گذاری به‌عنوان بررسی‌شده", "Mark reviewed"))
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
        item { Intro(tr("تنظیمات","Settings"), tr("دسترسی‌ها، پایش و ظاهر برنامه", "Permissions, monitoring and appearance")) }
        item {
            val ctx=LocalContext.current
            TextButton(onClick={
                Lang.english=!Lang.english
                ctx.getSharedPreferences("raha_appearance",android.content.Context.MODE_PRIVATE).edit().putBoolean("english",Lang.english).apply()
                (ctx as? android.app.Activity)?.recreate()
            }) { Text(if(Lang.english)"فارسی" else "English") }
        }
        if (!state.permission) item { AccessPanel(onPermission, compact = true) }
        item { SurfacePanel{
            SectionCaption(tr("پشتیبان تاریخچه", "History backup"),tr("فایل محلی حاوی نام و مصرف برنامه‌هاست. در جای امن نگه دارید.", "Keep the local file private. It contains app names and usage."))
            TextButton(onClick=onBackup){Text(tr("ذخیرهٔ پشتیبان", "Save backup"))}
            TextButton(onClick=onRestore){Text(tr("بازیابی بدون جایگزینی", "Restore missing entries"))}
        } }
        if (state.permission) item { SurfacePanel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.VerifiedUser, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(9.dp))
                Text(tr("دسترسی آمار مصرف فعال است", "Usage access granted"), modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall)
                TinyBadge(tr("فعال", "On"))
            }
            Text(tr("برای تغییر یا لغو دسترسی می‌توانی تنظیمات اندروید را باز کنی.", "Change or revoke access in Android settings."),
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onPermission) { Text(tr("مدیریت مجوزها", "Manage access")) }
        } }
        item {
            SurfacePanel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tr("پایش پس‌زمینه", "Background monitoring"), style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                        Text(tr("برداشت اختیاری با WorkManager؛ نه ثبت زنده و ثانیه‌ای", "Periodic WorkManager snapshots"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = state.backgroundEnabled,
                        enabled = state.permission, onCheckedChange = onBackground)
                }
                Text(tr("اندروید می‌تواند اجرای دوره‌ای را در حالت خواب یا صرفه‌جویی انرژی به تأخیر بیندازد.", "Power saving and sleep can delay scheduled readings."),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            SurfacePanel {
                SectionCaption(tr("فاصلهٔ به‌روزرسانی گزارش", "Report interval"), tr("زمان انتخابی درخواست اجرای دوره‌ای است؛ سیستم ممکن است آن را به تأخیر بیندازد.", "Android may delay scheduled runs."))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        listOf(30 to tr("۳۰ دقیقه", "30 min"), 60 to tr("۱ ساعت", "1 hour"), 180 to tr("۳ ساعت", "3 hours")),
                        listOf(360 to tr("۶ ساعت", "6 hours"), 720 to tr("۱۲ ساعت", "12 hours"), 1440 to tr("۲۴ ساعت", "24 hours"))
                    ).forEach { group ->
                        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(7.dp)) {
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
                SectionCaption(tr("آستانهٔ هشدار", "Alert threshold"), tr("افزایش هر منبع از ثبت قبلی", "Change for each source since last reading"))
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(7.dp)) {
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
                SectionCaption(tr("ظاهر", "Appearance"), tr("حالت نمایش برنامه", "Theme"))
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf("dark" to tr("تاریک", "Dark"), "light" to tr("روشن", "Light"), "system" to tr("سیستم", "System")).forEach { (key, label) ->
                        FilterChip(selected = state.themeMode == key, onClick = { onTheme(key) },
                            label = { Text(label) }, shape = RoundedCornerShape(12.dp))
                    }
                }
            }
        }
        item {
            SurfacePanel {
                SectionCaption(tr("حریم خصوصی و دقت آمار", "Privacy and accuracy"))
                Text(tr("اطلاعات ثبت‌شده در حافظهٔ محلی دستگاه می‌مانند. فایروال اختیاری با VPN محلی کار می‌کند. فقط تعداد و حجم بسته‌های مسدودشده ذخیره می‌شود.", "Data stays on this device. The optional firewall uses a local VPN and stores only packet counts and volumes for each session."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(tr("نسخهٔ ۱.۱.۰  •  ساخت ۲۱", "1.1.0 • Build 21"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RahaMonitorApp(
    openShield:Int, onBackup:()->Unit,onRestore:()->Unit,
    state: MonitorUiState,
    onRefresh: () -> Unit,
    onOpenPermission: () -> Unit,
    onDocument: (Long,Int,Boolean)->Unit, onExport: (Long?) -> Unit,
    onBackground: (Boolean) -> Unit,
    onThreshold: (Int) -> Unit,
    onTheme: (String) -> Unit,
    onInterval: (Int) -> Unit
) {
    var section by rememberSaveable { mutableStateOf(Section.Overview) }
    LaunchedEffect(openShield) { if(openShield>0) section=Section.Sharing }
    androidx.activity.compose.BackHandler(section!=Section.Overview) { section=Section.Overview }
    var selection by remember { mutableStateOf<AppTraffic?>(null) }
    val dark = when (state.themeMode) {
        "light" -> false
        "system" -> isSystemInDarkTheme()
        else -> true
    }
    val colors = if (dark) darkColorScheme(
        primary = aqua, onPrimary=Color(0xff00382e), secondary = sky,
        primaryContainer=Color(0xff12453f),onPrimaryContainer=aqua,
        secondaryContainer=Color(0xff263e51),onSecondaryContainer=Color(0xffd9edfc), background = darkBase, surface = darkCard,
        surfaceVariant = Color(0xFF23334A), onBackground = Color(0xFFEDF5F9),
        onSurface = Color(0xFFEDF5F9), onSurfaceVariant = Color(0xFFABBFCA)
    ) else lightColorScheme(
        primary = Color(0xFF006B58), secondary = Color(0xFF4656A0),
        primaryContainer=Color(0xffbcf5e3),onPrimaryContainer=Color(0xff0a473c),
        secondaryContainer=Color(0xffdfe6fa),onSecondaryContainer=Color(0xff223b55),
        background = lightBase, surface = lightCard,
        surfaceVariant = Color(0xFFE5EBF0), onSurfaceVariant = Color(0xFF526372)
    )
    CompositionLocalProvider(LocalLayoutDirection provides (if(Lang.english)LayoutDirection.Ltr else LayoutDirection.Rtl)) {
        MaterialTheme(colorScheme = colors, typography = typography) {
            SharingAutomation()
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    TopAppBar(
                        title = {
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                Icon(painterResource(R.drawable.ic_raha_foreground),null,tint=Color.Unspecified,
                                    modifier=Modifier.size(42.dp))
                                Text(tr("رها نت‌مانیتور","Raha Net Monitor"),
                                    style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                            }
                        },
                        actions = {
                            IconButton(onClick=onRefresh,enabled=state.permission && !state.loading) {
                                if(state.loading) CircularProgressIndicator(Modifier.size(19.dp),strokeWidth=2.dp)
                                else Icon(Icons.Outlined.Refresh,tr("به‌روزرسانی آمار","Refresh usage"))
                            }
                            IconButton(onClick={section=if(section==Section.Settings) Section.Overview else Section.Settings},
                                modifier=Modifier.testTag("tab_settings")) {
                                Icon(if(section==Section.Settings) Icons.Outlined.Close else Icons.Outlined.Tune,
                                    tr("تنظیمات","Settings"))
                            }
                        }, colors=TopAppBarDefaults.topAppBarColors(containerColor=MaterialTheme.colorScheme.background)
                    )
                },
                bottomBar = {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp) {
                        Section.entries.filter { it!=Section.Settings }.forEach { entry ->
                            val icon = when (entry) {
                                Section.Overview -> Icons.Outlined.Home
                                Section.Apps -> Icons.Outlined.Apps
                                Section.History -> Icons.Outlined.History
                                Section.Sharing -> Icons.Outlined.WifiTethering
                                Section.Alerts -> Icons.Outlined.Shield
                                Section.Settings -> Icons.Outlined.Tune
                            }
                            NavigationBarItem(
                                modifier = Modifier.testTag("tab_" + entry.name.lowercase()),
                                selected = section == entry,
                                onClick = { section = entry },
                                colors=NavigationBarItemDefaults.colors(
                                    indicatorColor=MaterialTheme.colorScheme.primaryContainer,
                                    selectedIconColor=MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor=MaterialTheme.colorScheme.primary),
                                icon = { BadgedBox(badge={
                                    if(entry==Section.Alerts && state.anomalies.isNotEmpty()) Badge { Text(state.anomalies.size.toString().fa()) }
                                }){Icon(icon, null, modifier = Modifier.size(23.dp))} },
                                label = { Text(if(Lang.english)listOf("Home","Apps","Hotspot","Safety","Reports","Settings")[entry.ordinal] else entry.label, maxLines = 1,style=MaterialTheme.typography.labelSmall,overflow=TextOverflow.Ellipsis) },
                                alwaysShowLabel = true
                            )
                        }
                    }
                }
            ) { padding ->
                when (section) {
                    Section.Overview -> OverviewScreen(state, onOpenPermission, onRefresh,
                        { selection = it }, padding,{ section=Section.Sharing }) { section = Section.Alerts }
                    Section.Sharing -> SharingScreen(state,padding,onOpenPermission)
                    Section.Apps -> AppsScreen(state, { selection = it }, padding)
                    Section.History -> HistoryScreen(state, onDocument, onExport, padding)
                    Section.Alerts -> AlertsScreen(state, padding,{section=Section.Sharing}) { selection=it }
                    Section.Settings -> SettingsScreen(onBackup,onRestore,state, onOpenPermission, onBackground,
                        onThreshold, onTheme, onInterval, padding)
                }
            }
            val item = selection
            if (item != null) ModalBottomSheet(onDismissRequest = { selection = null }) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    Intro(item.name, tr("منبع ثبت مصرف: ${item.uid}", "Usage ID   ${item.uid}"))
                    if(item.uid==TETHER_UID) Button(onClick={selection=null;section=Section.Sharing}) {
                        Text(tr("مدیریت اشتراک","Manage sharing"))
                    } else PackageSecurity(item)
                    SurfacePanel {
                        SectionCaption(tr("منبع ثبت‌شده", "Source"))
                        Text(tr("شناسهٔ سیستم: UID ${item.uid}", "System UID ${item.uid}"), style = MaterialTheme.typography.bodyMedium)
                        Text(tr("بسته‌های شناسایی‌شده: ", "Visible packages   ") + (item.packageIds.takeIf { it.isNotEmpty() }?.joinToString("، ")
                            ?: tr("اندروید شناسهٔ بسته‌ای در اختیار برنامه قرار نداده است.", "Android did not expose a package.")),
                            style = MaterialTheme.typography.bodySmall)
                        Text(item.attributionDetail, style = MaterialTheme.typography.bodySmall)
                        Text(tr("سطح انتساب: ", "Attribution   ") + when(item.attribution) {
                            "PACKAGE_UID" -> tr("بستهٔ شناسایی‌شده", "Identified package")
                            "SHARED_UID" -> tr("شناسهٔ مشترک چند بسته؛ سهم هرکدام تفکیک‌پذیر نیست", "Shared UID, individual shares unavailable")
                            "ANDROID_PRINCIPAL" -> tr("شناسهٔ سیستمی اندروید", "System UID")
                            else -> tr("صرفاً شناسهٔ UID؛ تشخیص دقیق‌تر نیازمند دسترسی بیشتر است", "UID only, package attribution unavailable")
                        }, style = MaterialTheme.typography.bodySmall,
                           color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        OverviewMetric(tr("دانلود", "Download"), humanBytes(item.rx), true, Modifier.weight(1f))
                        OverviewMetric(tr("آپلود", "Upload"), humanBytes(item.tx), false, Modifier.weight(1f))
                    }
                    SurfacePanel {
                        SectionCaption(tr("تفکیک شبکه", "Network breakdown"))
                        Text("Wi-Fi  ↓ ${humanBytes(item.wifiRx)}   ↑ ${humanBytes(item.wifiTx)}")
                        Text(tr("دادهٔ موبایل  ↓ ${humanBytes(item.mobileRx)}   ↑ ${humanBytes(item.mobileTx)}", "Mobile ↓ ${humanBytes(item.mobileRx)} ↑ ${humanBytes(item.mobileTx)}"))
                        state.changes?.get(item.uid)?.let {
                            Text(tr("تغییر با برداشت قبل: ↓ ${humanBytes(it.rx)}   ↑ ${humanBytes(it.tx)}", "Change ↓ ${humanBytes(it.rx)} ↑ ${humanBytes(it.tx)}"))
                        }
                    }
                    Notice(tr("آدرس IP یا دامنهٔ مقصد از NetworkStatsManager به دست نمی‌آید. برای ثبت آن باید حالت تحلیل ارتباطات جداگانه و با اجازهٔ کاربر طراحی شود.", "Android usage statistics do not provide destination IPs or domains."))
                }
            }
        }
    }
}
