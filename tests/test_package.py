"""Offline, fast source-level regressions. Device tests are required separately."""
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
def file(path): return (ROOT / path).read_text(encoding="utf-8")

class SourceIntegrity(unittest.TestCase):
    def test_android_identity_and_upgrade(self):
        b = file("android/app/build.gradle.kts")
        self.assertIn('applicationId = "ir.raha.netmonitor"', b)
        self.assertIn('versionCode = 21', b)
        self.assertIn('versionName = "1.1.0"', b)

    def test_manifest_minimal_permissions(self):
        doc = ET.parse(ROOT / "android/app/src/main/AndroidManifest.xml")
        ns = "{http://schemas.android.com/apk/res/android}"
        app = doc.getroot().find("application")
        self.assertEqual(app.attrib[ns+"allowBackup"], "false")
        self.assertEqual(app.attrib[ns+"usesCleartextTraffic"], "false")
        manifest = file("android/app/src/main/AndroidManifest.xml")
        self.assertIn("PACKAGE_USAGE_STATS", manifest)
        self.assertNotIn("QUERY_ALL_PACKAGES", manifest)
        self.assertNotIn("android.permission.INTERNET", manifest)
        service = next(s for s in app.findall("service") if s.get(ns+"name")==".ShieldService")
        self.assertEqual(service.get(ns+"permission"),"android.permission.BIND_VPN_SERVICE")

    def test_history_schema_not_destructive(self):
        s = file("android/app/src/main/java/ir/raha/netmonitor/History.kt")
        self.assertIn('"raha-traffic.db", null, 3', s)
        self.assertIn("CREATE TABLE snapshots", s)
        self.assertNotIn("DROP TABLE", s)
        self.assertIn("oldVersion < 2", s)
        self.assertIn("ADD COLUMN package_ids", s)
        self.assertIn("db.beginTransaction()", s)
        self.assertIn("db.endTransaction()", s)
        self.assertIn("TrafficDelta.calculate", s)
        self.assertIn("old.isNotEmpty() && capturedAt >= latest", s)

    def test_partial_data_does_not_replace_history(self):
        main = file("android/app/src/main/java/ir/raha/netmonitor/MainActivity.kt")
        worker = file("android/app/src/main/java/ir/raha/netmonitor/BackgroundMonitor.kt")
        self.assertIn("if (report.complete)", main)
        self.assertIn("!report.complete", worker)
        self.assertIn("history.capture(", worker)

    def test_screen_not_permission_locked(self):
        s = file("android/app/src/main/java/ir/raha/netmonitor/MainActivity.kt")
        ui = file("android/app/src/main/java/ir/raha/netmonitor/NetUi.kt")
        self.assertIn("LazyColumn(", ui)
        self.assertIn("NavigationBar(", ui)
        self.assertIn("OverviewScreen(", ui)
        self.assertIn("AppsScreen(", ui)
        self.assertIn("HistoryScreen(", ui)
        self.assertIn("SettingsScreen(", ui)
        self.assertIn("Settings.ACTION_USAGE_ACCESS_SETTINGS", s)
        self.assertIn("if (!permission)", s)
        self.assertIn('OverviewMetric(tr("دانلود"', ui)
        self.assertIn("Lifecycle.Event.ON_RESUME", s)

    def test_traffic_stats_error_policy(self):
        s = file("android/app/src/main/java/ir/raha/netmonitor/Stats.kt")
        self.assertIn("successfulSources", s)
        self.assertIn("failedSources", s)
        self.assertIn("querySummary", s)
        self.assertIn("NetworkStats", s)

    def test_source_checks_do_not_overclaim(self):
        w = file(".github/workflows/build.yml")
        self.assertIn("testDebugUnitTest", w)
        self.assertIn("lintDebug", w)
        self.assertIn("dotnet publish", w)

    def test_attribution_and_reporting_features(self):
        source = file("android/app/src/main/java/ir/raha/netmonitor/Stats.kt")
        self.assertIn("val uid: Int", source)
        self.assertIn("packageIds: List<String>", source)
        self.assertIn("getPackagesForUid", source)
        self.assertIn("شناسهٔ برنامه یا سرویس", source)
        reports = file("android/app/src/main/java/ir/raha/netmonitor/DailyReports.kt")
        self.assertIn("items.containsKey(uid)", reports)
        self.assertIn("fun anomalies(", reports)
        intervals = file("android/app/src/main/java/ir/raha/netmonitor/BackgroundMonitor.kt")
        self.assertIn("listOf(30, 60, 180, 360, 720, 1440)", intervals)
        ui = file("android/app/src/main/java/ir/raha/netmonitor/NetUi.kt")
        self.assertIn("AlertsScreen(", ui)
        self.assertIn("onInterval", ui)
        self.assertIn("item.attributionDetail", ui)

    def test_brand_assets(self):
        self.assertIn("ic_launcher", file("android/app/src/main/AndroidManifest.xml"))
        self.assertIn("<svg", file("assets/raha-logo.svg"))
        self.assertIn("<svg", file("assets/raha-icon.svg"))

    def test_windows_tcp_parser_bounds(self):
        s = file("windows/RahaNetMonitor/ConnectionsWindow.cs")
        self.assertIn("64 * 1024 * 1024", s)
        self.assertIn("Invalid TCP table size", s)

if __name__ == "__main__":
    unittest.main()
