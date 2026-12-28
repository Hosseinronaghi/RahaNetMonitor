package ir.raha.netmonitor

import android.app.Application
import android.content.Context

object Lang { @Volatile var english=false }
fun tr(fa:String,en:String)=if(Lang.english)en else fa
class RahaApplication: Application(){
    override fun onCreate(){
        super.onCreate()
        Lang.english=getSharedPreferences("raha_appearance",Context.MODE_PRIVATE).getBoolean("english",false)
    }
}
