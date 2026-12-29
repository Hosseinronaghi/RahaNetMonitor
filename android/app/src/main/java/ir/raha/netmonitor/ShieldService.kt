package ir.raha.netmonitor

import android.app.*
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.*
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.system.*
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.atomic.AtomicLong

internal data class ShieldStatus(
    val running:Boolean=false, val managed:Boolean=false, val starting:Boolean=false,
    val deadline:Long=0, val bytes:Long=0, val packets:Long=0, val note:String="",
    val shared:Long?=null, val sampledAt:Long=0
)

internal val shield=MutableStateFlow(ShieldStatus())
internal const val OPEN_SHIELD="ir.raha.netmonitor.SHOW_SHIELD"

private fun launcher(c:Context)=PendingIntent.getActivity(c,21,
    Intent(c,MainActivity::class.java).setAction(OPEN_SHIELD)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

// Android binds an active VPN. stopService alone leaves its descriptor open
// while the system retains the binding. Send the same explicit stop action
// from the tile, notification and UI, closing the TUN before stopSelf().
private const val END_SESSION="ir.raha.netmonitor.END_SESSION"
private fun stopAction(c:Context)=PendingIntent.getService(c,22,
    Intent(c,ShieldService::class.java).setAction(END_SESSION),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

internal fun endSession(c:Context) {
    if(shield.value.running) stopAction(c).send()
}

class ShieldTile:TileService(){
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply { state=if(shield.value.running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE; updateTile() }
    }
    override fun onClick(){
        super.onClick()
        if(shield.value.running) endSession(this)
        else if(Build.VERSION.SDK_INT>=34) startActivityAndCollapse(launcher(this))
        else openLegacyTile()
    }
    // The PendingIntent overload was added in 34. Earlier systems only accept Intent.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun openLegacyTile() {
        if (Build.VERSION.SDK_INT>=34) return
        startActivityAndCollapse(Intent(this,MainActivity::class.java).setAction(OPEN_SHIELD)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    }
}

/** No remote gateway. Discard only packets routed into our own TUN, retaining totals only. */
class ShieldService:VpnService() {
    private var tun:ParcelFileDescriptor?=null
    private var job:Job?=null
    private var request:ShareRequest?=null
    private var unregister:(()->Unit)?=null
    private var started=0L
    private var bytes=AtomicLong()
    private var packets=AtomicLong()
    private var plan=ShieldPlan()
    private var generation=0

    private fun refreshTile() {
        runCatching { TileService.requestListeningState(this,android.content.ComponentName(this,ShieldTile::class.java)) }
    }
    private fun foreground() {
        val channel="raha_shield"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel,tr("فایروال محلی","Local firewall"),NotificationManager.IMPORTANCE_LOW))
        val stop=stopAction(this)
        startForeground(1203,NotificationCompat.Builder(this,channel)
            .setSmallIcon(R.drawable.ic_shield).setOngoing(true).setContentIntent(launcher(this))
            .setContentTitle(tr("فایروال رها","Raha firewall"))
            .setContentText(tr("کنترل ارتباط برنامه‌های گوشی","Filtering phone apps locally"))
            .addAction(0,tr("پایان جلسه","End session"),stop).build())
    }

    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action==END_SESSION) { finishSession(); return START_NOT_STICKY }
        if(intent?.action!="start") { if(tun==null)stopSelf(); return START_NOT_STICKY }
        if(tun!=null) return START_NOT_STICKY
        val managed=intent.getBooleanExtra("manage",false)
        try {
            foreground()
            plan=ShieldPlan.read(this)
            require(plan.valid && prepare(this)==null)
            require(!managed || Build.VERSION.SDK_INT>=36)
            val builder=Builder().setSession("Raha Net Monitor").setMtu(1500).setBlocking(false)
                .addAddress("10.78.0.1",32).addAddress("fd77:7261:6862::1",128)
                .addRoute("0.0.0.0",0).addRoute("::",0)
                .addDnsServer("10.78.0.2").addDnsServer("fd77:7261:6862::2")
            if(plan.rule!=Rule.ALL) for(pkg in plan.packages) {
                if(plan.blocks(pkg)) builder.addAllowedApplication(pkg)
                else builder.addDisallowedApplication(pkg)
            }
            val fd=requireNotNull(builder.establish())
            tun=fd
            started=SystemClock.elapsedRealtime()
            packets=AtomicLong()
            bytes=AtomicLong()
            val until=if(plan.minutes==0) 0L else started+plan.minutes*60000L
            val id=++generation
            shield.value=ShieldStatus(running=true,starting=managed,deadline=until)
            refreshTile()
            val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
            job=scope.coroutineContext[Job]
            val count=packets
            val size=bytes
            scope.launch(Dispatchers.IO) {
                try { drain(fd,count,size) }
                catch(_:Exception) {
                    withContext(Dispatchers.Main) {
                        if(id==generation)finishSession(tr("تونل متوقف شد. اتصال گوشی را بررسی کنید.","Tunnel stopped. Check phone connectivity."))
                    }
                }
            }
            scope.launch {
                while(isActive && id==generation) {
                    val now=SystemClock.elapsedRealtime()
                    if(until!=0L && now>=until) {
                        finishSession(tr("زمان جلسه به پایان رسید.","Session timer expired."))
                        break
                    }
                    if(shield.value.starting && now-started>45000L) {
                        finishSession(tr("پاسخ سیستم دریافت نشد. هات‌اسپات را بررسی کنید.","No system response. Check hotspot settings."))
                        break
                    }
                    shield.value=shield.value.copy(bytes=size.get(),packets=count.get())
                    delay(1000)
                }
            }
            if(plan.autoStop || managed) {
                var seen=false
                unregister=observeSharing(this) { active ->
                    if(active==true) seen=true
                    if(active==false && seen && id==generation) {
                        request=null
                        finishSession(tr("هات‌اسپات خاموش شد.","Hotspot turned off."))
                    }
                }
            }
            scope.launch {
                if(!managed && plan.budget==0) return@launch
                val stats=Stats(applicationContext)
                do {
                    val reading=if(plan.budget==0) null else withContext(Dispatchers.IO) {
                        runCatching { stats.today(onlySharing=true) }.getOrNull()
                    }
                    if(id!=generation) return@launch
                    val total=reading.split()?.shared
                    if(reading?.complete==true) {
                        shield.value=shield.value.copy(shared=total,sampledAt=reading.capturedAt)
                        runCatching { SharingAlerts.check(applicationContext,reading,null) }
                    }
                    if(managed && plan.budget>0) {
                        if(reading?.complete!=true) {
                            finishSession(tr("دسترسی به آمار کامل برای کنترل سقف لازم است.","Usage access and complete readings required for quota."))
                            return@launch
                        }
                        if(budgetLevel(total,plan.budget)==100) {
                            finishSession(tr("سقف روزانهٔ اشتراک تکمیل شد.","Sharing budget reached."))
                            return@launch
                        }
                    }
                    if(managed && request==null && Build.VERSION.SDK_INT>=36) {
                        val wifi=runCatching { WifiRequest(applicationContext) }.getOrNull()
                        if(wifi==null) { finishSession(unavailable()); return@launch }
                        request=wifi
                        wifi.start { ok ->
                            if(id==generation) {
                                if(ok) shield.value=shield.value.copy(managed=true,starting=false)
                                else finishSession(unavailable())
                            }
                        }
                    }
                    delay(60000L)
                } while(isActive && plan.budget>0)
            }
        } catch(_:Exception) {
            finishSession(tr("شروع ناموفق بود. مجوز VPN و برنامه‌های انتخابی را بررسی کنید.","Could not start. Check VPN permission and selected packages."))
        }
        return START_NOT_STICKY
    }
    private fun unavailable()=tr("سیستم اجازهٔ شروع نداد. از تنظیمات هات‌اسپات و حالت دستی استفاده کنید.",
        "Android declined the request. Use hotspot settings and manual mode.")

    private suspend fun drain(fd:ParcelFileDescriptor, hits:AtomicLong, sum:AtomicLong) {
        val buffer=ByteArray(32768)
        val polls=arrayOf(StructPollfd().apply {
            this.fd=fd.fileDescriptor
            events=OsConstants.POLLIN.toShort()
        })
        while(currentCoroutineContext().isActive) {
            try {
                polls[0].revents=0
                if(Os.poll(polls,5000)==0) continue
                if(!currentCoroutineContext().isActive) return
                check((polls[0].revents.toInt() and OsConstants.POLLIN)!=0)
                val n=Os.read(fd.fileDescriptor,buffer,0,buffer.size)
                check(n>0)
                hits.incrementAndGet()
                sum.addAndGet(n.toLong())
            } catch(e:ErrnoException) {
                if(e.errno!=OsConstants.EINTR && e.errno!=OsConstants.EAGAIN) throw e
            }
        }
    }
    private fun finishSession(reason:String="") {
        val id=++generation
        job?.cancel()
        job=null
        unregister?.invoke()
        unregister=null
        runCatching { tun?.close() }
        tun=null
        val prefs=ShieldPlan.prefs(this)
        if(started!=0L) {
            val row=listOf(System.currentTimeMillis(),SystemClock.elapsedRealtime()-started,
                bytes.get(),packets.get(),plan.rule.name).joinToString("|")
            val history=prefs.getString("sessions","").orEmpty().lines().filter { it.isNotBlank() }
            prefs.edit().putString("sessions",(listOf(row)+history).take(50).joinToString("\n")).apply()
            started=0L
        }
        shield.value=ShieldStatus(note=reason)
        if(reason.isNotBlank()) runCatching {
            BackgroundMonitor.alert(applicationContext,tr("پایان فایروال","Firewall ended"),reason,-51)
        }
        val owned=request
        request=null
        owned?.stop { ok ->
            if(!ok && generation==id && !shield.value.running) {
                val warning=tr("خاموشی هات‌اسپات تأیید نشد. تنظیمات را بررسی کنید.","Hotspot stop unconfirmed. Check system settings.")
                shield.value=ShieldStatus(note=warning)
                runCatching { BackgroundMonitor.alert(applicationContext,"Raha Net Monitor",warning,-52) }
            }
        }
        refreshTile()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onRevoke() {
        Handler(Looper.getMainLooper()).post { if(tun!=null) finishSession(tr("مجوز VPN لغو شد. فایروال خاموش است.","VPN revoked. Firewall off.")) }
    }
    override fun onDestroy() {
        if(tun!=null) finishSession()
        super.onDestroy()
    }
}
