using System.Diagnostics;
using System.Text;
using System.Text.Json;

namespace RahaNetMonitor;

internal static class ProcessReview {
    // Never interpret a process name, file path or imported row as a command.
    const string Script="""
        $ErrorActionPreference = 'Stop'
        [Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
        $path = $env:RAHA_PROCESS_FILE
        $status = 'Unavailable'
        $subject = ''
        $services = $null
        try {
          $signature = Get-AuthenticodeSignature -LiteralPath $path
          $status = [string]$signature.Status
          $subject = [string]$signature.SignerCertificate.Subject
        } catch {}
        try {
          $matchesFound = @(Get-CimInstance Win32_Service -Filter ('ProcessId=' + [int]$env:RAHA_PROCESS_ID) | Select-Object -ExpandProperty Name)
          $services = $matchesFound -join ', '
        } catch {}
        [pscustomobject]@{Path=$path; Status=$status; Publisher=$subject; Services=$services} | ConvertTo-Json -Compress
        """;
    public static async Task<string> Inspect(ProcessUsage row) {
        if(row.Pid<=0 || row.Started<=0) return Ui.T("زمان شروع برای تطبیق شناسه موجود نیست.","No start time for identity verification.");
        var stale=Ui.T("پردازش پایان یافته، تغییر کرده یا دسترسی محدود است.","Process ended, identity changed or access denied.");
        using var target=Process.GetProcessById(row.Pid);
        if(target.StartTime.ToUniversalTime().Ticks!=row.Started || target.HasExited)return stale;
        var path=target.MainModule?.FileName;
        if(string.IsNullOrEmpty(path))return stale;
        var identity=row.Program+"   •   PID "+row.Pid+"\n"+path+"\n\n";
        var info=new ProcessStartInfo {
            FileName=Path.Combine(Environment.SystemDirectory,"WindowsPowerShell","v1.0","powershell.exe"),
            UseShellExecute=false,RedirectStandardOutput=true,RedirectStandardError=true,CreateNoWindow=true,StandardOutputEncoding=Encoding.UTF8
        };
        info.Environment["RAHA_PROCESS_ID"]=row.Pid.ToString(System.Globalization.CultureInfo.InvariantCulture);
        info.Environment["RAHA_PROCESS_FILE"]=path;
        foreach(var value in new[]{"-NoProfile","-NonInteractive","-Command",Script}) info.ArgumentList.Add(value);
        using var process=Process.Start(info)??throw new InvalidOperationException();
        using var timeout=new CancellationTokenSource(TimeSpan.FromSeconds(20));
        var output=process.StandardOutput.ReadToEndAsync(timeout.Token);
        var errors=process.StandardError.ReadToEndAsync(timeout.Token);
        try {await process.WaitForExitAsync(timeout.Token);}
        catch(OperationCanceledException) {
            try {process.Kill(true);}catch(InvalidOperationException){}
            return target.HasExited?stale:identity+Ui.T("مهلت خواندن امضا و سرویس‌ها پایان یافت.","Signature and services check timed out.");
        }
        await errors;
        if(target.HasExited)return stale;
        if(process.ExitCode!=0)return identity+Ui.T("اطلاعات امضا و سرویس‌ها در دسترس نیست.","Signature and services unavailable.");
        using var result=JsonDocument.Parse(await output);
        string Field(string name)=>result.RootElement.GetProperty(name).GetString()??"—";
        var services=Field("Services");
        var state=Field("Status");
        var note=state switch {
            "Valid"=>Ui.T("امضا معتبر است. رفتار برنامه را هم بررسی کنید.","Valid signature. Review app behavior as well."),
            "NotSigned"=>Ui.T("امضا پیدا نشد. منبع نصب را بررسی کنید.","No signature found. Check the installation source."),
            "HashMismatch"=>Ui.T("محتوا با امضا همخوان نیست. فایل را با ابزار امنیتی بررسی کنید.","Signature mismatch. Scan the file with your security software."),
            _=>Ui.T("اعتبار امضا تأیید نشد.","Signature validity could not be confirmed.")
        };
        return identity+
            Ui.T("امضای فایل فعلی  ","Current file signature  ")+state+"\n"+note+"\n"+
            Ui.T("ناشر  ","Publisher  ")+Field("Publisher")+"\n\n"+
            Ui.T("سرویس‌های این پردازش  ","Hosted services  ")+(services==""?Ui.T("سرویسی گزارش نشد","None reported"):services)+"\n"+
            Ui.T("سهم ترافیک هر سرویس به‌صورت جداگانه اندازه‌گیری نشده است.","Individual service byte counts are unavailable.");
    }
}
