package ir.raha.netmonitor

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

private val hotspot=MutableStateFlow<Boolean?>(null)
private fun begin(c:Context,manage:Boolean) {
    if(shield.value.running) return
    try {
        c.startForegroundService(Intent(c,ShieldService::class.java).setAction("start").putExtra("manage",manage))
    } catch(_:Exception) {
        shield.value=ShieldStatus(note=tr("شروع ممکن نشد. برنامه را باز نگه دارید.","Could not start. Keep the app open."))
    }
}

@Composable internal fun SharingAutomation() {
    val c=LocalContext.current
    val owner=LocalLifecycleOwner.current
    DisposableEffect(owner) {
        var unregister:(()->Unit)?=null
        var resumed=false
        val observer=LifecycleEventObserver { _,event ->
            if(event==Lifecycle.Event.ON_RESUME) {
                resumed=true
                unregister=observeSharing(c) { value ->
                    if(resumed) {
                        val rising=hotspot.value==false && value==true
                        hotspot.value=value
                        if(rising && !shield.value.running) {
                            val plan=ShieldPlan.read(c)
                            if(plan.autoStart && plan.valid && runCatching { VpnService.prepare(c)==null }.getOrDefault(false)) begin(c,false)
                        }
                    }
                }
            }
            if(event==Lifecycle.Event.ON_PAUSE) {
                resumed=false
                unregister?.invoke()
                unregister=null
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { resumed=false; unregister?.invoke();owner.lifecycle.removeObserver(observer) }
    }
}

@Composable internal fun AppGlyph(app:AppTraffic) {
    val c=LocalContext.current
    val pkg=app.packageIds.singleOrNull()
    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null,pkg) {
        value=if(pkg==null)null else withContext(Dispatchers.IO) {
            runCatching { c.packageManager.getApplicationIcon(pkg).toBitmap(112,112).asImageBitmap() }.getOrNull()
        }
    }
    image?.let { Image(it,null,Modifier.size(40.dp)) } ?: Glyph(
        if(app.uid==TETHER_UID)Icons.Outlined.WifiTethering else Icons.Outlined.Apps)
}

private fun Rule.label()=when(this){
    Rule.ALL -> tr("همهٔ برنامه‌ها","Block all")
    Rule.BLOCK -> tr("مسدودها","Block list")
    Rule.EXCEPT -> tr("مجازها","Allow list")
}

@Composable private fun PackagePicker(state:MonitorUiState, initial:Set<String>, save:(Set<String>)->Unit, close:()->Unit) {
    val c=LocalContext.current
    var search by rememberSaveable { mutableStateOf("") }
    var chosen by remember { mutableStateOf(initial) }
    val entries by produceState<List<Pair<String,String>>?>(null,state.report) {
        value=withContext(Dispatchers.IO) {
            val pm=c.packageManager
            val known=state.report?.apps.orEmpty().flatMap { it.packageIds }+initial
            val visible=runCatching { pm.queryIntentActivities(Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER),0).map { it.activityInfo.packageName } }.getOrDefault(emptyList())
            (known+visible).distinct().filter { it!=c.packageName }.map { pkg ->
                val label=runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString() }.getOrDefault(pkg)
                pkg to label
            }.sortedWith(compareByDescending<Pair<String,String>> { it.first in initial }.thenBy { it.second.lowercase() })
        }
    }
    AlertDialog(onDismissRequest=close,title={Text(tr("انتخاب برنامه‌ها","Select apps"))},
        text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(search,{search=it},label={Text(tr("جست‌وجو","Search"))},modifier=Modifier.fillMaxWidth(),singleLine=true)
                if(entries==null) LinearProgressIndicator(Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max=330.dp)) {
                    items(entries.orEmpty().filter { it.first.contains(search,true)||it.second.contains(search,true) },key={it.first}) { (pkg,label) ->
                        Row(Modifier.fillMaxWidth().clickable { chosen=if(pkg in chosen) chosen-pkg else chosen+pkg }
                            .padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            Checkbox(pkg in chosen,null)
                            Column(Modifier.weight(1f)) {
                                Text(label,style=MaterialTheme.typography.bodyMedium)
                                Text(pkg,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton={TextButton(onClick={save(chosen)}) { Text(tr("ذخیره","Save")+"  ("+chosen.size.toString().fa()+")") }},
        dismissButton={TextButton(onClick=close){Text(tr("انصراف","Cancel"))}})
}

@Composable private fun OptionSwitch(label:String, value:Boolean, enabled:Boolean, update:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
        Switch(value,update,enabled=enabled)
    }
}

@Composable private fun LimitField(title:String,num:Int,max:Int,enabled:Boolean,save:(Int)->Unit) {
    var shown by remember(num) { mutableStateOf(if(num==0)"" else num.toString()) }
    OutlinedTextField(value=shown,onValueChange={ raw ->
        val digits=raw.mapNotNull{it.digitToIntOrNull()}.joinToString("")
        if(digits.isEmpty()) { shown=""; save(0) }
        else digits.toIntOrNull()?.takeIf { it<=max }?.let { shown=digits; save(it) }
    },label={Text(title)},singleLine=true,enabled=enabled,modifier=Modifier.fillMaxWidth(),
        placeholder={Text(tr("بدون محدودیت","No limit"))},shape=RoundedCornerShape(15.dp),
        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
}

@Composable private fun SessionHistory(version:Boolean) {
    val c=LocalContext.current
    val prefs=ShieldPlan.prefs(c)
    var records by remember(version) { mutableStateOf(prefs.getString("sessions","").orEmpty().lines().filter { it.isNotBlank() }) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    if(records.isEmpty())return
    SurfacePanel {
        TextButton(onClick={expanded=!expanded}){Text(tr("جلسه‌های اخیر","Recent sessions")+"  ·  "+records.size.toString().fa())}
        if(expanded) {
            records.forEach { row ->
                val v=row.split('|')
                if(v.size==5) {
                    val date=DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(v[0].toLong()))
                    Text(date.fa()+"   ·   "+Rule.valueOf(v[4]).label(),fontWeight=FontWeight.Bold,style=MaterialTheme.typography.bodyMedium)
                    Text((v[1].toLong()/1000).toString().fa()+tr(" ثانیه   ·   "," s   ·   ")+humanBytes(v[2].toLong())+
                        "   ·   "+v[3].fa()+tr(" بسته"," packets"),style=MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                }
            }
            TextButton(onClick={prefs.edit().remove("sessions").apply();records=emptyList()}) { Text(tr("پاک کردن سابقهٔ فایروال","Clear firewall history")) }
        }
    }
}

@Composable internal fun SharingScreen(state:MonitorUiState,pad:PaddingValues,permission:()->Unit) {
    val c=LocalContext.current
    val live by shield.collectAsState()
    val wifi by hotspot.collectAsState()
    var plan by remember { mutableStateOf(ShieldPlan.read(c)) }
    fun set(next:ShieldPlan) { plan=next;next.save(c) }
    var picker by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var pending by rememberSaveable { mutableStateOf(false) }
    val consent=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if(result.resultCode==Activity.RESULT_OK && runCatching { VpnService.prepare(c)==null }.getOrDefault(false)) begin(c,pending)
        else shield.value=ShieldStatus(note=tr("مجوز تأیید نشد. فایروال خاموش است.","No consent. Firewall off."))
    }
    val notifications=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    if(picker) PackagePicker(state,plan.packages,{set(plan.copy(packages=it));picker=false},{picker=false})
    confirm?.let { manage ->
        AlertDialog(onDismissRequest={confirm=null},title={Text(if(manage)tr("شروع اشتراک و فایروال؟","Start sharing and firewall?")else tr("شروع فایروال؟","Start firewall?"))},
            text={Text(plan.rule.label()+"\n"+tr("این VPN محلی روی وای‌فای و موبایل گوشی اثر می‌گذارد و جای VPN فعال را می‌گیرد. با قطع فایروال، برنامه‌ها دوباره به شبکه دسترسی دارند. ترافیک دستگاه مقصد را پس از شروع بررسی کنید.",
                "This local VPN filters phone apps on Wi-Fi and mobile and replaces an active VPN. Access resumes when the firewall stops. Verify the receiving device after starting.")+
                if(manage)tr("\nهات‌اسپات با تنظیمات فعلی گوشی روشن می‌شود.","\nUses the phone’s current hotspot settings.") else "")},
            confirmButton={Button(onClick={
                pending=manage;confirm=null
                try { val vpn=VpnService.prepare(c);if(vpn!=null)consent.launch(vpn) else begin(c,manage) }
                catch(_:Exception){shield.value=ShieldStatus(note=tr("VPN در دسترس نیست.","VPN unavailable."))}
            }){Text(tr("شروع","Start"))}},
            dismissButton={TextButton(onClick={confirm=null}){Text(tr("انصراف","Cancel"))}})
    }
    var tick by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(live.deadline) {
        while(live.deadline>0) { tick=SystemClock.elapsedRealtime();kotlinx.coroutines.delay(1000) }
    }
    val editable=!live.running
    val split=state.report.split()
    val shared=if(state.permission && live.sampledAt>(state.report?.capturedAt?:0L))live.shared else split?.shared
    val level=budgetLevel(shared,plan.budget)
    val compatible=Build.VERSION.SDK_INT>=36
    LazyColumn(Modifier.fillMaxSize().padding(pad).testTag("screen_sharing"),
        contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Glyph(Icons.Outlined.WifiTethering)
                Column(Modifier.weight(1f)) {
                    Text(tr("هات‌اسپات","Hotspot"),style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                    Text(when(wifi) {
                        true -> tr("اشتراک وای‌فای روشن است","Wi-Fi sharing on")
                        false -> tr("اشتراک وای‌فای خاموش است","Wi-Fi sharing off")
                        null -> tr("وضعیت را در تنظیمات ببینید","Check status in Android settings")
                    },style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick={c.sharingSettings()}) {Icon(Icons.Outlined.OpenInNew,tr("تنظیمات هات‌اسپات","Hotspot settings"))}
            }
        }
        item {
            SurfacePanel {
                SectionCaption(tr("مصرف امروز","Today's usage"),tr("مجموع اشتراک وای‌فای، USB و بلوتوث","Wi-Fi, USB and Bluetooth tethering combined"))
                SplitNumbers(split?.copy(shared=shared))
                if(plan.budget>0) {
                    if(shared!=null) {
                        LinearProgressIndicator(progress={ (shared.toFloat()/(plan.budget*MIB)).coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth())
                        Text(humanBytes(shared)+tr(" از "," of ")+humanBytes(plan.budget*MIB),color=if(level>0)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    } else Text(tr("تا دریافت آمار اشتراک، کنترل حجم ممکن نیست.","Quota checks need a tethering reading."),color=MaterialTheme.colorScheme.error)
                }
                if(!state.permission) TextButton(onClick=permission){Text(tr("فعال کردن آمار مصرف","Enable usage access"))}
            }
        }
        item {
            SurfacePanel {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Glyph(Icons.Outlined.Shield)
                    Column(Modifier.weight(1f)) {
                        Text(tr("فایروال گوشی","Phone firewall"),fontWeight=FontWeight.Bold)
                        Text(when {
                            live.starting -> tr("در انتظار پاسخ اندروید","Waiting for Android")
                            live.managed -> tr("فعال با اشتراک مدیریت‌شده","On with managed hotspot")
                            live.running -> tr("فعال","Active")
                            else -> tr("خاموش","Off")
                        },color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.labelLarge)
                    }
                }
                if(live.note.isNotBlank()) Notice(live.note,true)
                if(live.running) {
                    Text(tr("مسدودشده  ","Blocked  ")+humanBytes(live.bytes)+"   ·   "+live.packets.toString().fa()+tr(" بسته"," packets"))
                    if(live.deadline>0) {
                        val seconds=((live.deadline-tick+999)/1000).coerceAtLeast(0L)
                        Text(tr("زمان مانده  ","Time left  ")+(seconds/60).toString().fa()+"∶"+(seconds%60).toString().padStart(2,'0').fa())
                    }
                    Button(onClick={c.stopService(Intent(c,ShieldService::class.java))},modifier=Modifier.fillMaxWidth(),
                        colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.error)) { Text(tr("پایان جلسه","End session")) }
                } else {
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Rule.entries.forEach { r ->
                            FilterChip(selected=r==plan.rule,onClick={set(plan.copy(rule=r))},
                                modifier=Modifier.testTag("rule_"+r.name),label={Text(r.label())})
                        }
                    }
                    Text(when(plan.rule) {
                        Rule.ALL -> tr("مسدودسازی همهٔ برنامه‌هایی که از VPN عبور می‌کنند.","Drop all phone traffic routed into the VPN.")
                        Rule.BLOCK -> tr("فقط برنامه‌های انتخابی مسدود می‌شوند.","Only selected apps are blocked.")
                        Rule.EXCEPT -> tr("فقط برنامه‌های انتخابی خارج از فایروال می‌مانند.","Only selected apps bypass the firewall.")
                    },style=MaterialTheme.typography.bodySmall)
                    if(plan.rule!=Rule.ALL) {
                        OutlinedButton(onClick={picker=true},modifier=Modifier.fillMaxWidth()) {Text(tr("انتخاب برنامه‌ها","Select apps")+"  ·  "+plan.packages.size.toString().fa())}
                        Text(tr("انتخاب‌ها در هر دو فهرست یکسان‌اند. برنامه‌های با UID مشترک با هم کنترل می‌شوند.","Both modes reuse the selection. Shared UID apps are filtered together."),style=MaterialTheme.typography.labelSmall)
                    }
                    Button(onClick={confirm=false},enabled=plan.valid,modifier=Modifier.fillMaxWidth().testTag("start_manual").heightIn(min=50.dp)) {
                        Text(tr("شروع فایروال","Start firewall"))
                    }
                    if(compatible && wifi==false) OutlinedButton(onClick={confirm=true},
                        enabled=plan.valid && (plan.budget==0 || (state.permission && level<100)),modifier=Modifier.fillMaxWidth()) {
                        Text(tr("روشن کردن هات‌اسپات با فایروال","Start hotspot with firewall"))
                    }
                }
            }
        }
        item {
            SurfacePanel {
                SectionCaption(tr("محدودیت‌ها","Limits"),tr("خالی یا صفر یعنی بدون محدودیت","Empty or zero means unlimited"))
                LimitField(tr("سقف روزانهٔ اشتراک (MiB)","Daily tethering limit (MiB)"),plan.budget,1048576,editable) { set(plan.copy(budget=it)) }
                LimitField(tr("مدت جلسه (۱ تا ۱۴۴۰ دقیقه)","Duration (1–1440 min)"),plan.minutes,1440,editable) { set(plan.copy(minutes=it)) }
                Text(tr("در حالت دستی، تایمر فقط فایروال را خاموش می‌کند. توقف اشتراک با زمان یا حجم فقط برای جلسه‌ای درخواست می‌شود که رها شروع کرده باشد. آمار اندروید ممکن است تأخیر داشته باشد.",
                    "Manual timer stops only the firewall. Time and usage limits request a hotspot stop only for sessions started here. Android readings can lag."),style=MaterialTheme.typography.bodySmall)
                if(compatible) {
                    OptionSwitch(tr("شروع با روشن شدن هات‌اسپات در برنامهٔ باز، پس از مجوز VPN","Start on hotspot activation while open after VPN approval"),plan.autoStart,editable){set(plan.copy(autoStart=it))}
                    OptionSwitch(tr("پایان فایروال با خاموش شدن هات‌اسپات","End firewall when hotspot stops"),plan.autoStop,editable){set(plan.copy(autoStop=it))}
                } else Text(tr("کنترل خودکار هات‌اسپات به اندروید ۱۶ به بالا نیاز دارد.","Hotspot automation needs Android 16+."),style=MaterialTheme.typography.labelMedium)
                if(!state.backgroundEnabled)Text(tr("برای هشدار خارج از جلسه، پایش پس‌زمینه را از تنظیمات فعال کنید.","For alerts outside sessions, turn on background monitoring."),style=MaterialTheme.typography.bodySmall)
                if(Build.VERSION.SDK_INT>=33 && !c.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()) {
                    TextButton(onClick={notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)}) {Text(tr("فعال کردن اعلان","Enable notifications"))}
                }
            }
        }
        item { GuestPanel(state) }
        item { SessionHistory(live.running) }
    }
}
