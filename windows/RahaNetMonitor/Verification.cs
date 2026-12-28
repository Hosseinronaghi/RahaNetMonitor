namespace RahaNetMonitor;
internal static class Verification {
    public static void Run() {
        static void Require(bool ok){if(!ok)throw new InvalidOperationException("Regression");}
        Require(SecurityMonitor.Interpret("Threats","[{\"ThreatName\":\"example\",\"IsActive\":false}]").Single().Severity==Ui.T("سابقه", "History"));
        Require(SecurityMonitor.Interpret("Threats","[{\"IsActive\":true}]").Single().Severity==Ui.T("تهدید فعال", "Active threat"));
        Require(SecurityMonitor.Interpret("Firewall","[{\"Enabled\":0}]").Single().Severity==Ui.T("بررسی", "Review"));
        Require(SecurityMonitor.Interpret("Firewall","[{}]").Single().Severity==Ui.T("محدودیت", "Unavailable"));
        Require(ProcessTraffic.NetworkScope(System.Net.IPAddress.Parse("192.168.5.1"))=="LAN / special");
        Require(ProcessTraffic.NetworkScope(System.Net.IPAddress.Parse("::1"))=="Loopback");
        Require(ProcessTraffic.NetworkScope(System.Net.IPAddress.Parse("fd00::1"))=="LAN / special");
        List<ProcessUsage> Day(long mb)=>[new("example",12,1,"TCP","Other IPv4",0,mb*1048576)];
        Require(Signals.Changes([Day(150),Day(30),Day(40),Day(20)]).Single().Severity==Ui.T("بررسی", "Review"));
        Require(Signals.Changes([Day(150),Day(20)]).Single().Severity==Ui.T("اطلاع", "Info"));
    }
}
