using System.Collections.Concurrent;
using System.Globalization;
using System.Net.NetworkInformation;
using System.Text;
using System.Text.Json;
using System.Windows.Forms;
using System.Drawing;
using System.Drawing.Drawing2D;

namespace RahaNetMonitor;

internal static class Program
{
    [STAThread]
    private static void Main()
    {
        if(Environment.GetCommandLineArgs().Contains("--verify")){
            try { Verification.Run(); }
            catch(Exception ex) { Console.Error.WriteLine(ex); Environment.ExitCode=1; }
            return;
        }
        var args=Environment.GetCommandLineArgs();
        if(args.Length==2 && args[1]=="--etw-test"){ EtwTest.Run("observed.txt"); return; }
        ApplicationConfiguration.Initialize();
        Application.Run(new Dashboard());
    }
}

internal sealed record AdapterSample(string Id, string Name, long Rx, long Tx);
internal sealed record AdapterDelta(string Name, long RxBytes, long TxBytes);
internal sealed record Sample(DateTimeOffset At, long RxBytesPerSec, long TxBytesPerSec,
    long TotalRxDelta, long TotalTxDelta, int ActiveAdapters, List<AdapterDelta> AdapterDeltas);

internal sealed class NetCollector
{
    private readonly Dictionary<string, AdapterSample> _previous = new();
    private DateTimeOffset? _last;

    public Sample Collect()
    {
        var now = DateTimeOffset.UtcNow;
        var current = NetworkInterface.GetAllNetworkInterfaces()
            .Where(a => a.OperationalStatus == OperationalStatus.Up &&
                        a.NetworkInterfaceType != NetworkInterfaceType.Loopback &&
                        a.NetworkInterfaceType != NetworkInterfaceType.Tunnel)
            .Select(a => { var s = a.GetIPv4Statistics(); return new AdapterSample(a.Id, a.Name, s.BytesReceived, s.BytesSent); })
            .ToList();
        var duration = _last.HasValue ? (now - _last.Value).TotalSeconds : 0;
        long rx = 0, tx = 0;
        var deltas = new List<AdapterDelta>();
        foreach (var a in current)
        {
            if (_previous.TryGetValue(a.Id, out var prev))
            {
                // Discontinuities caused by driver reset / counter wrap are not treated as traffic.
                long dr = a.Rx >= prev.Rx ? a.Rx - prev.Rx : 0;
                long dt = a.Tx >= prev.Tx ? a.Tx - prev.Tx : 0;
                rx += dr; tx += dt;
                deltas.Add(new AdapterDelta(a.Name, dr, dt));
            }
        }
        _previous.Clear();
        foreach (var a in current) _previous[a.Id] = a;
        _last = now;
        return new Sample(now, duration > 0 ? (long)(rx / duration) : 0,
            duration > 0 ? (long)(tx / duration) : 0, rx, tx, current.Count, deltas);
    }
}

internal sealed class JsonlHistory
{
    public string Folder { get; } = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "RahaNetMonitor");
    public JsonlHistory() => Directory.CreateDirectory(Folder);
    public IEnumerable<Sample> Read(DateTime from, DateTime until)
    {
        for (var day = from.Date; day <= until.Date; day = day.AddDays(1))
        {
            // Legacy files were written using the local date; explicitly scan the
            // local-day files, including UTC rollover samples.
            var filename = Path.Combine(Folder, $"traffic-{day:yyyy-MM-dd}.jsonl");
            if (!File.Exists(filename)) continue;
            foreach (var line in File.ReadLines(filename))
            {
                Sample? sample = null;
                try { sample = JsonSerializer.Deserialize<Sample>(line); }
                catch (JsonException) { /* ignore incomplete trailing lines */ }
                if (sample != null && sample.At.ToLocalTime().DateTime >= from && sample.At.ToLocalTime().DateTime <= until) yield return sample;
            }
        }
    }
    public void Append(Sample sample)
    {
        var filename = Path.Combine(Folder, $"traffic-{sample.At.ToLocalTime():yyyy-MM-dd}.jsonl");
        File.AppendAllText(filename, JsonSerializer.Serialize(sample) + Environment.NewLine, new UTF8Encoding(false));
    }
}

internal sealed class TrafficGraph : Control
{
    private readonly Queue<(double Rx, double Tx)> _history = new();
    public TrafficGraph() { DoubleBuffered = true; BackColor = Color.FromArgb(24, 29, 41); }
    public void Add(long rx, long tx)
    {
        _history.Enqueue((rx, tx));
        while (_history.Count > 90) _history.Dequeue();
        Invalidate();
    }
    protected override void OnPaint(PaintEventArgs e)
    {
        base.OnPaint(e);
        if (Height < 16 || Width < 16) return;
        var g = e.Graphics; g.SmoothingMode = SmoothingMode.AntiAlias;
        using var gridPen = new Pen(Color.FromArgb(48, 57, 73));
        for (int i = 1; i < 5; i++) { float y = Height * i / 5f; g.DrawLine(gridPen, 0, y, Width, y); }
        var a = _history.ToArray(); if (a.Length < 2) return;
        double max = Math.Max(1, a.Max(t => Math.Max(t.Rx, t.Tx)) * 1.15);
        Draw(a.Select(t => t.Rx).ToArray(), Color.FromArgb(65, 200, 158));
        Draw(a.Select(t => t.Tx).ToArray(), Color.FromArgb(94, 166, 241));
        void Draw(double[] v, Color color)
        {
            using var p = new Pen(color, 2.5f);
            var points = v.Select((n, i) => new PointF((float)i / Math.Max(1, v.Length - 1) * (Width - 10) + 5,
                Math.Clamp((float)(Height - 8 - n / max * (Height - 16)), 5, Height - 5))).ToArray();
            if (points.Length >= 2) g.DrawLines(p, points);
        }
    }
}

internal sealed partial class Dashboard : Form
{
    private readonly NetCollector _collector = new();
    private readonly JsonlHistory _history = new();
    private readonly System.Windows.Forms.Timer _timer = new() { Interval = 1000 };
    private readonly Label _down = NewLabel(Ui.T("در حال اندازه‌گیری…", "Measuring…"), 22, Color.FromArgb(65, 200, 158));
    private readonly Label _up = NewLabel(Ui.T("در حال اندازه‌گیری…", "Measuring…"), 22, Color.FromArgb(94, 166, 241));
    private readonly Label _total = NewLabel("۰ B", 12, Color.WhiteSmoke);

    private readonly TrafficGraph _graph = new() { Dock = DockStyle.Fill, Margin = new Padding(8) };
    private readonly DataGridView _adapters = new() { Dock = DockStyle.Fill, ReadOnly = true,
        AutoSizeColumnsMode = DataGridViewAutoSizeColumnsMode.Fill, BackgroundColor = Color.FromArgb(24, 29, 41),
        ForeColor = Color.White, GridColor = Color.FromArgb(50, 57, 72), BorderStyle = BorderStyle.None,
        AllowUserToAddRows = false, RowHeadersVisible = false, SelectionMode = DataGridViewSelectionMode.FullRowSelect };
    private long _sessionRx, _sessionTx;
    private DateTimeOffset _lastHistoryWrite = DateTimeOffset.MinValue;
    private long _pendingRx, _pendingTx, _peakRx, _peakTx;
    private DateTime _pendingLocalDay = DateTime.MinValue;
    private readonly DateTimePicker _historyDay = new() { Format = DateTimePickerFormat.Short, Width = 120 };
    private readonly Button _historyButton = new() { Text = Ui.T("نمایش گزارش روز", "Daily report"), AutoSize = true };
    private readonly Button _exportButton = new() { Text = Ui.T("خروجی CSV", "Export CSV"), AutoSize = true };
    private readonly Button _connectionsButton = new() { Text = Ui.T("اتصال‌های TCP برنامه‌ها", "TCP connections"), AutoSize = true };
    public Dashboard()
    {
        LayoutDashboard();
        _timer.Tick += async (_, _) => await SampleAsync();
        Shown += async (_, _) => { try { var start=today; var totals=await Task.Run(() => _history.Read(start,start.AddDays(1).AddTicks(-1)).Aggregate((rx:0L,tx:0L),(a,b)=>(a.rx+b.TotalRxDelta,a.tx+b.TotalTxDelta))); _sessionRx=totals.rx; _sessionTx=totals.tx; } catch(Exception ex) { Text=ex.Message; } if(IsDisposed)return; await SampleAsync(); if (!IsDisposed) _timer.Start(); };
        FormClosed += (_, _) => {
            _timer.Stop(); _timer.Dispose();
            tray.Visible=false; tray.Dispose();
            try { FlushPendingHistory(); } catch (Exception e) { System.Diagnostics.Debug.WriteLine(e); }
        };
    }
    private void FlushPendingHistory()
    {
        if (_pendingRx == 0 && _pendingTx == 0) return;
        var now = DateTimeOffset.UtcNow;
        // At midnight, assign pending bytes to the previous local day.
        if (_pendingLocalDay != DateTime.MinValue && now.ToLocalTime().Date != _pendingLocalDay)
        {
            var endOfDay = _pendingLocalDay.AddDays(1).AddTicks(-1);
            now = new DateTimeOffset(endOfDay, TimeZoneInfo.Local.GetUtcOffset(endOfDay));
        }
        _history.Append(new Sample(now, _peakRx, _peakTx, _pendingRx, _pendingTx, 0, new()));
        _pendingRx = 0;
        _pendingTx = 0; _peakRx = _peakTx = 0;
    }
    private DateTime warningDay;
    private bool busy;
    private async Task SampleAsync()
    {
        try
        {
            if (busy) return;
            busy = true;
            Sample s;
            try { s = await Task.Run(_collector.Collect); } finally { busy = false; }
            if (IsDisposed || Disposing) return;
            if (s.At.ToLocalTime().Date != today) { today = s.At.ToLocalTime().Date; _sessionRx = _sessionTx = 0; } _sessionRx += s.TotalRxDelta; _sessionTx += s.TotalTxDelta;
            _down.Text = Format(s.RxBytesPerSec) + "/s"; _up.Text = Format(s.TxBytesPerSec) + "/s";
            _total.Text = $"↓ {Format(_sessionRx)}    ↑ {Format(_sessionTx)}";
            tray.Text = $"Raha  ↓ {_down.Text}   ↑ {_up.Text}";
            if(options.Limit>0 && _sessionRx+_sessionTx>=options.Limit*1024L*1024L && warningDay!=today){
                warningDay=today;tray.ShowBalloonTip(5000,Ui.T("سقف مصرف امروز", "Daily budget"),_total.Text,ToolTipIcon.Warning);
            }
            if (DateTime.UtcNow >= next) { tray.ShowBalloonTip(5000,Ui.T("مصرف امروز", "Today's usage"),_total.Text,ToolTipIcon.Info); next=DateTime.UtcNow.AddMinutes(options.Minutes); }
            if (Visible && current == 0) {
                _graph.Add(s.RxBytesPerSec, s.TxBytesPerSec);
            if (_adapters.RowCount != s.AdapterDeltas.Count) _adapters.RowCount = s.AdapterDeltas.Count;
            int row = 0;
            foreach (var a in s.AdapterDeltas)
                _adapters.Rows[row++].SetValues(a.Name, Format(a.RxBytes), Format(a.TxBytes));
            }
            // Batch disk writes to one sample per ~10s while retaining byte totals.
            // Never attribute the previous day's pending traffic to the next day.
            var localDay = s.At.ToLocalTime().Date;
            if (_pendingLocalDay != DateTime.MinValue && localDay != _pendingLocalDay)
                FlushPendingHistory();
            _pendingLocalDay = localDay;
            _peakRx = Math.Max(_peakRx, s.RxBytesPerSec); _peakTx = Math.Max(_peakTx, s.TxBytesPerSec);
            _pendingRx += s.TotalRxDelta; _pendingTx += s.TotalTxDelta;
            if (s.At - _lastHistoryWrite >= TimeSpan.FromSeconds(10))
            {
                var aggregate = s with { RxBytesPerSec = _peakRx, TxBytesPerSec = _peakTx, TotalRxDelta = _pendingRx, TotalTxDelta = _pendingTx };
                if (_pendingRx != 0 || _pendingTx != 0) _history.Append(aggregate);
                _pendingRx = 0; _pendingTx = 0; _peakRx = _peakTx = 0; _lastHistoryWrite = s.At;
            }
        }
        catch (Exception ex) { _down.Text = Ui.T("خطا در خواندن شبکه", "Network error"); Text = "Raha Net Monitor — " + ex.Message; }
    }
    private Task<List<Sample>> SelectedDay() {
        FlushPendingHistory();
        var end = _historyDay.Value.Date.AddDays(1);
        var start = end.AddDays(-new[] { 1, 7, 30 }[span.SelectedIndex]);
        return Task.Run(() => _history.Read(start,end.AddTicks(-1)).ToList());
    }
    private async void ShowHistory()
    {
        try
        {
            var rows = await SelectedDay();
            long rx = rows.Sum(x => x.TotalRxDelta), tx = rows.Sum(x => x.TotalTxDelta);
            var peakRx = rows.Count == 0 ? 0 : rows.Max(x => x.RxBytesPerSec);
            var peakTx = rows.Count == 0 ? 0 : rows.Max(x => x.TxBytesPerSec);
            report.Text = Ui.T($"تعداد نمونه‌ها: {rows.Count}\nدریافت: {Format(rx)}\nارسال: {Format(tx)}\nبیشترین سرعت دریافت: {Format(peakRx)}/s\nبیشترین سرعت ارسال: {Format(peakTx)}/s\n\nاین آمار شامل ترافیک شبکهٔ محلی هم هست. ساعات فاقد نمونه در مجموع محاسبه نشده‌اند.", $"Samples  {rows.Count}\nReceived  {Format(rx)}\nSent  {Format(tx)}\nPeak download  {Format(peakRx)}/s\nPeak upload  {Format(peakTx)}/s\n\nIncludes LAN traffic. Hours without samples are omitted.");
        }
        catch (Exception ex) { MessageBox.Show(this, ex.Message, Ui.T("خطا در خواندن تاریخچه", "History error")); }
    }
    private async void ExportHistory()
    {
        try
        {
            var rows = await SelectedDay();
            if (IsDisposed) return;
            using var dialog = new SaveFileDialog { Filter = "CSV files|*.csv", FileName = $"raha-traffic-{_historyDay.Value:yyyy-MM-dd}.csv" };
            if (dialog.ShowDialog(this) != DialogResult.OK) return;
            var destination=dialog.FileName;
            await Task.Run(() => {
            using var sw = new StreamWriter(destination, false, new UTF8Encoding(true));
            sw.WriteLine("utc_timestamp,download_bytes_per_sec,upload_bytes_per_sec,download_delta_bytes,upload_delta_bytes,active_adapters");
            foreach (var row in rows)
                sw.WriteLine($"{row.At:O},{row.RxBytesPerSec},{row.TxBytesPerSec},{row.TotalRxDelta},{row.TotalTxDelta},{row.ActiveAdapters}");
            });
            MessageBox.Show(this, Ui.T($"{rows.Count} ردیف صادر شد.", $"Exported {rows.Count} rows."), Ui.T("خروجی CSV", "Export CSV"));
        }
        catch (Exception ex) { MessageBox.Show(this, ex.Message, Ui.T("خطا در صدور فایل", "Cannot export file")); }
    }
    private static Panel Card(string title, Control value)
    {
        var panel = new Panel { Dock = DockStyle.Fill, BackColor = Color.FromArgb(24, 29, 41), Margin = new Padding(6), Padding = new Padding(14) };
        var caption = NewLabel(title, 11, Color.Silver); caption.Dock = DockStyle.Top; caption.Height = 34;
        value.Dock = DockStyle.Fill; panel.Controls.Add(value); panel.Controls.Add(caption); return panel;
    }
    private static Label NewLabel(string s, float size, Color color) => new() { Text = s, Font = Brand.Font(size), ForeColor = color, TextAlign = ContentAlignment.MiddleRight, AutoSize = false, Dock = DockStyle.Fill };
    private static string Format(long b)
    {
        double n = b; string[] units = ["B", "KB", "MB", "GB", "TB"]; int i = 0;
        while (n >= 1024 && i < units.Length - 1) { n /= 1024; i++; }
        return $"{n:0.##} {units[i]}";
    }
}
