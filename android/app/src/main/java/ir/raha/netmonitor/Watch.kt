package ir.raha.netmonitor

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal object Watch {
    val windows=listOf(0 to 6,1 to 5,22 to 6)
    fun window(index:Int,now:Long,zone:ZoneId=ZoneId.systemDefault()):Pair<Long,Long> {
        val (from,until)=windows[index]
        val instant=Instant.ofEpochMilli(now).atZone(zone)
        val today=instant.toLocalDate()
        val startDay=if(instant.hour<from) today.minusDays(1) else today
        val endDay=if(from>=until)startDay.plusDays(1) else startDay
        val start=startDay.atTime(from,0).atZone(zone)
        val end=endDay.atTime(until,0).atZone(zone)
        return start.toInstant().toEpochMilli() to minOf(now,end.toInstant().toEpochMilli())
    }
    fun highSend(tx:Long,rx:Long)=tx>=25L*1048576 && tx>=rx && rx<=tx/3
    fun prefs(ctx:Context)=ctx.getSharedPreferences("raha_pinned_apps",Context.MODE_PRIVATE)

    // A UID alone can be recycled or shared. A new install or different signer must not inherit trust.
    @Suppress("DEPRECATION")
    fun identity(ctx:Context,pkg:String,uid:Int):String? = runCatching {
        val pm=ctx.packageManager
        require(pm.getPackagesForUid(uid)?.singleOrNull()==pkg)
        val flags=if(Build.VERSION.SDK_INT>=28)PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val info=pm.getPackageInfo(pkg,flags)
        require(info.applicationInfo?.uid==uid)
        val signatures=if(Build.VERSION.SDK_INT>=28)info.signingInfo?.apkContentsSigners else info.signatures
        require(!signatures.isNullOrEmpty())
        val ids=signatures.map { sign ->
            MessageDigest.getInstance("SHA-256").digest(sign.toByteArray()).joinToString("") { "%02x".format(it) }
        }.sorted()
        "$uid:${info.firstInstallTime}:"+ids.joinToString(",")
    }.getOrNull()
    fun trusted(ctx:Context,app:AppTraffic):Boolean {
        val pkg=app.packageIds.singleOrNull()?:return false
        val saved=prefs(ctx).getString(pkg,null)?:return false
        return saved==identity(ctx,pkg,app.uid)
    }
}

@Composable internal fun PinButton(app:AppTraffic) {
    val context=LocalContext.current
    val pkg=app.packageIds.singleOrNull()?:return
    val prefs=remember { Watch.prefs(context) }
    var identity by remember(pkg,app.uid) { mutableStateOf<String?>(null) }
    var old by remember(pkg){ mutableStateOf(prefs.getString(pkg,null)) }
    LaunchedEffect(pkg,app.uid){identity=withContext(Dispatchers.IO){Watch.identity(context,pkg,app.uid)}}
    val pin=identity?:return
    if(old!=null && old!=pin)Text(tr("هویت نصب تغییر کرده و اعتماد قبلی لغو شده است.","Installation changed. Previous trust no longer applies."),color=MaterialTheme.colorScheme.error)
    TextButton(onClick={
        old=if(old==pin)null else pin
        prefs.edit().putString(pkg,old).apply()
    }) { Text(if(old==pin)tr("حذف از فهرست اعتماد","Remove from trusted apps") else tr("اعتماد برای اعلان مصرف عادی","Trust for routine volume alerts")) }
    Text(tr("فقط اعلان حجم معمولی بی‌صدا می‌شود. ارسال غیرعادی و سوابق باقی می‌مانند.","Only routine volume alerts are muted. Unusual uploads and history remain visible."),style=MaterialTheme.typography.bodySmall)
}

@Composable internal fun TrustedApps() {
    val ctx=LocalContext.current
    val prefs=remember { Watch.prefs(ctx) }
    var version by remember { mutableIntStateOf(0) }
    var entries by remember { mutableStateOf(listOf<Pair<String,Boolean>>()) }
    LaunchedEffect(version) {
        entries=withContext(Dispatchers.IO){
            prefs.all.toSortedMap().map { (pkg,value)->
                val uid=(value as? String)?.substringBefore(':')?.toIntOrNull()
                pkg to (uid!=null && Watch.identity(ctx,pkg,uid)==value)
            }
        }
    }
    SurfacePanel {
        Text(tr("برنامه‌های مورد اعتماد","Trusted apps"),style=MaterialTheme.typography.titleMedium)
        if(entries.isEmpty())Text(tr("از جزئیات برنامه، بستهٔ دارای امضای قابل بررسی را اضافه کنید.","Add a verifiable package from app details."))
        for ((name,ok) in entries) {
            Text(name)
            if(!ok)Text(tr("هویت قابل تأیید نیست. اعتماد غیرفعال است.","Identity unverified. Trust is inactive."),color=MaterialTheme.colorScheme.error)
            TextButton(onClick={ prefs.edit().remove(name).apply();version++ }){Text(tr("حذف","Remove"))}
        }
    }
}

@Composable internal fun QuietPanel(state:MonitorUiState,details:(AppTraffic)->Unit) {
    val ctx=LocalContext.current
    val settings=remember{ctx.getSharedPreferences("raha_security",Context.MODE_PRIVATE)}
    var selected by remember{mutableIntStateOf(settings.getInt("night",0).coerceIn(0,2))}
    var selectedReport by remember { mutableStateOf<UsageReport?>(null) }
    var status by remember {mutableStateOf("")}
    val ready=state.report!=null
    LaunchedEffect(selected,ready,state.report?.capturedAt) {
        selectedReport=null
        if(!ready){ status=tr("ابتدا دسترسی آمار را فعال کنید.","Enable usage access first.");return@LaunchedEffect }
        val (start,end)=Watch.window(selected,System.currentTimeMillis())
        status=tr("در حال بررسی…","Checking…")
        try {
            require(end>start)
            val report=withContext(Dispatchers.IO){Stats(ctx.applicationContext).range(end,from=start)}
            require(report.complete)
            val fmt=DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())
            status=fmt.format(Instant.ofEpochMilli(start))+"  →  "+fmt.format(Instant.ofEpochMilli(end))
            selectedReport=report
        } catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){status=tr("آمار کامل بازه در دسترس نیست.","Complete interval statistics unavailable.")}
    }
    SurfacePanel {
        Text(tr("ارسال در ساعات استراحت","Quiet-hour uploads"),style=MaterialTheme.typography.titleMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            Watch.windows.forEachIndexed { i,pair ->
                FilterChip(selected=i==selected,onClick={selected=i;settings.edit().putInt("night",i).apply()},
                    label={ Text("%02d – %02d".format(pair.first,pair.second)) })
            }
        }
        Text(status)
        Text(tr("آخرین بازه به وقت محلی، برآورد آمار سیستم. ارسال حداقل ۲۵ مبی‌بایت و سه برابر دریافت، نیاز به بررسی دارد. همگام‌سازی یا پشتیبان‌گیری را بررسی کنید.","Latest local interval, estimated by Android. Review uploads ≥25 MiB and ≥3× downloads, including possible backups."),style=MaterialTheme.typography.bodySmall)
        selectedReport?.let { report ->
            val ranked=report.apps.filter{it.tx>0}.sortedByDescending{it.tx}
            val flagged=ranked.filter{Watch.highSend(it.tx,it.rx)}
            Text(tr("کل ارسال  ","Total uploaded  ")+humanBytes(ranked.sumOf{it.tx})+tr("  •  نیاز به بررسی  ","  •  Review  ")+flagged.size)
            for(app in (flagged+ranked.take(3)).distinctBy{it.uid}) {
                TextButton(onClick={details(app)}) {
                    Text(app.name+"   ↑ "+humanBytes(app.tx)+"   ↓ "+humanBytes(app.rx),
                        color=if(app in flagged)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
