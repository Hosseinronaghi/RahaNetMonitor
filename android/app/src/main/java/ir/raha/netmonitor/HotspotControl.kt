package ir.raha.netmonitor

import android.content.Context
import android.content.Intent
import android.net.TetheringManager
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi

internal fun Context.sharingSettings() {
    for (action in listOf("android.settings.TETHER_SETTINGS",Settings.ACTION_WIRELESS_SETTINGS,Settings.ACTION_SETTINGS)) {
        if(runCatching { startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
}

internal fun observeSharing(c:Context, changed:(Boolean?)->Unit):()->Unit {
    if(Build.VERSION.SDK_INT>=36) {
        try { return observeWifi(c,changed) } catch (_:RuntimeException) { /* OEM restriction */ }
    }
    changed(null)
    return {}
}

@RequiresApi(36)
private fun observeWifi(c:Context, changed:(Boolean?)->Unit):()->Unit {
    val manager=requireNotNull(c.getSystemService(TetheringManager::class.java))
    val callback=object:TetheringManager.TetheringEventCallback {
        override fun onTetheredInterfacesChanged(interfaces:Set<android.net.TetheringInterface>) {
            changed(interfaces.any { it.type==TetheringManager.TETHERING_WIFI })
        }
    }
    manager.registerTetheringEventCallback(c.mainExecutor,callback)
    return { runCatching { manager.unregisterTetheringEventCallback(callback) } }
}

internal interface ShareRequest {
    fun start(result:(Boolean)->Unit)
    fun stop(result:(Boolean)->Unit)
}

// Stop only the request made by this app. No global tethering controls or hidden APIs.
@RequiresApi(36)
internal class WifiRequest(c:Context):ShareRequest {
    private val manager=requireNotNull(c.getSystemService(TetheringManager::class.java))
    private val executor=c.mainExecutor
    private val request=TetheringManager.TetheringRequest.Builder(TetheringManager.TETHERING_WIFI).build()
    private var cancelled=false
    private var started=false
    override fun start(result:(Boolean)->Unit) {
        try {
            manager.startTethering(request,executor,object:TetheringManager.StartTetheringCallback {
                override fun onTetheringFailed(error:Int) { if(!cancelled) result(false) }
                override fun onTetheringStarted() {
                    started=true
                    if(cancelled) stop {} else result(true)
                }
            })
        } catch (_:RuntimeException) { result(false) }
    }
    override fun stop(result:(Boolean)->Unit) {
        cancelled=true
        if(!started) { result(false); return }
        started=false
        try {
            manager.stopTethering(request,executor,object:TetheringManager.StopTetheringCallback {
                override fun onStopTetheringSucceeded() = result(true)
                override fun onStopTetheringFailed(error:Int) = result(false)
            })
        } catch (_:RuntimeException) { result(false) }
    }
}
