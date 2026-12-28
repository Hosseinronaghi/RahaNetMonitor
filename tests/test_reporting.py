from pathlib import Path
import re, unittest, sqlite3
root=Path(__file__).resolve().parents[1]/"android/app/src/main/java/ir/raha/netmonitor"
history=(root/"History.kt").read_text()
reports=(root/"DailyReports.kt").read_text()

class DailyTest(unittest.TestCase):
 def test_raw_and_day(self):
    db=sqlite3.connect(":memory:")
    for sql in re.findall(r'db.execSQL\("(CREATE [^"]+)"',history):db.execute(sql)
    db.executemany("INSERT INTO snapshots(ts,uid,label,rx,tx,wifi_rx,mobile_rx,wifi_tx,mobile_tx) values(?,?,?,?,?,?,?,?,?)",
                   ((t+1,u,"app",t,4,t,0,3,1) for t in reversed(range(1440)) for u in range(60)))
    raw=re.search('"SELECT ts,uid,label,[^"]+ FROM snapshots" ',history).group().strip()[1:-1]
    self.assertEqual(86400,len(list(db.execute(raw))))
    query=re.search('"SELECT ts,uid,label,[^"]+"',reports).group()[1:-1]
    daily=list(db.execute(query,(1,49)))
    self.assertEqual(60,len(daily))
    self.assertTrue(all(row[0]==48 and row[-2:]==(3,1) for row in daily))
    self.assertNotIn("LIMIT 25000",history)
    db.close()
