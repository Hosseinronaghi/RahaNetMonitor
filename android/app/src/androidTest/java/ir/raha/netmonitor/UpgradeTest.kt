package ir.raha.netmonitor
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.StringReader
import java.io.StringWriter

@RunWith(AndroidJUnit4::class)
class UpgradeTest {
    @Test fun migrateBackUpAndRestore(){
        val helper=History(InstrumentationRegistry.getInstrumentation().targetContext)
        SQLiteDatabase.create(null as SQLiteDatabase.CursorFactory?).use{db->
            val time=System.currentTimeMillis()-15000
            db.execSQL("CREATE TABLE snapshots(id INTEGER PRIMARY KEY AUTOINCREMENT,ts INTEGER,uid INTEGER,label TEXT,rx INTEGER,tx INTEGER,wifi_rx INTEGER,mobile_rx INTEGER)")
            db.execSQL("INSERT INTO snapshots(ts,uid,label,rx,tx,wifi_rx,mobile_rx) VALUES ($time,10001,'=SUM',15,2,10,5)")
            helper.onUpgrade(db,1,3)
            val report=DailyReports.read(db,time)
            assertEquals(15L,report.rx)
            assertNull(report.apps.single().wifiTx)
            val data=StringWriter()
            SnapshotBackup.write(db,data)
            db.delete("snapshots",null,null)
            try{SnapshotBackup.read(db,StringReader(data.toString().substringBefore("END ")));fail()}catch(_:IllegalArgumentException){}
            assertTrue(DailyReports.read(db,time).apps.isEmpty())
            assertEquals(1,SnapshotBackup.read(db,StringReader(data.toString())))
            assertEquals(0,SnapshotBackup.read(db,StringReader(data.toString())))
            assertEquals(17L,DailyReports.read(db,time).apps.single().total)
        }
        helper.close()
    }
}
