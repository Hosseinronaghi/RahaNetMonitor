namespace RahaNetMonitor;
internal static class Verification {
    public static void Run() {
        var stamp=DateTimeOffset.Now;
        var sample=new Sample(stamp,12,5,100,50,1,[]);
        var days=DailyTraffic.Summarize([sample,sample,sample with{At=stamp.AddDays(-1)}]);
        if(days.Length!=2 || days[1].Rx!=200 || days[1].Tx!=100)throw new InvalidOperationException("Daily totals");
        if(DailyTraffic.RemainingDays(750,150,days)!=null || DailyTraffic.RemainingDays(750,150,[days[0],days[0],days[0]])!=4)
            throw new InvalidOperationException("Estimate");
        using var output=new MemoryStream();
        Workbook.Write(output,[new object[]{"Name","Bytes"},new object[]{"=1+2 & نام",123L}]);
        output.Position=0;
        using var archive=new System.IO.Compression.ZipArchive(output);
        if(archive.Entries.Count!=5)throw new InvalidOperationException("Workbook");
        foreach(var entry in archive.Entries) {
            using var input=entry.Open();
            var xml=System.Xml.Linq.XDocument.Load(input);
            if(entry.Name=="sheet1.xml" && (xml.Descendants().Any(x=>x.Name.LocalName=="f") ||
                !xml.Descendants().Any(x=>x.Name.LocalName=="v" && x.Value=="123")))throw new InvalidOperationException("Cells");
        }
        using var self=System.Diagnostics.Process.GetCurrentProcess();
        var identity=new ProcessUsage(self.ProcessName,self.Id,self.StartTime.ToUniversalTime().Ticks,"TCP","Loopback",0,0);
        var result=ProcessReview.Inspect(identity).GetAwaiter().GetResult();
        if(!result.Contains(self.MainModule!.FileName,StringComparison.OrdinalIgnoreCase))throw new InvalidOperationException("Process check");
        if(ProcessReview.Inspect(identity with{Started=1}).GetAwaiter().GetResult().Contains(self.MainModule.FileName))
            throw new InvalidOperationException("Process identity mismatch");
        var night=new DateTime(2026,12,28,3,0,0);
        Require(QuietHours.Range(night,2)==(night.Date.AddHours(-2),night));
        Require(QuietHours.Check(night,0,_=>[new("sample",2,1,"TCP","Other IPv4",1,25L*1048576,1)]).Count==2);
        Require(QuietHours.Check(night,0,_=>[new("sample",2,1,"TCP","Other IPv4",1,25L*1048576)]).Count==1);
        Require(FilePin.Read(identity with{Started=1})==null);
        var pin=FilePin.Read(identity);
        Require(pin!=null && pin.Digest.Length==64 && pin==FilePin.Read(identity));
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
