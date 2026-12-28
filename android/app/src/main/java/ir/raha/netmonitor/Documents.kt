package ir.raha.netmonitor

import android.content.Context
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.text.TextPaint
import android.text.TextUtils
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal object Documents {
    private fun stamp(time: Long) = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toOffsetDateTime().toString()

    fun workbook(context: Context, days: List<DailyReport>, output: OutputStream) {
        require(days.isNotEmpty())
        ZipOutputStream(output.buffered()).use { zip ->
            val parts = mapOf("types" to "[Content_Types].xml", "root" to "_rels/.rels",
                "book" to "xl/workbook.xml", "sheet" to "xl/_rels/workbook.xml.rels")
            for ((key,path) in parts) {
                zip.putNextEntry(ZipEntry(path))
                context.assets.open("workbook/$key.xml").use { it.copyTo(zip) }
                zip.closeEntry()
            }
            zip.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            val xml = zip.bufferedWriter()
            xml.write("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" state="frozen"/></sheetView></sheetViews><cols><col min="1" max="3" width="35" customWidth="1"/><col min="4" max="12" width="21" customWidth="1"/></cols><sheetData>""")
            var count = 0
            fun row(vararg cells: Any?) {
                require(++count <= 1048576)
                xml.write("<row>")
                for (v in cells) when(v) {
                    null -> xml.write("<c/>")
                    is Number -> xml.write("<c><v>$v</v></c>")
                    else -> {
                        val value = v.toString().filter { it >= ' ' && it < '\uFFFE' }.take(32767)
                        xml.write("""<c t="inlineStr"><is><t>""")
                        xml.write(TextUtils.htmlEncode(value))
                        xml.write("</t></is></c>")
                    }
                }
                xml.write("</row>")
            }
            row("Recorded (local)", "App", "Packages", "UID", "Source", "RX bytes", "TX bytes", "Wi-Fi RX bytes",
                "Wi-Fi TX bytes", "Mobile RX bytes", "Mobile TX bytes", "Full-day query")
            for (day in days) for (a in day.apps)
                row(stamp(a.capturedAt),a.name,a.packageIds,a.uid,a.attribution,a.rx,a.tx,a.wifiRx,a.wifiTx,
                    a.mobileRx,a.mobileTx,if(a.capturedAt==day.end-1) "yes" else "no")
            xml.write("""</sheetData><autoFilter ref="A1:L$count"/></worksheet>""")
            xml.flush()
            zip.closeEntry()
        }
    }

    fun pdf(context: Context, days: List<DailyReport>, output: OutputStream) {
        require(days.isNotEmpty())
        val ink = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = context.resources.getFont(R.font.vazirmatn_regular)
        }
        val doc=PdfDocument()
        try {
            var number = 0
            for (day in days) for (batch in day.apps.chunked(24)) {
                val page = doc.startPage(PdfDocument.PageInfo.Builder(595,842,++number).create())
                fun text(s:String,x:Int,y:Int,size:Int=10,width:Int=526,teal:Boolean=false) {
                    ink.textSize = size.toFloat()
                    ink.color = if(teal) 0xff006c65.toInt() else 0xff16374b.toInt()
                    val clipped=TextUtils.ellipsize(s,ink,width.toFloat(),TextUtils.TruncateAt.END).toString()
                    page.canvas.drawText(clipped,x.toFloat(),y.toFloat(),ink)
                }
                try {
                    text("Raha Net Monitor",32,42,18,250,true)
                    text(day.label,330,42,13,232)
                    text(tr("دریافت ","Received ")+humanBytes(day.rx)+"     •     "+tr("ارسال ","Sent ")+humanBytes(day.tx),32,70,12)
                    text(tr("آخرین ثبت هر شناسه در این روز • زمان محلی","Last reading per UID on this day • local time"),32,90)
                    val x = listOf(32,265,330,406,483)
                    listOf(tr("برنامه","App"),"UID",tr("ساعت","Time"),tr("دریافت","Received"),tr("ارسال","Sent")).forEachIndexed { i,s ->
                        text(s,x[i],118,11,if(i==0)220 else 73,true)
                    }
                    batch.forEachIndexed { i,a ->
                        val y = 143+i*27
                        val time=stamp(a.capturedAt).substring(11,16)
                        text(a.name.replace('\n',' '),32,y,10,225)
                        text(a.uid.toString(),265,y,10,62)
                        text(time,330,y,10,65)
                        text(humanBytes(a.rx),406,y,9,73)
                        text(humanBytes(a.tx),483,y,9,85)
                        text(a.packageIds.ifBlank { a.attribution },32,y+11,8,524,true)
                    }
                    text(tr("حجم‌ها تا زمان ثبت هستند. یک شناسه ممکن است مشترک باشد.","Usage through the recorded time. UIDs may be shared."),32,809,10,465)
                    text("#$number",516,809,11,56,true)
                } finally { doc.finishPage(page) }
            }
            doc.writeTo(output)
        } finally { doc.close() }
    }
}
