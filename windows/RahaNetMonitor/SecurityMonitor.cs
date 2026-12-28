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
                list.Add(new(enabled==true?Ui.T("اطلاع", "Info"):enabled==false?Ui.T("بررسی", "Review"):Ui.T("محدودیت", "Unavailable"),title,
                    enabled==true?Ui.T("فعال", "Enabled"):enabled==false?Ui.T("غیرفعال", "Disabled"):Ui.T("وضعیت قابل خواندن نیست", "Status unavailable"),
                    enabled==true?Ui.T("این وضعیت تضمین سلامت همهٔ برنامه‌ها نیست.", "Does not guarantee that every app is safe."):Ui.T("وضعیت را در Windows Security و آنتی‌ویروس نصب‌شده بررسی کنید.", "Review Windows Security and your antivirus settings.")));
            }
            switch(name){
                case "Defender":
                    Protection("AntivirusEnabled","Defender"); Protection("RealTimeProtectionEnabled",Ui.T("حفاظت لحظه‌ای", "Real-time protection"));
                    if(int.TryParse(Value("AntivirusSignatureAge"),out int age)&&age>7)
                        list.Add(new(Ui.T("بررسی", "Review"),Ui.T("بانک تهدیدها", "Threat definitions"),Ui.T($"{age} روز از آخرین به‌روزرسانی گذشته است", $"Last updated {age} days ago"),Ui.T("به‌روزرسانی‌های امنیتی را بررسی کنید.", "Check for security updates.")));
                    break;
                case "Firewall":Protection("Enabled","Firewall / "+Value("Name"));break;
                case "Threats":
                    bool? active=Flag("IsActive");
                    list.Add(new(active==true?Ui.T("تهدید فعال", "Active threat"):active==false?Ui.T("سابقه", "History"):Ui.T("بررسی", "Review"),"Defender • "+Value("ThreatName"),
                        active==true?Ui.T("Defender تهدید فعال گزارش کرده", "Defender reported an active threat"):active==false?Ui.T("تشخیص قبلی، اکنون فعال گزارش نشده", "Past detection, currently inactive"):Ui.T("وضعیت فعلی قابل خواندن نیست", "Current state unavailable"),
                        Ui.T("سوابق و اقدام پیشنهادی را در Protection history بررسی کنید.", "Review actions in Protection history.")));break;
                case "Proxy":
                    if(Flag("ProxyEnable")==true || Value("AutoConfigURL").Length>0)
                        list.Add(new(Ui.T("اطلاع", "Info"),Ui.T("پروکسی کاربر", "User proxy"),Ui.T("پروکسی یا تنظیم خودکار فعال است", "Proxy or configuration script enabled"),Ui.T("اگر انتظارش را ندارید تنظیمات شبکه را بررسی کنید.", "Review network settings if unexpected.")));
                    else list.Add(new(Ui.T("اطلاع", "Info"),Ui.T("پروکسی کاربر", "User proxy"),Ui.T("پروکسی دستی یا اسکریپت ثبت نشد", "No manual proxy or script reported"),Ui.T("ممکن است تنظیم شبکه توسط سازمان انجام شود.", "Your organization may manage network settings.")));
                    break;
            }
        }
        if(list.Count==0)list.Add(name=="Threats" ? new(Ui.T("اطلاع", "Info"),"Defender",Ui.T("در پاسخ دریافتی تشخیصی وجود ندارد", "No detections returned"),Ui.T("این بررسی جای اسکن دستگاه را نمی‌گیرد.", "This check does not replace a scan.")) : new(Ui.T("محدودیت", "Unavailable"),name,Ui.T("بدون پاسخ", "No response"),Ui.T("سرویس و مجوزها را بررسی کنید.", "Review service status and permissions.")));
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
            return [new(Ui.T("محدودیت", "Unavailable"),name,Ui.T("خواندن وضعیت انجام نشد • ", "Unable to query • ")+e.GetType().Name,Ui.T("دسترسی و سرویس مربوط را بررسی کنید.", "Review service status and access."))];
        }
    }
    public static async Task<List<SecurityFinding>> ReadAsync(CancellationToken token){
        var data=new List<SecurityFinding>();
        foreach(var check in sources){token.ThrowIfCancellationRequested(); data.AddRange(await Probe(check.Name,check.Script,token));}
        return data.OrderBy(f=>f.Severity==Ui.T("تهدید فعال", "Active threat")?0:f.Severity==Ui.T("بررسی", "Review")?1:f.Severity==Ui.T("محدودیت", "Unavailable")?2:3).ToList();
    }
}
internal sealed partial class Dashboard {
    void AddSecurityPage(){
        var pane=new Panel();
        var table=new DataGridView{Dock=DockStyle.Fill,ReadOnly=true,RowHeadersVisible=false,AllowUserToAddRows=false,
            AutoSizeRowsMode=DataGridViewAutoSizeRowsMode.AllCells,AutoSizeColumnsMode=DataGridViewAutoSizeColumnsMode.Fill};
        table.DefaultCellStyle.WrapMode=DataGridViewTriState.True;
        foreach(var title in new[]{Ui.T("اهمیت", "Priority"),Ui.T("منبع", "Source"),Ui.T("شواهد", "Evidence"),Ui.T("پیشنهاد", "Advice")}) table.Columns.Add(title,title);
        table.Columns[0].FillWeight=60;table.Columns[3].FillWeight=150;
        var status=new Label{Dock=DockStyle.Bottom,Height=64,Text=Ui.T("بررسی دستی و محلی است. برخی سرویس‌ها ممکن است پاسخ ندهند.", "Manual local check. Providers may be unavailable.")};
        var cancel=new CancellationTokenSource();
        FormClosed+=(_,_)=>cancel.Cancel();
        var check=ActionButton(Ui.T("بررسی وضعیت", "Check status"),async(sender,_)=>{
            var button=(Button)sender!;button.Enabled=false;status.Text=Ui.T("در حال خواندن اطلاعات امنیتی…", "Reading security information…");table.Rows.Clear();
            try{
                var findings=await SecurityMonitor.ReadAsync(cancel.Token);
                try {
                    var root=_history.Folder; var source=traffic??=new ProcessTraffic(root);var quiet=options.Quiet;
                    var other=await Task.Run(()=>{var today=DateTime.Today;var extra=Signals.Changes(Enumerable.Range(0,8).Select(i=>source.Read(today.AddDays(-i))).ToArray());extra.AddRange(QuietHours.Check(DateTime.Now,quiet,d=>source.Read(d,true)));
                        extra.Add(Signals.Dns(root));return extra;});
                    findings.AddRange(other);
                } catch(Exception e){findings.Add(new(Ui.T("محدودیت", "Unavailable"),Ui.T("داده‌های محلی", "Local data"),e.Message,Ui.T("مجوز خواندن تاریخچه را بررسی کنید.", "Check access to usage history.")));}
                if(IsDisposed)return;
                foreach(var f in findings)table.Rows.Add(f.Severity,f.Source,f.Evidence,f.Advice);
                status.Text=Ui.T($"آخرین بررسی {DateTime.Now:g}   •   نتیجه برای هر منبع مستقل است.", $"Last checked {DateTime.Now:g}   •   Each source is queried separately.");
            }catch(OperationCanceledException){}finally{if(!IsDisposed)button.Enabled=true;}
        });
        pane.Controls.Add(table);pane.Controls.Add(status);
        pane.Controls.Add(Actions(check,ActionButton("Windows Security",(_,_)=>{
            try{Process.Start(new ProcessStartInfo("windowsdefender:"){UseShellExecute=true});}catch(Exception e){status.Text=e.Message;}
        })));
        AddPage(Ui.T("مرکز امنیت", "Security"),pane);
    }
}
