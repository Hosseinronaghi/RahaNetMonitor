package ir.raha.netmonitor

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import java.io.Reader
import java.io.Writer

/** Line-oriented, versioned transfer of traffic rows. Never import permissions or monitoring state. */
object SnapshotBackup {
    private const val header="RAHA-NET-HISTORY/1"
    private val fields=listOf("ts","uid","label","rx","tx","wifi_rx","mobile_rx","package_ids","source_type","attribution","wifi_tx","mobile_tx")
    fun write(db:SQLiteDatabase,out:Writer) {
        out.write(header+"\n")
        var count=0
        db.rawQuery("SELECT ${fields.joinToString()} FROM snapshots ORDER BY ts,id",null).use {c->
            while(c.moveToNext()){
                val row=JSONArray()
                for(i in fields.indices)row.put(if(c.isNull(i))org.json.JSONObject.NULL else c.getString(i))
                out.write(row.toString()+"\n"); count++
            }
        }
        out.write("END $count\n")
    }
    fun read(db:SQLiteDatabase,reader:Reader):Int {
        val input=reader.buffered()
        require(input.readLine()==header){tr("فرمت پشتیبان معتبر نیست", "Invalid backup format")}
        var count=0
        var added=0
        val now=System.currentTimeMillis()
        db.beginTransaction()
        try{
            while(true) {
                val raw=requireNotNull(input.readLine()){tr("پشتیبان ناقص است", "Incomplete backup")}
                if(raw=="END $count") {require(input.readLine()==null);break}
                require(++count<=500000 && raw.length<=32768)
                val a=JSONArray(raw)
                require(a.length()==fields.size)
                val ts=a.getString(0).toLong()
                require(ts in 1..(now+60000))
                val uid=a.getString(1).toInt()
                val label=a.getString(2)
                val packages=a.getString(7)
                require(label.length<=2048 && packages.matches(Regex("[a-zA-Z0-9_.,]*")))
                require(a.getString(8) in listOf("package","shared_uid","uid"))
                require(a.getString(9) in listOf("UID_ONLY","SHARED_UID","PACKAGE_UID"))
                val limits=ContentValues()
                for(i in fields.indices) {
                    if(i in listOf(3,4,5,6,10,11)){
                        if(i>=10 && a.isNull(i))limits.putNull(fields[i])
                        else limits.put(fields[i],a.getString(i).toLong().also{require(it in 0..1000000000000000L)})
                    } else limits.put(fields[i],a.getString(i))
                }
                if(ts<now-30L*86400000L)continue
                if(!db.rawQuery("SELECT 1 FROM snapshots WHERE ts=? AND uid=? LIMIT 1",arrayOf(ts.toString(),uid.toString())).use{it.moveToFirst()}){
                    db.insertOrThrow("snapshots",null,limits);added++
                }
            }
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
        return added
    }
}
