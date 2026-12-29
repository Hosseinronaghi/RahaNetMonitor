package ir.raha.netmonitor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

// Deliberately offline. Never infer a device's share by splitting the host's aggregate.
internal data class GuestReading(val start:Long,val end:Long,val bytes:Long) {
    fun encode()="RN1-$start-$end-$bytes"
    companion object {
        fun parse(text:String, now:Long):GuestReading? {
            val parts=text.trim().split('-')
            if(parts.size!=4 || parts.first()!="RN1") return null
            val (start,end,bytes)=parts.drop(1).map { it.toLongOrNull() ?: return null }
            if(start<=0 || start>=end || end>now+300000 || end<now-86400000 ||
                end-start>86400000 || bytes !in 0..(1048576L*MIB))return null
            return GuestReading(start,end,bytes)
        }
    }
}

@Composable internal fun GuestPanel(state:MonitorUiState) {
    val c=LocalContext.current
    val p=remember { c.getSharedPreferences("raha_guest_usage",Context.MODE_PRIVATE) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var limit by rememberSaveable { mutableStateOf("") }
    var baseline by remember { mutableLongStateOf(p.getLong("time",0)) }
    var entries by remember { mutableStateOf(p.getStringSet("entries",emptySet()).orEmpty().toSet()) }
    val report=state.report?.takeIf { it.complete && state.permission }
    val rx=report?.apps?.filter { it.uid!=TETHER_UID }?.sumOf { it.wifiRx }?:0L
    val tx=report?.apps?.filter { it.uid!=TETHER_UID }?.sumOf { it.wifiTx }?:0L
    fun save(next:Set<String>) { entries=next; p.edit().putStringSet("entries",next).apply() }
    SurfacePanel {
        SectionCaption(tr("دستگاه‌های متصل","Connected devices"),tr(
            "فهرست و قطع اتصال را در تنظیمات گوشی، در صورت پشتیبانی، مدیریت کنید. اندروید حجم هر مهمان را جداگانه نمی‌دهد.",
            "Use system settings to view or disconnect guests where supported. Android does not expose per-guest bytes."))
        OutlinedButton(onClick={c.sharingSettings()},modifier=Modifier.fillMaxWidth()) {
            Text(tr("مدیریت دستگاه‌ها در اندروید","Manage in Android"))
        }
        TextButton(onClick={expanded=!expanded}) {
            Text(if(expanded)tr("بستن گزارش مهمان","Close guest reports") else tr("گزارش مهمان و سهمیهٔ فردی","Guest reports & individual limits"))
        }
        if(expanded) {
            Text(tr("روی گوشی مهمان","On the guest phone"),style=MaterialTheme.typography.titleMedium)
            Text(tr("گوشی را به هات‌اسپات وصل کنید. آمار را تازه کنید و شروع را بزنید. پایان جلسه، همان روز آمار را تازه کنید و کد را به میزبان بدهید. تغییر شبکه یا تأخیر آمار بر اندازه‌گیری کل وای‌فای اثر دارد.",
                "Connect to the hotspot, refresh and start. Refresh again the same day and give the code to the host. Switching networks or delayed Wi-Fi readings can affect the estimate."),style=MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick={
                baseline=report?.capturedAt?:0
                p.edit().putLong("time",baseline).putLong("rx",rx).putLong("tx",tx).apply()
            },enabled=report!=null) { Text(if(baseline>0)tr("شروع دوباره","Restart") else tr("شروع اندازه‌گیری","Start reading")) }
            if(report!=null && baseline>0 && report.capturedAt>baseline) {
                val diff=TrafficDelta.calculate(rx,tx,p.getLong("rx",0),p.getLong("tx",0))
                if(diff!=null && DailyReports.dayStart(baseline)==DailyReports.dayStart(report.capturedAt)) {
                    val sample=GuestReading(baseline,report.capturedAt,diff.first+diff.second)
                    Text(humanBytes(sample.bytes))
                    TextButton(onClick={
                        c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Raha",sample.encode()))
                        Toast.makeText(c,tr("کد مصرف کپی شد","Reading copied"),Toast.LENGTH_SHORT).show()
                    }){ Text(tr("کپی کد حجم و زمان","Copy usage and time code")) }
                } else Text(tr("شمارنده تغییر کرده است. دوباره شروع کنید.","Counters reset. Start again."))
            }
            HorizontalDivider()
            Text(tr("روی گوشی میزبان","On the host phone"),style=MaterialTheme.typography.titleMedium)
            Text(tr("کد گزارش را دستی وارد کنید. گزارش هر نام جای گزارش قبلی آن را می‌گیرد. سهمیه برای بررسی است و اتصال را قطع نمی‌کند.",
                "Paste a guest code. Each name keeps its last report. Limits flag usage for review without disconnecting the guest."),style=MaterialTheme.typography.bodySmall)
            OutlinedTextField(name,{name=it.filter { ch -> ch.isLetterOrDigit() || ch in " _-" }.take(28)},label={Text(tr("نام مهمان","Guest name"))},singleLine=true)
            val guest=GuestReading.parse(code,System.currentTimeMillis())
            OutlinedTextField(code,{code=it.take(70)},label={Text(tr("کد ۲۴ ساعت اخیر","Code from last 24 hours"))},singleLine=true,isError=code.isNotBlank() && guest==null)
            OutlinedTextField(limit,{limit=it.filter(Char::isDigit).take(6)},label={Text(tr("سهمیهٔ اختیاری (MiB)","Optional limit (MiB)"))},
                singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            Button(onClick={
                val row=name.trim()+"|"+guest?.encode()+"|"+(limit.toIntOrNull()?:0)
                save((entries.filter { it.substringBefore('|')!=name.trim() }+row).toSet())
                name="";code="";limit=""
            },enabled=guest!=null && name.isNotBlank() && (entries.size<50 || entries.any { it.substringBefore('|')==name.trim() })) {
                Text(tr("ثبت گزارش","Save report"))
            }
            entries.sorted().forEach { raw ->
                val (label,token,budget)=raw.split('|')
                val data=token.split('-')
                val bytes=data.last().toLong()
                val level=budgetLevel(bytes,budget.toInt())
                HorizontalDivider()
                Text(label+"   ·   "+humanBytes(bytes),style=MaterialTheme.typography.titleSmall)
                Text(DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(data[2].toLong())).fa(),style=MaterialTheme.typography.bodySmall)
                if(budget!="0") Text(tr("سهمیه  ","Limit  ")+humanBytes(budget.toLong()*MIB)+if(level>0)"   ·   $level%".fa() else "",
                    color=if(level>0)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                TextButton(onClick={save(entries-raw)}) {Text(tr("حذف گزارش","Remove report"))}
            }
        }
    }
}
