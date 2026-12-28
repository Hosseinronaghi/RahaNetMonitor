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

@Composable internal fun ReportRange(days:List<DailyReport>,end:DailyReport?) {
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
        val top=remember(reports){ reports.flatMap{it.apps}.groupBy{it.uid to it.packageIds}.values
            .map{it.first().name to it.sumOf{a->a.total}}.sortedByDescending{it.second}.take(5) }
        for((name,total) in top)Text("$name   •   "+humanBytes(total),style=MaterialTheme.typography.bodyMedium)
    }
}
