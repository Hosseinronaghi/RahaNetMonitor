using System.Diagnostics;
using System.Text.Json;
using System.Text;
namespace RahaNetMonitor;

internal sealed record SecurityFinding(string Severity,string Source,string Evidence,string Advice);
internal static class SecurityMonitor {
    static readonly (string Name,string Script)[] sources={
        ("Defender","Get-MpComputerStatus | Select-Object RealTimeProtectionEnabled, AntivirusEnabled, AntivirusSignatureAge"),
        ("Firewall","Get-NetFirewallProfile -PolicyStore ActiveStore | Select-Object Name,Enabled"),
        ("Threats","Get-MpThreat | Select-Object -First 50 ThreatName,IsActive,DidThreatExecute"),
        ("Proxy","Get-ItemProperty -LiteralPath 'HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Internet Settings' | Select-Object ProxyEnable,AutoConfigURL")
    };
    internal static List<SecurityFinding> Interpret(string name,string payload) {
        using var doc=JsonDocument.Parse(payload);
        List<SecurityFinding> list=new();
        foreach(var row in doc.RootElement.EnumerateArray()){
            string Value(string key)=>row.TryGetProperty(key,out var val)?val.ToString():"";
            bool? Flag(string key)=>Value(key).ToLowerInvariant() switch {"true" or "1"=>true,"false" or "0"=>false,_=>null};
            void Protection(string key,string title){
                var enabled=Flag(key);
                list.Add(new(enabled==true?"اطلاع":enabled==false?"بررسی":"محدودیت",title,
                    enabled==true?"فعال":enabled==false?"غیرفعال":"وضعیت قابل خواندن نیست",
                    enabled==true?"این وضعیت تضمین سلامت همهٔ برنامه‌ها نیست.":"وضعیت را در Windows Security و آنتی‌ویروس نصب‌شده بررسی کنید."));
            }
            switch(name){
                case "Defender":
                    Protection("AntivirusEnabled","Defender"); Protection("RealTimeProtectionEnabled","حفاظت لحظه‌ای");
                    if(int.TryParse(Value("AntivirusSignatureAge"),out int age)&&age>7)
                        list.Add(new("بررسی","بانک تهدیدها",$"{age} روز از آخرین به‌روزرسانی گذشته است","به‌روزرسانی‌های امنیتی را بررسی کنید."));
                    break;
                case "Firewall":Protection("Enabled","Firewall / "+Value("Name"));break;
                case "Threats":
                    bool? active=Flag("IsActive");
                    list.Add(new(active==true?"تهدید فعال":active==false?"سابقه":"بررسی","Defender • "+Value("ThreatName"),
                        active==true?"Defender تهدید فعال گزارش کرده":active==false?"تشخیص قبلی، اکنون فعال گزارش نشده":"وضعیت فعلی قابل خواندن نیست",
                        "سوابق و اقدام پیشنهادی را در Protection history بررسی کنید."));break;
                case "Proxy":
                    if(Flag("ProxyEnable")==true || Value("AutoConfigURL").Length>0)
                        list.Add(new("اطلاع","پروکسی کاربر","پروکسی یا تنظیم خودکار فعال است","اگر انتظارش را ندارید تنظیمات شبکه را بررسی کنید."));
                    else list.Add(new("اطلاع","پروکسی کاربر","پروکسی دستی یا اسکریپت ثبت نشد","ممکن است تنظیم شبکه توسط سازمان انجام شود."));
                    break;
            }
        }
        if(list.Count==0)list.Add(name=="Threats" ? new("اطلاع","Defender","در پاسخ دریافتی تشخیصی وجود ندارد","این بررسی جای اسکن دستگاه را نمی‌گیرد.") : new("محدودیت",name,"بدون پاسخ","سرویس و مجوزها را بررسی کنید."));
        return list;
    }
    static async Task<List<SecurityFinding>> Probe(string name,string query,CancellationToken cancellation){
        string script="$ErrorActionPreference='Stop'; [Console]::OutputEncoding=[Text.UTF8Encoding]::new($false); $items=@("+query+"); ConvertTo-Json -InputObject $items -Depth 3 -Compress";
        using var p=new Process{StartInfo=new ProcessStartInfo{
            FileName=Path.Combine(Environment.SystemDirectory,"WindowsPowerShell","v1.0","powershell.exe"),
            UseShellExecute=false,RedirectStandardOutput=true,RedirectStandardError=true,CreateNoWindow=true,StandardOutputEncoding=Encoding.UTF8}};
        foreach(string arg in new[]{"-NonInteractive","-NoProfile","-Command",script})p.StartInfo.ArgumentList.Add(arg);
        try{
            using var timeout=CancellationTokenSource.CreateLinkedTokenSource(cancellation);
            timeout.CancelAfter(TimeSpan.FromSeconds(18));p.Start();
            var output=p.StandardOutput.ReadToEndAsync(timeout.Token);
            var errors=p.StandardError.ReadToEndAsync(timeout.Token);
            try{await p.WaitForExitAsync(timeout.Token);}
            catch(OperationCanceledException){try{p.Kill(true);}catch(InvalidOperationException){} throw;}
            await errors;
            if(p.ExitCode!=0)throw new InvalidOperationException();
            return Interpret(name,await output);
        }catch(Exception e)when(!cancellation.IsCancellationRequested){
            return [new("محدودیت",name,"خواندن وضعیت انجام نشد • "+e.GetType().Name,"دسترسی و سرویس مربوط را بررسی کنید.")];
        }
    }
    public static async Task<List<SecurityFinding>> ReadAsync(CancellationToken token){
        var data=new List<SecurityFinding>();
        foreach(var check in sources){token.ThrowIfCancellationRequested(); data.AddRange(await Probe(check.Name,check.Script,token));}
        return data.OrderBy(f=>f.Severity switch{"تهدید فعال"=>0,"بررسی"=>1,"محدودیت"=>2,_=>3}).ToList();
    }
}
internal sealed partial class Dashboard {
    void AddSecurityPage(){
        var pane=new Panel();
        var table=new DataGridView{Dock=DockStyle.Fill,ReadOnly=true,RowHeadersVisible=false,AllowUserToAddRows=false,
            AutoSizeRowsMode=DataGridViewAutoSizeRowsMode.AllCells,AutoSizeColumnsMode=DataGridViewAutoSizeColumnsMode.Fill};
        table.DefaultCellStyle.WrapMode=DataGridViewTriState.True;
        foreach(var title in new[]{"اهمیت","منبع","شواهد","پیشنهاد"}) table.Columns.Add(title,title);
        table.Columns[0].FillWeight=60;table.Columns[3].FillWeight=150;
        var status=new Label{Dock=DockStyle.Bottom,Height=64,Text="بررسی دستی و محلی است. برخی سرویس‌ها ممکن است پاسخ ندهند."};
        var cancel=new CancellationTokenSource();
        FormClosed+=(_,_)=>cancel.Cancel();
        var check=ActionButton("بررسی وضعیت",async(sender,_)=>{
            var button=(Button)sender!;button.Enabled=false;status.Text="در حال خواندن اطلاعات امنیتی…";table.Rows.Clear();
            try{
                var findings=await SecurityMonitor.ReadAsync(cancel.Token);
                try {
                    var root=_history.Folder; var source=traffic??=new ProcessTraffic(root);
                    var other=await Task.Run(()=>{var today=DateTime.Today;var extra=Signals.Changes(Enumerable.Range(0,8).Select(i=>source.Read(today.AddDays(-i))).ToArray());extra.Add(Signals.Dns(root));return extra;});
                    findings.AddRange(other);
                } catch(Exception e){findings.Add(new("محدودیت","داده‌های محلی",e.Message,"مجوز خواندن تاریخچه را بررسی کنید."));}
                if(IsDisposed)return;
                foreach(var f in findings)table.Rows.Add(f.Severity,f.Source,f.Evidence,f.Advice);
                status.Text=$"آخرین بررسی {DateTime.Now:g}   •   نتیجه برای هر منبع مستقل است.";
            }catch(OperationCanceledException){}finally{if(!IsDisposed)button.Enabled=true;}
        });
        pane.Controls.Add(table);pane.Controls.Add(status);
        pane.Controls.Add(Actions(check,ActionButton("Windows Security",(_,_)=>{
            try{Process.Start(new ProcessStartInfo("windowsdefender:"){UseShellExecute=true});}catch(Exception e){status.Text=e.Message;}
        })));
        AddPage("مرکز امنیت",pane);
    }
}
