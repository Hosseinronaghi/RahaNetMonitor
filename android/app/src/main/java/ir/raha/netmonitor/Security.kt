package ir.raha.netmonitor

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest

private fun Context.openSafe(action:String,uri:String?=null) {
    try {startActivity(Intent(action,uri?.let {Uri.parse(it)}))}
    catch (_:Exception){Toast.makeText(this,tr("این بخش روی دستگاه در دسترس نیست.", "Unavailable on this device."),Toast.LENGTH_SHORT).show()}
}

@Composable internal fun DeviceProtection() {
    val ctx=LocalContext.current
    var details by remember { mutableStateOf(tr("در حال بررسی…", "Checking…")) }
    var serial by remember { mutableIntStateOf(0) }
    LaunchedEffect(serial){
        details=withContext(Dispatchers.IO){
            val lock=runCatching {if(requireNotNull(ctx.getSystemService(KeyguardManager::class.java)).isDeviceSecure) tr("فعال", "On") else tr("غیرفعال • قفل دستگاه را بررسی کنید", "Off • check screen lock")}.getOrDefault(tr("دسترسی محدود", "Restricted"))
            val network=runCatching {
                val cm=requireNotNull(ctx.getSystemService(ConnectivityManager::class.java))
                val caps=cm.getNetworkCapabilities(cm.activeNetwork)
                val vpn=when(caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN)){true->tr("فعال", "On");false->tr("در شبکهٔ جاری دیده نشد", "Not seen on current network");null->tr("شبکه در دسترس نیست", "Network unavailable")}
                tr("VPN   $vpn\nپروکسی پیش‌فرض   ", "VPN   $vpn\nDefault proxy   ")+if(cm.defaultProxy==null)tr("ثبت نشده", "Not set") else tr("تنظیم شده", "Configured")
            }.getOrDefault(tr("وضعیت شبکه در دسترس نیست", "Network status unavailable"))
            tr("قفل ایمن   $lock\nوصلهٔ امنیتی   ${Build.VERSION.SECURITY_PATCH}\n$network", "Screen lock   $lock\nPatch   ${Build.VERSION.SECURITY_PATCH}\n$network")
        }
    }
    SurfacePanel{
        Text(tr("وضعیت دستگاه", "Device status"),style=MaterialTheme.typography.titleMedium)
        Text(details)
        Text(tr("وجود VPN یا پروکسی به‌تنهایی نشانهٔ خطر نیست. برای اسکن، در صورت نصب گوگل پلی از بخش Play Protect استفاده کنید.", "A VPN or proxy alone does not imply risk. To scan, open Play Protect in Google Play when available."),style=MaterialTheme.typography.bodySmall)
        TextButton(onClick={serial++}){Text(tr("بررسی دوباره", "Check again"))}
        TextButton(onClick={ctx.openSafe(Settings.ACTION_SECURITY_SETTINGS)}){Text(tr("تنظیمات امنیت دستگاه", "Device security settings"))}
        TextButton(onClick={
            val launch=ctx.packageManager.getLaunchIntentForPackage("com.android.vending")
            if(launch!=null)runCatching{ctx.startActivity(launch)} else ctx.openSafe(Settings.ACTION_SECURITY_SETTINGS)
        }){Text(tr("باز کردن فروشگاه برای بررسی Play Protect", "Open store for Play Protect"))}
    }
}

@Suppress("DEPRECATION")
private fun inspect(ctx:Context,pkg:String,uid:Int):String {
    val pm=ctx.packageManager
    val flag=if(Build.VERSION.SDK_INT>=28)PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    val data=pm.getPackageInfo(pkg,PackageManager.GET_PERMISSIONS or flag)
    if(data.applicationInfo?.uid!=uid)return tr("این بسته دیگر با شناسهٔ ثبت‌شده یکسان نیست.", "The package UID has changed.")
    val origin=runCatching {if(Build.VERSION.SDK_INT>=30)pm.getInstallSourceInfo(pkg).installingPackageName else pm.getInstallerPackageName(pkg)}.getOrNull()
    val certs=if(Build.VERSION.SDK_INT>=28)data.signingInfo?.apkContentsSigners else data.signatures
    val finger=certs?.joinToString("\n"){ cert->MessageDigest.getInstance("SHA-256").digest(cert.toByteArray()).joinToString(""){b->"%02X".format(b)} }.orEmpty()
    val watch=mapOf("RECORD_AUDIO" to tr("میکروفن", "Microphone"),"CAMERA" to tr("دوربین", "Camera"),"READ_SMS" to tr("پیامک", "SMS"),"READ_CONTACTS" to tr("مخاطبین", "Contacts"),"ACCESS_FINE_LOCATION" to tr("مکان دقیق", "Precise location"),"ACCESS_BACKGROUND_LOCATION" to tr("مکان پس‌زمینه", "Background location"),"READ_CALL_LOG" to tr("تماس‌ها", "Call history"))
    val granted=data.requestedPermissions?.mapIndexedNotNull {i,p->
        if(((data.requestedPermissionsFlags?.getOrNull(i)?:0) and android.content.pm.PackageInfo.REQUESTED_PERMISSION_GRANTED)!=0)p.removePrefix("android.permission.").takeIf { it in watch } else null
    }.orEmpty().sorted()
    val prefs=ctx.getSharedPreferences("raha_security",Context.MODE_PRIVATE)
    val key="$pkg:$uid:${data.firstInstallTime}"
    val old=prefs.getStringSet(key,null)
    val added=if(old==null)emptyList() else granted.filter{it !in old}
    prefs.edit().putStringSet(key,granted.toSet()).apply()
    val labels=granted.mapNotNull{watch[it]}.joinToString(", ")
    val changes=added.mapNotNull{watch[it]}.joinToString(", ")
    return tr("نصب‌کننده   ","Installer   ")+(origin?:tr("سیستم اعلام نکرده","Not reported"))+"\n"+
        tr("مجوزهای حساس قابل مشاهده   ","Visible sensitive permissions   ")+labels.ifBlank{tr("موردی دیده نشد","None seen")}+"\n"+
        (if(added.isEmpty())"" else tr("افزوده از بررسی قبلی   ","New since previous check   ")+changes+"\n")+
        tr("SHA-256 گواهی\n", "Signing certificate SHA-256\n")+finger.ifBlank{tr("در دسترس نیست", "Unavailable")}
}

@Composable internal fun PackageSecurity(app:AppTraffic) {
    val ctx=LocalContext.current
    PinButton(app)
    for(pkg in app.packageIds) key(pkg) {
        var show by remember { mutableStateOf(false) }
        var info by remember { mutableStateOf(tr("در حال بررسی…", "Checking…")) }
        OutlinedButton(onClick={show=!show}){Text(tr("هویت و مجوزها • $pkg", "App identity and permissions • $pkg"))}
        if(show) {
            LaunchedEffect(pkg) {
                info=withContext(Dispatchers.IO){runCatching{inspect(ctx,pkg,app.uid)}.getOrDefault(tr("اطلاعات بسته دیگر در دسترس نیست.", "Package details unavailable."))}
            }
            SurfacePanel {
                Text(info,style=MaterialTheme.typography.bodySmall)
                TextButton(onClick={ctx.openSafe(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,"package:$pkg")}){Text(tr("تنظیمات و دسترسی‌های برنامه", "App settings and permissions"))}
            }
        }
    }
}
