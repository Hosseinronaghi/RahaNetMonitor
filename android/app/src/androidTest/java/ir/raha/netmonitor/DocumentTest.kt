package ir.raha.netmonitor

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DocumentTest {
    @Test fun exportMultiplePagesAndKeepNamesAsText() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val apps=(1..25).map { DailyAppUsage(it,"=1+2 & رها",15,2,10,5,1700000000000L) }
        val day=DailyReport(1699999999999L,1700000000001L,apps,1700000000000L)
        val bytes=ByteArrayOutputStream()
        Documents.workbook(context,listOf(day),bytes)
        var parts=0
        ZipInputStream(bytes.toByteArray().inputStream()).use { zip ->
            while(true) {
                val entry=zip.nextEntry?:break
                val raw=zip.readBytes()
                javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(raw.inputStream())
                if(entry.name.endsWith("sheet1.xml")) {
                    val xml=raw.decodeToString()
                    assertTrue(xml.contains("=1+2 &amp; رها"))
                    assertFalse(xml.contains("<f>"))
                    assertTrue(xml.contains("A1:L26"))
                }
                parts++
            }
        }
        assertEquals(5,parts)
        val file=File.createTempFile("test",".pdf",context.cacheDir)
        try {
            file.outputStream().use { Documents.pdf(context,listOf(day),it) }
            val renderer=PdfRenderer(ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY))
            try { assertEquals(2,renderer.pageCount) } finally { renderer.close() }
        } finally { file.delete() }
    }
}
