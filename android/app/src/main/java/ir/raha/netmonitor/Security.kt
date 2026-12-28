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
    catch (_:Exception){Toast.makeText(this,"این بخش روی دستگاه در دسترس نیست.",Toast.LENGTH_SHORT).show()}
}

@Composable internal fun DeviceProtection() {
    val ctx=LocalContext.current
    var details by remember { mutableStateOf("در حال بررسی…") }
    var serial by remember { mutableIntStateOf(0) }
    LaunchedEffect(serial){
        details=withContext(Dispatchers.IO){
            val lock=runCatching {if(requireNotNull(ctx.getSystemService(KeyguardManager::class.java)).isDeviceSecure) "فعال" else "غیرفعال • قفل دستگاه را بررسی کنید"}.getOrDefault("دسترسی محدود")
            val network=runCatching {
                val cm=requireNotNull(ctx.getSystemService(ConnectivityManager::class.java))
                val caps=cm.getNetworkCapabilities(cm.activeNetwork)
                val vpn=when(caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN)){true->"فعال";false->"در شبکهٔ جاری دیده نشد";null->"شبکه در دسترس نیست"}
                "VPN   $vpn\nپروکسی پیش‌فرض   "+if(cm.defaultProxy==null)"ثبت نشده" else "تنظیم شده"
            }.getOrDefault("وضعیت شبکه در دسترس نیست")
            "قفل ایمن   $lock\nوصلهٔ امنیتی   ${Build.VERSION.SECURITY_PATCH}\n$network"
        }
    }
    SurfacePanel{
        Text("وضعیت دستگاه",style=MaterialTheme.typography.titleMedium)
        Text(details)
        Text("وجود VPN یا پروکسی به‌تنهایی نشانهٔ خطر نیست. برای اسکن، در صورت نصب گوگل پلی از بخش Play Protect استفاده کنید.",style=MaterialTheme.typography.bodySmall)
        TextButton(onClick={serial++}){Text("بررسی دوباره")}
        TextButton(onClick={ctx.openSafe(Settings.ACTION_SECURITY_SETTINGS)}){Text("تنظیمات امنیت دستگاه")}
        TextButton(onClick={
            val launch=ctx.packageManager.getLaunchIntentForPackage("com.android.vending")
            if(launch!=null)runCatching{ctx.startActivity(launch)} else ctx.openSafe(Settings.ACTION_SECURITY_SETTINGS)
        }){Text("باز کردن فروشگاه برای بررسی Play Protect")}
    }
}

@Suppress("DEPRECATION")
private fun inspect(ctx:Context,pkg:String,uid:Int):String {
    val pm=ctx.packageManager
    val flag=if(Build.VERSION.SDK_INT>=28)PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    val data=pm.getPackageInfo(pkg,PackageManager.GET_PERMISSIONS or flag)
    if(data.applicationInfo?.uid!=uid)return "این بسته دیگر با شناسهٔ ثبت‌شده یکسان نیست."
    val origin=runCatching {if(Build.VERSION.SDK_INT>=30)pm.getInstallSourceInfo(pkg).installingPackageName else pm.getInstallerPackageName(pkg)}.getOrNull()
    val certs=if(Build.VERSION.SDK_INT>=28)data.signingInfo?.apkContentsSigners else data.signatures
    val finger=certs?.joinToString("\n"){ cert->MessageDigest.getInstance("SHA-256").digest(cert.toByteArray()).joinToString(""){b->"%02X".format(b)} }.orEmpty()
    val watch=mapOf("RECORD_AUDIO" to "میکروفن","CAMERA" to "دوربین","READ_SMS" to "پیامک","READ_CONTACTS" to "مخاطبین","ACCESS_FINE_LOCATION" to "مکان دقیق","ACCESS_BACKGROUND_LOCATION" to "مکان پس‌زمینه","READ_CALL_LOG" to "تماس‌ها")
    val granted=data.requestedPermissions?.mapIndexedNotNull {i,p->
        if(((data.requestedPermissionsFlags?.getOrNull(i)?:0) and android.content.pm.PackageInfo.REQUESTED_PERMISSION_GRANTED)!=0)watch[p.removePrefix("android.permission.")] else null
    }.orEmpty().sorted()
    val prefs=ctx.getSharedPreferences("raha_security",Context.MODE_PRIVATE)
    val key="$pkg:$uid:${data.firstInstallTime}"
    val old=prefs.getStringSet(key,null)
    val added=if(old==null)emptyList() else granted.filter{it !in old}
    prefs.edit().putStringSet(key,granted.toSet()).apply()
    return "نصب‌کننده   ${origin ?: "سیستم اعلام نکرده"}\nمجوزهای حساس قابل مشاهده   ${granted.joinToString("، ").ifBlank{"موردی دیده نشد"}}\n"+
        (if(added.isEmpty())"" else "افزوده از بررسی قبلی   ${added.joinToString("، ")}\n")+
        "SHA-256 گواهی\n"+finger.ifBlank{"در دسترس نیست"}
}

@Composable internal fun PackageSecurity(app:AppTraffic) {
    val ctx=LocalContext.current
    for(pkg in app.packageIds) key(pkg) {
        var show by remember { mutableStateOf(false) }
        var info by remember { mutableStateOf("در حال بررسی…") }
        OutlinedButton(onClick={show=!show}){Text("هویت و مجوزها • $pkg")}
        if(show) {
            LaunchedEffect(pkg) {
                info=withContext(Dispatchers.IO){runCatching{inspect(ctx,pkg,app.uid)}.getOrDefault("اطلاعات بسته دیگر در دسترس نیست.")}
            }
            SurfacePanel {
                Text(info,style=MaterialTheme.typography.bodySmall)
                TextButton(onClick={ctx.openSafe(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,"package:$pkg")}){Text("تنظیمات و دسترسی‌های برنامه")}
            }
        }
    }
}
