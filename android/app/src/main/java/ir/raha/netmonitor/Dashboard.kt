package ir.raha.netmonitor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

@Composable internal fun Glyph(icon:ImageVector,tint:Color=MaterialTheme.colorScheme.primary) {
    Box(Modifier.size(42.dp).clip(RoundedCornerShape(15.dp)).background(tint.copy(alpha=.13f)),
        contentAlignment=Alignment.Center) {
        Icon(icon,null,tint=tint,modifier=Modifier.size(23.dp))
    }
}

@Composable internal fun DashHero(report:UsageReport?, loading:Boolean) {
    val apps=report?.apps.orEmpty()
    val wifi=apps.sumOf { it.wifiRx+it.wifiTx }
    val mobile=apps.sumOf { it.mobileRx+it.mobileTx }
    val all=wifi+mobile
    val mint=Color(0xff63f0c5)
    val blue=Color(0xffa3b2ff)
    val sub=Color(0xffc4d5e8)
    val fraction=mobile.toFloat()/all.coerceAtLeast(1)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
        .background(Brush.linearGradient(listOf(Color(0xff102f42),Color(0xff192840),Color(0xff152339))))
        .padding(21.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Text(tr("مصرف امروز","Today's usage"),color=sub,style=MaterialTheme.typography.labelLarge)
                Text(if(report!=null)humanBytes(all) else "—",color=Color.White,
                    style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                val hint=when {
                    loading -> tr("در حال دریافت آمار…","Updating…")
                    report==null -> tr("آمار دستگاه در دسترس نیست","Usage access needed")
                    !report.complete -> tr("گزارش ناقص","Partial report")
                    else -> DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(report.capturedAt))+
                        "   ·   "+apps.size+tr(" منبع"," sources")
                }
                Text(hint.fa(),color=sub,style=MaterialTheme.typography.bodySmall)
            }
            Box(Modifier.size(90.dp),contentAlignment=Alignment.Center) {
                Canvas(Modifier.matchParentSize().padding(6.dp)) {
                    val track=Stroke(9.dp.toPx(),cap=StrokeCap.Round)
                    drawCircle(Color.White.copy(alpha=.11f),style=track)
                    if(all>0) {
                        val gap=if(wifi>0 && mobile>0) minOf(12f,180f*fraction,180f*(1f-fraction)) else 0f
                        if(mobile>0) drawArc(mint,-90f+gap/2,360*fraction-gap,false,style=track)
                        if(wifi>0) drawArc(blue,-90f+360*fraction+gap/2,360*(1-fraction)-gap,false,style=track)
                    }
                }
                Icon(Icons.Outlined.DataUsage,null,tint=Color.White,modifier=Modifier.size(31.dp))
            }
        }
        HorizontalDivider(color=Color.White.copy(alpha=.15f))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            listOf(Triple(tr("دادهٔ موبایل","Mobile"),mobile,mint),
                Triple(tr("وای‌فای","Wi-Fi"),wifi,blue)).forEach { (label,n,tint) ->
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                        Box(Modifier.size(8.dp).background(tint,CircleShape))
                        Text(label,color=sub,style=MaterialTheme.typography.labelMedium)
                    }
                    Text(if(report?.complete==true)humanBytes(n) else "—",color=Color.White,
                        fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable internal fun SplitNumbers(split:Split?) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        listOf(tr("گوشی","Phone") to split?.host,tr("اشتراک اینترنت","Tethered") to split?.shared)
            .forEach { (title,value) ->
                Column(Modifier.weight(1f)) {
                    Text(title,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value?.let(::humanBytes) ?: "—",fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleMedium)
                }
            }
    }
    if(split!=null && split.shared==null) Text(tr("هنوز ردیف جداگانه‌ای برای اشتراک گزارش نشده است.","No separate tethering entry reported yet."),
        color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
}

@Composable internal fun SharingEntry(state:MonitorUiState, open:()->Unit) {
    val active by shield.collectAsState()
    SurfacePanel(Modifier.fillMaxWidth().clickable(onClick=open)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Glyph(Icons.Outlined.WifiTethering)
            Column(Modifier.weight(1f)) {
                Text(tr("هات‌اسپات و فایروال","Hotspot & firewall"),fontWeight=FontWeight.Bold)
                Text(if(active.running)tr("فایروال روشن است","Firewall on") else tr("فایروال خاموش است","Firewall off"),
                    style=MaterialTheme.typography.bodySmall,color=if(active.running)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(if(Lang.english) Icons.Outlined.ChevronRight else Icons.Outlined.ChevronLeft,null)
        }
        if(state.report?.complete==true) SplitNumbers(state.report.split())
    }
}

@Composable internal fun ShareAlertPanel(state:MonitorUiState,open:()->Unit) {
    val c=androidx.compose.ui.platform.LocalContext.current
    val limit=ShieldPlan.read(c).budget
    val level=budgetLevel(state.report.split()?.shared,limit)
    val change=state.changes?.get(TETHER_UID)
    val spike=change!=null && (change.rx+change.tx>=state.thresholdMiB*MIB || Watch.highSend(change.tx,change.rx))
    val risk=level>0 || spike || state.anomalies.any { it.uid==TETHER_UID }
    SurfacePanel(Modifier.fillMaxWidth().clickable(onClick=open)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Glyph(Icons.Outlined.WifiTethering,if(risk)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(tr("پایش اشتراک اینترنت","Sharing watch"),fontWeight=FontWeight.Bold)
                Text(state.report.split()?.shared?.let(::humanBytes) ?: tr("آمار جداگانه موجود نیست","No separate reading"),
                    style=MaterialTheme.typography.bodySmall)
            }
        }
        if (level>0) Text(tr("مصرف به $level٪ سقف روزانه رسید.","Reached $level% of the daily limit.").fa(),color=MaterialTheme.colorScheme.error)
        if (spike && change!=null) Text(tr("افزایش از ثبت قبلی  ","Increase since last reading  ")+humanBytes(change.rx+change.tx),color=MaterialTheme.colorScheme.error)
        Text(tr("مدیریت دسترسی و سقف مصرف","Manage access and limits"),color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.labelLarge)
    }
}
