package ir.raha.netmonitor

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.text.DateFormat
import java.util.Date

class UsageWidget:AppWidgetProvider() {
    override fun onUpdate(context:Context,manager:AppWidgetManager,ids:IntArray){
        refresh(context)
    }
    companion object {
        fun refresh(context:Context,report:UsageReport?=null){
            val prefs=context.getSharedPreferences("raha_widget",Context.MODE_PRIVATE)
            if(report!=null && report.complete){
                prefs.edit().putLong("time",report.capturedAt).putLong("rx",report.apps.sumOf{it.rx})
                    .putLong("tx",report.apps.sumOf{it.tx}).apply()
            }
            val manager=AppWidgetManager.getInstance(context)?:return
            val ids=manager.getAppWidgetIds(ComponentName(context,UsageWidget::class.java))
            if(ids.isEmpty())return
            val view=RemoteViews(context.packageName,R.layout.usage_widget)
            val stamp=prefs.getLong("time",0)
            if(stamp>0){
                val date=DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(stamp))
                view.setTextViewText(R.id.widget_time,tr("رها • آخرین ثبت $date", "Raha • last reading $date"))
                view.setTextViewText(R.id.widget_bytes,"↓ "+humanBytes(prefs.getLong("rx",0))+"    ↑ "+humanBytes(prefs.getLong("tx",0)))
            }
            view.setOnClickPendingIntent(R.id.widget_open,PendingIntent.getActivity(context,1,Intent(context,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            manager.updateAppWidget(ids,view)
        }
    }
}
