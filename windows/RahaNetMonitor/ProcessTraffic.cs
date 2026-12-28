using Microsoft.Diagnostics.Tracing.Parsers;
using Microsoft.Diagnostics.Tracing.Session;
using System.Diagnostics;
using System.Net;
using System.Text.Json;

namespace RahaNetMonitor;

// Kernel events are opt-in. Never capture payloads. Only aggregate bytes persist.
internal sealed record ProcessUsage(string Program,int Pid,long Started,string Protocol,string Scope,long Rx,long Tx,int? Hour=null);
internal sealed class ProcessTraffic : IDisposable {
    readonly object gate=new();
    readonly string folder;
    TraceEventSession? active;
    readonly Dictionary<int,(string name,long start,long seen)> identities=new();
    readonly Dictionary<(DateTime day,int pid,long start,string protocol,string scope,int hour),ProcessUsage> buckets=new();
    DateTime last=DateTime.UtcNow;
    bool stopping;
    volatile string status=Ui.T("پایش برنامه‌ها متوقف است", "App monitor stopped");
    public string Status=>status;
    public volatile bool Ready;
    public ProcessTraffic(string root) {folder=Path.Combine(root,"processes");Directory.CreateDirectory(folder); foreach(var file in Directory.EnumerateFiles(folder,"????-??-??.jsonl")) if(File.GetLastWriteTimeUtc(file)<DateTime.UtcNow.AddDays(-30))File.Delete(file);}
    internal static string NetworkScope(IPAddress ip) {
        if(ip.IsIPv4MappedToIPv6)ip=ip.MapToIPv4();
        var b=ip.GetAddressBytes();
        if(IPAddress.IsLoopback(ip))return "Loopback";
        if(b.Length==16)return ip.IsIPv6LinkLocal || ip.IsIPv6Multicast || (b[0]&254)==252 || ip.Equals(IPAddress.IPv6Any) ? "LAN / special" : "Other IPv6";
        return b[0]==10 || b[0]==0 || b[0]>=224 || (b[0]==172 && b[1]>=16 && b[1]<=31) ||
            (b[0]==192 && b[1]==168) || (b[0]==169 && b[1]==254) || (b[0]==100 && b[1]>=64 && b[1]<128) ? "LAN / special":"Other IPv4";
    }
    void Record(DateTime at,int pid,int bytes,bool send,IPAddress peer,string protocol) {
        if(bytes<=0)return;
        var now=Environment.TickCount64;
        if(!identities.TryGetValue(pid,out var id) || now-id.seen>2500) {
            id=($"PID {pid}",0,now);
            try {
                using var process=Process.GetProcessById(pid);
                long started=process.StartTime.ToUniversalTime().Ticks;
                if(started<=at.ToUniversalTime().Ticks) id=(process.ProcessName,started,now);
            } catch(Exception ex) when(ex is InvalidOperationException or ArgumentException or System.ComponentModel.Win32Exception or NotSupportedException) {}
            if(identities.Count>8192)identities.Clear();
            identities[pid]=id;
        }
        var scope=NetworkScope(peer);
        var local=at.ToLocalTime();
        var key=(local.Date,pid,id.start,protocol,scope,local.Hour);
        lock(gate) {
            if(stopping)return;
            if(!buckets.TryGetValue(key,out var item))item=new(id.name,pid,id.start,protocol,scope,0,0,local.Hour);
            buckets[key]=item with { Rx=item.Rx+(send?0:bytes),Tx=item.Tx+(send?bytes:0) };
            if((DateTime.UtcNow-last).TotalSeconds>=15 || buckets.Count>4096)Flush();
        }
    }
    public void Capture() {
        try {
            if(TraceEventSession.IsElevated()!=true){status=Ui.T("برای ETW برنامه را با دسترسی مدیر اجرا کنید. آمار کارت شبکه فعال است.", "Administrator rights required for ETW. Adapter statistics are available.");return;}
            using var session=new TraceEventSession("RahaNetwork-"+Guid.NewGuid().ToString("N")){StopOnDispose=true};
            lock(gate) {
                if(stopping)return;
                active=session;
                session.EnableKernelProvider(KernelTraceEventParser.Keywords.NetworkTCPIP);
            }
            var kernel=session.Source.Kernel;
            kernel.TcpIpSend+=d=>Record(d.TimeStamp,d.ProcessID,d.size,true,d.daddr,"TCP");
            kernel.TcpIpRecv+=d=>Record(d.TimeStamp,d.ProcessID,d.size,false,d.saddr,"TCP");
            kernel.TcpIpSendIPV6+=d=>Record(d.TimeStamp,d.ProcessID,d.size,true,d.daddr,"TCP");
            kernel.TcpIpRecvIPV6+=d=>Record(d.TimeStamp,d.ProcessID,d.size,false,d.saddr,"TCP");
            kernel.UdpIpSend+=d=>Record(d.TimeStamp,d.ProcessID,d.size,true,d.daddr,"UDP");
            kernel.UdpIpRecv+=d=>Record(d.TimeStamp,d.ProcessID,d.size,false,d.saddr,"UDP");
            kernel.UdpIpSendIPV6+=d=>Record(d.TimeStamp,d.ProcessID,d.size,true,d.daddr,"UDP");
            kernel.UdpIpRecvIPV6+=d=>Record(d.TimeStamp,d.ProcessID,d.size,false,d.saddr,"UDP");
            status=Ui.T("پایش ETW فعال است • فقط زمان اجرای پایش", "ETW active • only while running");
            Ready=true;
            session.Source.Process();
            status=Ui.T("پایش متوقف شد", "Monitoring stopped");
        } catch(Exception ex){status=Ui.T("ثبت در دسترس نیست • ", "Recording unavailable • ")+ex.Message;}
        finally {lock(gate){active=null;try{Flush();}catch(Exception ex){status=ex.Message;}}}
    }
    string FileFor(DateTime day)=>Path.Combine(folder,day.ToString("yyyy-MM-dd",System.Globalization.CultureInfo.InvariantCulture)+".jsonl");
    void Flush() {
        foreach(var group in buckets.GroupBy(k=>k.Key.day).ToArray()) {
            File.AppendAllText(FileFor(group.Key),JsonSerializer.Serialize(group.Select(k=>k.Value).ToArray())+Environment.NewLine);
            foreach(var pair in group)buckets.Remove(pair.Key);
        }
        last=DateTime.UtcNow;
    }
    DateTime cachedDay, cachedWrite;
    long cachedSize=-1;
    List<ProcessUsage> cachedRows=new();
    static List<ProcessUsage> Combine(IEnumerable<ProcessUsage> items,bool hourly) =>
        items.GroupBy(p=>(p.Program,p.Pid,p.Started,p.Protocol,p.Scope,Hour:hourly?p.Hour:null))
            .Select(g=>g.First() with {Rx=g.Sum(p=>p.Rx),Tx=g.Sum(p=>p.Tx),Hour=g.Key.Hour})
            .OrderByDescending(p=>p.Rx+p.Tx).ToList();
    public List<ProcessUsage> Read(DateTime day,bool hourly=false) {
        List<ProcessUsage> items;
        lock(gate) {
            items=buckets.Where(p=>p.Key.day==day.Date).Select(p=>p.Value).ToList();
            var file=new FileInfo(FileFor(day));
            if(file.Exists) {
                if(cachedDay!=day.Date || cachedSize!=file.Length || cachedWrite!=file.LastWriteTimeUtc) {
                    var stored=new List<ProcessUsage>();
                    foreach(var line in File.ReadLines(file.FullName)) {
                        try {stored.AddRange(JsonSerializer.Deserialize<ProcessUsage[]>(line)??Array.Empty<ProcessUsage>());}
                        catch(JsonException){status=Ui.T("بخشی از تاریخچه خوانده نشد","Some history entries could not be read");}
                    }
                    cachedRows=Combine(stored,true);
                    cachedDay=day.Date;cachedSize=file.Length;cachedWrite=file.LastWriteTimeUtc;
                }
                items.AddRange(cachedRows);
            }
            if(active!=null)try{status=Ui.T("پایش ETW فعال • رویداد ازدست‌رفته ", "ETW active • lost events ")+active.EventsLost;}catch(InvalidOperationException){}
        }
        return Combine(items,hourly);
    }
    public void Dispose() {
        TraceEventSession? session;
        lock(gate){stopping=true;session=active;}
        try{session?.Stop();}catch(Exception ex){status=ex.Message;}
        lock(gate){try{Flush();}catch(Exception ex){status=ex.Message;}}
    }
}
internal sealed partial class Dashboard {
    ProcessTraffic? traffic;
    void AddProcessPage() {
        var panel=new Panel();
        var table=new DataGridView{Dock=DockStyle.Fill,ReadOnly=true,RowHeadersVisible=false,AllowUserToAddRows=false,AutoSizeColumnsMode=DataGridViewAutoSizeColumnsMode.Fill};
        foreach(var c in new[]{Ui.T("پردازش", "Process"),"PID",Ui.T("پروتکل", "Protocol"),Ui.T("محدوده", "Scope"),Ui.T("دریافت", "Received"),Ui.T("ارسال", "Sent")}) table.Columns.Add(c,c);
        var day=new DateTimePicker{Format=DateTimePickerFormat.Short,Width=140};
        var filter=new TextBox{PlaceholderText=Ui.T("نام یا PID", "Name or PID"),Width=135};
        var info=new Label{Dock=DockStyle.Bottom,Height=76};
        var records=new List<ProcessUsage>();
        var displayed=day.Value.Date;
        void Render(){
            var prior=table.CurrentRow?.Tag as ProcessUsage;
            table.Rows.Clear();
            foreach(var p in records.Where(p=>p.Program.Contains(filter.Text,StringComparison.OrdinalIgnoreCase)||p.Pid.ToString().Contains(filter.Text))){
                int ix=table.Rows.Add(p.Program,p.Pid,p.Protocol,p.Scope,Format(p.Rx),Format(p.Tx));
                table.Rows[ix].Tag=p;
                if(prior!=null && prior.Pid==p.Pid && prior.Started==p.Started && prior.Protocol==p.Protocol && prior.Scope==p.Scope)
                    table.CurrentCell=table.Rows[ix].Cells[0];
                if(p.Started>0)table.Rows[ix].Cells[0].ToolTipText=new DateTime(p.Started,DateTimeKind.Utc).ToLocalTime().ToString();
            }
        }
        bool loading=false;
        async void RefreshRows(){
            if(loading||IsDisposed||!panel.Visible)return;
            loading=true;
            try {
                var date=day.Value.Date;
                var source=traffic??=new ProcessTraffic(_history.Folder);
                var loaded=await Task.Run(()=>source.Read(date));
                if(IsDisposed || day.Value.Date!=date)return;
                displayed=date;
                records=loaded;
                info.Text=source.Status+Ui.T("\nهر ردیف مربوط به یک نمونهٔ پردازش و پروتکل است. Other الزاماً اینترنت عمومی نیست.", "\nEach row represents one process instance and protocol. Other does not necessarily mean Internet traffic.");
                Render();
            } catch(Exception e){if(!IsDisposed)info.Text=e.Message;}finally{loading=false;}
        }
        Task? running=null;
        var start=ActionButton(Ui.T("شروع پایش", "Start"),(_,_)=>{
            if(running?.IsCompleted==false)return;
            try {traffic?.Dispose();traffic=new ProcessTraffic(_history.Folder);running=Task.Run(traffic.Capture);info.Text=Ui.T("در حال شروع…", "Starting…");}
            catch(Exception e){info.Text=e.Message;}
        });
        var stop=ActionButton(Ui.T("توقف", "Stop"),(_,_)=>{traffic?.Dispose();RefreshRows();});
        var timer=new System.Windows.Forms.Timer{Interval=4000};
        timer.Tick+=(_,_)=>RefreshRows();
        panel.VisibleChanged+=(_,_)=>{timer.Enabled=panel.Visible && WindowState!=FormWindowState.Minimized;if(timer.Enabled)RefreshRows();};
        Resize+=(_,_)=>{if(!IsDisposed && !Disposing)timer.Enabled=panel.Visible && WindowState!=FormWindowState.Minimized;};
        day.ValueChanged+=(_,_)=>{records.Clear();Render();RefreshRows();}; filter.TextChanged+=(_,_)=>Render();
        panel.Controls.Add(table);panel.Controls.Add(info);
        var review=ActionButton(Ui.T("بررسی فایل و سرویس‌ها","File and services"),async(sender,_)=>{
            if(table.CurrentRow?.Tag is not ProcessUsage row)return;
            var button=(Button)sender!;
            button.Enabled=false;
            try {
                var details=await ProcessReview.Inspect(row);
                if(!IsDisposed)await ReviewFile(row,details);
            } catch(Exception e){if(!IsDisposed)MessageBox.Show(this,e.Message);}
            finally{if(!IsDisposed)button.Enabled=true;}
        });
        var export=ActionButton("Excel",(_,_)=>{
            var entries=table.Rows.Cast<DataGridViewRow>().Select(r=>r.Tag).OfType<ProcessUsage>().ToArray();
            if(entries.Length==0){MessageBox.Show(this,Ui.T("ردیفی برای صدور وجود ندارد","No rows to export"));return;}
            var dateText=DateText(displayed);
            SaveExcel(entries.Select(p=>new object[]{dateText,p.Program,p.Pid,p.Started>0?new DateTime(p.Started,DateTimeKind.Utc).ToString("O"):"",p.Protocol,p.Scope,p.Rx,p.Tx})
                .Prepend(new object[]{"Local date","Process","PID","Start UTC","Protocol","Scope","RX bytes","TX bytes"}),"Raha-apps-"+dateText);
        });
        panel.Controls.Add(Actions(start,stop,day,filter,ActionButton(Ui.T("بازخوانی", "Refresh"),(_,_)=>RefreshRows()),review,export));
        panel.Controls.Add(new Label{Dock=DockStyle.Top,Height=66,Text=Ui.T("مصرف برنامه‌ها   /   TCP و UDP • آزمایشی\nبا شروع پایش، نام و شناسهٔ پردازش و حجم ترافیک تا ۳۰ روز روی دستگاه ذخیره می‌شود.", "App traffic • TCP and UDP • experimental\nProcess names, IDs and byte totals are stored locally for up to 30 days when enabled.")});
        AddPage(Ui.T("برنامه‌ها", "Apps"),panel);
        FormClosed+=(_,_)=>{timer.Dispose();traffic?.Dispose();};
    }
}
