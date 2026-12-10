using System.Diagnostics;
using System.Text.Json;
using System.Text;
using System.Security.Cryptography;

namespace RahaNetMonitor;

internal sealed record SecurityFinding(string Severity, string Source, string Evidence, string Advice);

internal static class SecurityMonitor
{
    // Read-only health checks. No policy changes or automatic remediation.
    public static async Task<List<SecurityFinding>> ReadAsync(CancellationToken cancellationToken)
    {
        var findings = new List<SecurityFinding>();
        const string script = "$ErrorActionPreference='Stop'; $d=Get-MpComputerStatus; $f=Get-NetFirewallProfile; [pscustomobject]@{Defender=$d.RealTimeProtectionEnabled; Antivirus=$d.AntivirusEnabled; Firewall=@($f | Select-Object Name,Enabled)} | ConvertTo-Json -Compress -Depth 4";
        try
        {
            using var process = new Process { StartInfo = new ProcessStartInfo {
                FileName = Path.Combine(Environment.SystemDirectory, "WindowsPowerShell", "v1.0", "powershell.exe"),
                UseShellExecute = false, RedirectStandardOutput = true, RedirectStandardError = true, CreateNoWindow = true
            }};
            process.StartInfo.ArgumentList.Add("-NoProfile");
            process.StartInfo.ArgumentList.Add("-NonInteractive");
            process.StartInfo.ArgumentList.Add("-EncodedCommand");
            process.StartInfo.ArgumentList.Add(Convert.ToBase64String(Encoding.Unicode.GetBytes(script)));
            process.Start();
            using var deadline = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
            deadline.CancelAfter(TimeSpan.FromSeconds(20));
            var stdout = process.StandardOutput.ReadToEndAsync(deadline.Token);
            var stderr = process.StandardError.ReadToEndAsync(deadline.Token);
            try { await process.WaitForExitAsync(deadline.Token); }
            catch (OperationCanceledException) { try { process.Kill(true); } catch { } throw; }
            var output = await stdout; await stderr;
            if (process.ExitCode != 0) throw new InvalidOperationException("Windows security provider did not return data.");
            using var json = JsonDocument.Parse(output);
            var root = json.RootElement;
            foreach (var key in new[] {"Defender", "Antivirus"})
            {
                var name = key == "Defender" ? "Microsoft Defender — حفاظت لحظه‌ای" : "Microsoft Defender — آنتی‌ویروس";
                if (!root.TryGetProperty(key, out var value) || value.ValueKind is not (JsonValueKind.True or JsonValueKind.False))
                    findings.Add(new("نامشخص", name, "وضعیت قابل خواندن نیست", "Windows Security را بررسی کنید."));
                else if (!value.GetBoolean())
                    findings.Add(new("نیازمند بررسی", name, "غیرفعال گزارش شده؛ ممکن است آنتی‌ویروس دیگری فعال باشد", "وضعیت حفاظت را در Windows Security بررسی کنید."));
                else findings.Add(new("اطلاع", name, "فعال گزارش شده", "این وضعیت تضمین نبود بدافزار نیست."));
            }
            foreach (var profile in root.GetProperty("Firewall").EnumerateArray())
            {
                var name = profile.GetProperty("Name").GetString() ?? "Firewall profile";
                var enabled = profile.GetProperty("Enabled");
                var on = enabled.ValueKind == JsonValueKind.True || (enabled.ValueKind == JsonValueKind.Number && enabled.GetInt32() == 1);
                var off = enabled.ValueKind == JsonValueKind.False || (enabled.ValueKind == JsonValueKind.Number && enabled.GetInt32() == 0);
                findings.Add(new(on ? "اطلاع" : off ? "نیازمند بررسی" : "نامشخص", "Windows Firewall / " + name,
                    on ? "فعال" : off ? "غیرفعال" : "وضعیت نامعتبر", "تنظیمات فایروال را در Windows Security بررسی کنید."));
            }
        }
        catch (Exception ex) when (ex is not OperationCanceledException || !cancellationToken.IsCancellationRequested)
        {
            findings.Add(new("نامشخص", "Windows Security", "خواندن وضعیت ناموفق: " + ex.GetType().Name, "دسترسی و سرویس‌های امنیتی را بررسی کنید."));
        }
        return findings;
    }
}
