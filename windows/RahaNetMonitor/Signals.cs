using System.Net.NetworkInformation;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
namespace RahaNetMonitor;

internal static class Signals {
    // Persist a digest only, never DNS queries, visited websites or credentials.
    public static SecurityFinding Dns(string root) {
        var entries=NetworkInterface.GetAllNetworkInterfaces()
            .Where(n=>n.OperationalStatus==OperationalStatus.Up && n.NetworkInterfaceType!=NetworkInterfaceType.Loopback)
            .SelectMany(n=>n.GetIPProperties().DnsAddresses).Select(a=>a.ToString()).Distinct().OrderBy(a=>a).ToArray();
        if(entries.Length==0)return new(Ui.T("محدودیت", "Unavailable"),"DNS",Ui.T("سرور فعالی دریافت نشد", "No active servers found"),Ui.T("پس از اتصال دوباره بررسی کنید.", "Reconnect and try again."));
        var hash=Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(string.Join(",",entries))));
        var path=Path.Combine(root,"dns-digest.txt");
        bool changed=File.Exists(path)&&File.ReadAllText(path)!=hash;
        File.WriteAllText(path,hash);
        return new(changed?Ui.T("بررسی", "Review"):Ui.T("اطلاع", "Info"),"DNS",string.Join("  •  ",entries),
            changed?Ui.T("با بررسی قبل فرق دارد. تغییر شبکه یا VPN را بررسی کنید.", "Changed since last check. Review network and VPN changes."):Ui.T("سرورهای اعلام‌شده توسط رابط‌های فعال", "DNS servers on active adapters"));
    }
    public static List<SecurityFinding> Changes(List<ProcessUsage>[] days) {
        var results=new List<SecurityFinding>();
        var series=days.Select(rows=>rows.Where(r=>r.Started>0 && r.Scope.StartsWith("Other"))
            .GroupBy(r=>r.Program,StringComparer.OrdinalIgnoreCase)
            .ToDictionary(g=>g.Key,g=>g.Sum(row=>row.Tx),StringComparer.OrdinalIgnoreCase)).ToArray();
        if(series.Length==0)return results;
        int eligible=0;
        foreach(var pair in series[0]){
            var prior=series.Skip(1).Where(map=>map.ContainsKey(pair.Key)).Select(map=>map[pair.Key]).Order().ToArray();
            if(prior.Length<3)continue;
            eligible++;
            var median=(prior[prior.Length/2]/2d+prior[(prior.Length-1)/2]/2d);
            if(median>0 && pair.Value>=Math.Max(100L*1024*1024,2.5*median))
                results.Add(new(Ui.T("بررسی", "Review"),Ui.T("افزایش ارسال • ", "Upload spike • ")+pair.Key,Ui.T($"امروز {pair.Value/1048576:N0} MiB در برابر میانهٔ {median/1048576:N0} MiB", $"Today {pair.Value/1048576:N0} MiB vs median {median/1048576:N0} MiB"),
                    Ui.T("حجم مشاهده‌شده بر اساس نام پردازش است. مدت پایش و پشتیبان‌گیری را بررسی کنید. این نشانه به‌تنهایی تشخیص بدافزار نیست.", "Grouped by process name. Review monitoring time and backups. This alone does not indicate malware.")));
        }
        if(results.Count==0)results.Add(new(Ui.T("اطلاع", "Info"),Ui.T("الگوی ارسال", "Upload patterns"),eligible==0?Ui.T("هنوز سه روز پایش قابل مقایسه وجود ندارد.", "Fewer than three comparable days."):Ui.T("در پردازش‌های دارای سابقه جهشی دیده نشد.", "No spikes among processes with enough history."),Ui.T("برای مقایسه، پایش اختیاری برنامه‌ها را در روزهای مختلف فعال کنید.", "Enable process monitoring on multiple days.")));
        return results;
    }
}
