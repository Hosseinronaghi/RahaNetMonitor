"""Source consistency, not a substitute for APK/EXE runtime testing."""
from pathlib import Path
root = Path(__file__).resolve().parents[1]
read = lambda path: (root / path).read_text(encoding="utf-8")
gradle = read("android/app/build.gradle.kts")
assert 'versionName = "1.1.0"' in gradle
assert 'versionCode = 21' in gradle
main = read("android/app/src/main/java/ir/raha/netmonitor/MainActivity.kt")
ui = read("android/app/src/main/java/ir/raha/netmonitor/NetUi.kt")
assert "۱.۱.۰" in ui
assert 'applicationIdSuffix = ".stable"' in gradle
assert 'signingConfigs.getByName("debug")' not in gradle
assert "LazyColumn(" in ui
assert "NavigationBar(" in ui
assert "ModalBottomSheet(" in ui
assert "Settings.ACTION_USAGE_ACCESS_SETTINGS" in main
assert "collector.today()" in main and "history.capture(" in main
background = read("android/app/src/main/java/ir/raha/netmonitor/BackgroundMonitor.kt")
assert "report.complete" in background and "history.capture(" in background
history = read("android/app/src/main/java/ir/raha/netmonitor/History.kt")
assert "db.beginTransaction()" in history
assert "maxOf(capturedAt, latest + 1L)" in history
assert "TrafficDelta.calculate" in history
assert "fun exportCsv(writer: Writer, day: Long? = null)" in history
assert "History(context: Context) : SQLiteOpenHelper(context, \"raha-traffic.db\", null, 3)" in history
stats = read("android/app/src/main/java/ir/raha/netmonitor/Stats.kt")
assert "val complete: Boolean" in stats
assert "failedSources" in stats
assert "querySummary(" in stats
assert "getPackagesForUid" in stats
assert "TrafficDelta.calculate" in history
windows = read("windows/RahaNetMonitor/Program.cs")
assert "FlushPendingHistory()" in windows
assert "Unexpected TCP table allocation size" in read("windows/RahaNetMonitor/ConnectionsWindow.cs")
workflow = read(".github/workflows/build.yml")
assert "testDebugUnitTest" in workflow
assert "lintDebug" in workflow
assert "assembleDebug" in workflow
assert "dotnet publish" in workflow
print("PASS: candidate source consistency (does not prove runtime correctness)")
