package ir.raha.netmonitor

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.Calendar

@Composable internal fun BudgetPanel(state:MonitorUiState) {
    val context=LocalContext.current
    val prefs=remember { context.getSharedPreferences("raha_budget",Context.MODE_PRIVATE) }
    var daily by remember {mutableIntStateOf(prefs.getInt("daily",0))}
    val usage=state.report?.apps?.sumOf { it.rx+it.tx }
    SurfacePanel {
        Text(tr("سقف مصرف روزانه", "Daily budget"),style=MaterialTheme.typography.titleMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf(0,500,1024,2048,5120,10240).forEach { limit ->
                FilterChip(selected=daily==limit,onClick={daily=limit;prefs.edit().putInt("daily",daily).apply()},
                    label={Text(if(limit==0)tr("خاموش", "Off") else humanBytes(limit*1048576L))})
            }
        }
        if (daily>0 && usage!=null && state.report?.complete==true) {
            val remaining=daily*1048576L-usage
            LinearProgressIndicator(progress={ (usage.toFloat()/(daily*1048576L)).coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth())
            Text(if(remaining>0)tr("ماندهٔ امروز  ", "Remaining today   ")+humanBytes(remaining) else tr("سقف امروز تکمیل شد", "Daily budget reached"))
            if(!state.backgroundEnabled)Text(tr("برای اعلان، پایش پس‌زمینه را فعال کنید.", "Enable background monitoring to receive alerts."))
        }
    }
}

@Composable internal fun ReportRange(days:List<DailyReport>,end:DailyReport?,onDocument:(Long,Int,Boolean)->Unit) {
    if(end==null)return
    var length by rememberSaveable { mutableIntStateOf(7) }
    val reports=remember(days,end.start,length){
        val first=Calendar.getInstance().apply{timeInMillis=end.start;add(Calendar.DATE,1-length)}.timeInMillis
        days.filter {it.start in first..end.start}
    }
    SurfacePanel {
        Text(tr("بازهٔ منتهی به روز انتخابی", "Period ending on selected day"), style=MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            listOf(7,30).forEach{n->FilterChip(selected=n==length,onClick={length=n},label={Text(if(n==7)tr("۷ روز", "7 days") else tr("۳۰ روز", "30 days"))})}
        }
        Text(tr("دریافت ", "Received ")+humanBytes(reports.sumOf{it.rx})+tr("   •   ارسال ", "   •   Sent ")+humanBytes(reports.sumOf{it.tx}))
        Text(tr("روزهای دارای داده ${reports.size} از $length • روزهای کامل ${reports.count{it.latestCapture==it.end-1}}", "Coverage ${reports.size} of $length days • full ${reports.count{it.latestCapture==it.end-1}}"),
            style=MaterialTheme.typography.bodySmall)
        Text(tr("فایل شامل نام برنامه‌ها و روزهای دارای داده است.","Includes app names and recorded days only."),style=MaterialTheme.typography.bodySmall)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(onClick={onDocument(end.start,length,false)}) { Text(tr("اکسل بازه","Period Excel")) }
            TextButton(onClick={onDocument(end.start,length,true)}) { Text(tr("PDF بازه","Period PDF")) }
        }
        val top=remember(reports){ reports.flatMap{it.apps}.groupBy{it.uid to it.packageIds}.values
            .map{it.first().name to it.sumOf{a->a.total}}.sortedByDescending{it.second}.take(5) }
        for((name,total) in top)Text("$name   •   "+humanBytes(total),style=MaterialTheme.typography.bodyMedium)
    }
}

@Composable internal fun MonthlyPlan() {
    val context=LocalContext.current
    val prefs=remember { context.getSharedPreferences("raha_budget",Context.MODE_PRIVATE) }
    var budget by remember {mutableIntStateOf(prefs.getInt("monthly",0))}
    var detail by remember {mutableStateOf("")}
    var read by remember {mutableIntStateOf(0)}
    var active by remember{mutableStateOf(false)}
    LaunchedEffect(read,budget) {
        if(read==0 || budget==0)return@LaunchedEffect
        active=true
        try {
            val now=System.currentTimeMillis()
            val stats=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                Stats(context.applicationContext).range(now,month=true)
            }
            require(stats.complete)
            val total=stats.apps.sumOf{it.mobileRx+it.mobileTx}
            val left=budget*1073741824L-total
            val start=Calendar.getInstance().apply{timeInMillis=DailyReports.dayStart(now);set(Calendar.DAY_OF_MONTH,1)}
            val elapsed=now-start.timeInMillis
            val end=(start.clone() as Calendar).apply{add(Calendar.MONTH,1)}.timeInMillis
            val forecast=if(total>0 && elapsed>=2*86400000L && left>0){
                val remaining=left.toDouble()/total*elapsed
                if(remaining>=end-now)tr("با روند فعلی تا پایان ماه کافی است.","At this pace the budget should last this month.")
                else tr("روزهای باقیمانده با میانگین فعلی  ","Estimated days left at current pace   ")+java.text.DecimalFormat("0.0").format(remaining/86400000)
            } else ""
            detail=tr("مصرف موبایل از ابتدای ماه میلادی  ","Mobile data since month start   ")+humanBytes(total)+"\n"+
                (if(left>0)tr("مانده  ","Available   ")+humanBytes(left) else tr("سقف مصرف تکمیل شده","Budget reached"))+"\n"+forecast
        } catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){detail=tr("آمار کامل ماه در دسترس نیست.","Monthly statistics unavailable.")}
        finally{active=false}
    }
    SurfacePanel {
        Text(tr("بودجهٔ ماهانهٔ موبایل","Monthly mobile plan"),style=MaterialTheme.typography.titleMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            listOf(0,1,2,5,10,20,50,100).forEach {gb->
                FilterChip(selected=budget==gb,onClick={budget=gb;detail="";prefs.edit().putInt("monthly",gb).apply();read++},
                    label={Text(if(gb==0)tr("خاموش","Off") else humanBytes(gb*1073741824L))})
            }
        }
        if(budget>0){
            if(detail.isNotEmpty())Text(detail)
            TextButton(enabled=!active,onClick={read++}) {Text(tr("محاسبه از آمار دستگاه","Calculate from device counters"))}
            Text(tr("پیش‌بینی از روز سوم بر اساس میانگین مصرف است و ممکن است با صورتحساب تفاوت داشته باشد.","Forecast uses the average after two days. Carrier billing can differ."),style=MaterialTheme.typography.bodySmall)
        }
    }
}
