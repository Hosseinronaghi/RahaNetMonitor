namespace RahaNetMonitor;

internal static class QuietHours {
    internal static (DateTime start,DateTime end) Range(DateTime now,int choice) {
        var (from,until)=choice switch {1=>(1,5),2=>(22,6),_=>(0,6)};
        var start=now.Date.AddHours(from);
        if(start>now)start=start.AddDays(-1);
        var end=start.Date.AddHours(from>=until?until+24:until);
        return (start,end>now?now:end);
    }
    internal static List<SecurityFinding> Check(DateTime now,int choice,Func<DateTime,List<ProcessUsage>> read) {
        var (start,end)=Range(now,choice);
        var findings=new List<SecurityFinding>();
        var observed=new List<ProcessUsage>();
        for(var date=start.Date;date<=end.Date;date=date.AddDays(1)) {
            foreach(var p in read(date)){
                if(p.Hour is not int hour || hour<0 || hour>23 || !p.Scope.StartsWith("Other",StringComparison.Ordinal))continue;
                var at=date.AddHours(hour);
                if(at>=start && at<end)observed.Add(p);
            }
        }
        var time=$"{start:MM-dd HH:mm} → {end:MM-dd HH:mm}";
        foreach(var group in observed.GroupBy(p=>(p.Program,p.Pid,p.Started))) {
            long tx=group.Sum(p=>p.Tx),rx=group.Sum(p=>p.Rx);
            if(tx<25*1048576L || tx/3<rx)continue;
            findings.Add(new(Ui.T("بررسی","Review"),$"{group.Key.Program} • PID {group.Key.Pid}",
                $"{time}   ↑ {tx/1048576d:N1} MiB   ↓ {rx/1048576d:N1} MiB",
                Ui.T("ارسال زیاد در ساعات استراحت. پشتیبان‌گیری، مقصدها و امضای فایل را بررسی کنید.",
                "High quiet-hour upload. Review backups, destinations and file signature.")));
        }
        findings.Add(new(Ui.T("اطلاع","Info"),Ui.T("ساعات استراحت","Quiet hours"),time,
            observed.Count==0?Ui.T("برای این بازه ثبت ساعتی غیرمحلی وجود ندارد. پایش برنامه‌ها را فعال کنید.","No hourly non-local samples. Enable app monitoring."):
            Ui.T("فقط ساعات پایش‌شده در محدودهٔ Other. آستانهٔ ارسال ۲۵ مبی‌بایت و سه برابر دریافت است.","Recorded hours only, Other scope. Flags uploads ≥25 MiB and ≥3× downloads.")));
        return findings;
    }
}
