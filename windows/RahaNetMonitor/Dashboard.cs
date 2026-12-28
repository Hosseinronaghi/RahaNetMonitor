using System.Drawing.Text;
using System.Runtime.InteropServices;
using System.Reflection;
using System.Text.Json;
namespace RahaNetMonitor;

internal static class Brand {
    [DllImport("gdi32.dll")]
    static extern IntPtr AddFontMemResourceEx(IntPtr data,uint length,IntPtr reserved,ref uint count);
    private static readonly PrivateFontCollection fonts = new();
    private static readonly IntPtr memory;
    static Brand() {
        using var data=Assembly.GetExecutingAssembly().GetManifestResourceStream("Vazirmatn.ttf")!;
        var bytes=new byte[data.Length]; data.ReadExactly(bytes);
        memory=Marshal.AllocCoTaskMem(bytes.Length);
        Marshal.Copy(bytes,0,memory,bytes.Length);
        uint count=0;
        AddFontMemResourceEx(memory,(uint)bytes.Length,IntPtr.Zero,ref count);
        fonts.AddMemoryFont(memory,bytes.Length);
    }
    public static Font Font(float size)=>new(fonts.Families[0],size,FontStyle.Regular);
}
internal sealed record Options(int Minutes=60, int Theme=0, bool HideOnMinimize=true,int Limit=0);
internal sealed partial class Dashboard {
    readonly NotifyIcon tray=new();
    readonly ComboBox span=new();
    readonly Label report=NewLabel("برای دیدن مجموع و اوج سرعت، بازه را انتخاب کنید.",12,Color.Gray);
    readonly Panel main=new(){Dock=DockStyle.Fill, Padding=new(22)};
    readonly FlowLayoutPanel menu=new(){Dock=DockStyle.Right,Width=182,FlowDirection=FlowDirection.TopDown,WrapContents=false,Padding=new(9,22,9,8),AutoScroll=true};
    readonly List<Control> pages=new();
    readonly List<Button> buttons=new();
    DateTime today=DateTime.Today;
    int current;
    Options options=new();
    string SettingsPath=>Path.Combine(_history.Folder,"preferences.json");
    bool Dark=>options.Theme==1 || (options.Theme==0 && SystemColors.Window.GetBrightness()<0.5);
    Color Base=>Dark?Color.FromArgb(12,23,36):Color.FromArgb(241,246,249);
    Color Paper=>Dark?Color.FromArgb(22,38,56):Color.White;
    Color Ink=>Dark?Color.WhiteSmoke:Color.FromArgb(21,46,69);
    Color Accent=>Dark?Color.FromArgb(82,221,197):Color.FromArgb(0,117,109);
    static Button ActionButton(string s,EventHandler handler) {
        var b=new Button{Text=s,FlatStyle=FlatStyle.Flat,AutoSize=true,Height=43,MinimumSize=new(112,42),Padding=new(8,3,8,3),Margin=new(4)};
        b.FlatAppearance.BorderSize=0; b.Click+=handler; return b;
    }
    static FlowLayoutPanel Actions(params Control[] items) {
        var flow=new FlowLayoutPanel{Dock=DockStyle.Top,AutoSize=true,WrapContents=true,Padding=new(4),Margin=new(4)};
        flow.Controls.AddRange(items); return flow;
    }
    static ComboBox Pick(string[] choices,int selected,Action<int> changed) {
        var box=new ComboBox{DropDownStyle=ComboBoxStyle.DropDownList,Width=175,Margin=new(8,12,8,8)};
        box.Items.AddRange(choices); box.SelectedIndex=Math.Max(0,selected);
        box.SelectedIndexChanged+=(_,_)=>changed(box.SelectedIndex);
        return box;
    }
    void SaveOptions() {
        try { File.WriteAllText(SettingsPath+".new",JsonSerializer.Serialize(options)); File.Move(SettingsPath+".new",SettingsPath,true); }
        catch(IOException e) {MessageBox.Show(e.Message);}
    }
    void AddPage(string name,Control content) {
        int index=pages.Count;
        var button=ActionButton(name,(_,_)=>OpenPage(index));
        button.AutoSize=false; button.Width=149; button.Height=48; button.TextAlign=ContentAlignment.MiddleRight;
        menu.Controls.Add(button); buttons.Add(button);
        pages.Add(content); content.Dock=DockStyle.Fill; content.Visible=false;main.Controls.Add(content);
    }
    void OpenPage(int i) {
        current=i;
        for(int k=0;k<pages.Count;k++){
            pages[k].Visible=k==i; buttons[k].BackColor=k==i?Color.FromArgb(9,112,108):Paper; buttons[k].ForeColor=k==i?Color.White:Ink;
        }
        pages[i].BringToFront();
    }
    void Palette(Control root) {
        root.BackColor=root==menu || root is Button or ComboBox || root.Tag as string=="surface" ? Paper:Base;
        root.ForeColor=Ink;
        if(root is Label && root.Parent?.Tag as string=="surface") root.BackColor=Paper;
        if(root is DataGridView grid) {
            grid.EnableHeadersVisualStyles=false;
            grid.BackgroundColor=grid.DefaultCellStyle.BackColor=Paper;
            grid.DefaultCellStyle.ForeColor=Ink;
            grid.GridColor=Base; grid.DefaultCellStyle.SelectionBackColor=Color.Teal;
            grid.ColumnHeadersDefaultCellStyle.BackColor=Color.FromArgb(21,56,78);
            grid.ColumnHeadersDefaultCellStyle.ForeColor=Color.White;
            grid.ColumnHeadersHeight=40; grid.RowTemplate.Height=36;
        }
        foreach(Control child in root.Controls)Palette(child);
    }
    void Theme() {
        Palette(this); _down.ForeColor=Accent;
        _up.ForeColor=Dark?Color.LightSkyBlue:Color.FromArgb(31,98,172);
        _graph.BackColor=Color.FromArgb(20,37,54);OpenPage(current);
    }
    void LayoutDashboard() {
        try { if(File.Exists(SettingsPath))options=JsonSerializer.Deserialize<Options>(File.ReadAllText(SettingsPath))??new(); } catch(Exception e) {System.Diagnostics.Debug.WriteLine(e);}
        Text="رها   •   پایش شبکه    "+Application.ProductVersion.Split('+')[0];
        Icon=RahaBrandIcon.Create(); AutoScaleMode=AutoScaleMode.Dpi; Font=Brand.Font(10);
        RightToLeft=RightToLeft.Yes; RightToLeftLayout=true;
        MinimumSize=new(880,640); Size=new(1120,750); StartPosition=FormStartPosition.CenterScreen;
        Controls.Add(main);Controls.Add(menu);
        menu.Controls.Add(new PictureBox {Image=Icon.ToBitmap(),SizeMode=PictureBoxSizeMode.Zoom,Width=142,Height=54});
        menu.Controls.Add(new Label {Text="رها نت‌مانیتور",Font=Brand.Font(14),Width=148,Height=64,TextAlign=ContentAlignment.MiddleCenter});
        var home=new TableLayoutPanel{ColumnCount=1,RowCount=6};
        foreach(int n in new[]{58,120,40,-56,40,-44})home.RowStyles.Add(new(n>0?SizeType.Absolute:SizeType.Percent,Math.Abs(n)));
        home.Controls.Add(NewLabel("نمای امروز   /   ترافیک ثبت‌شدهٔ شبکه",16,Ink),0,0);
        var cards=new TableLayoutPanel{ColumnCount=3, Dock=DockStyle.Fill};
        foreach(int w in new[]{30,30,40})cards.ColumnStyles.Add(new(SizeType.Percent,w));
        void Metric(int i,string label,Label value) {var panel=Card(label,value);panel.Tag="surface";cards.Controls.Add(panel,i,0);}
        Metric(0,"دریافت در ثانیه",_down);Metric(1,"ارسال در ثانیه",_up);Metric(2,"مجموع امروز با احتساب شبکهٔ محلی",_total);
        home.Controls.Add(cards,0,1); home.Controls.Add(NewLabel("۹۰ نمونهٔ اخیر    •    سبز دریافت    /    آبی ارسال",11,Ink),0,2);
        home.Controls.Add(_graph,0,3);
        home.Controls.Add(NewLabel("رابط‌های فعال   /   حجم در آخرین بازهٔ ثبت",11,Ink),0,4);
        foreach(var title in new[]{"رابط شبکه","دریافت","ارسال"})_adapters.Columns.Add("c"+_adapters.ColumnCount,title);
        home.Controls.Add(_adapters,0,5); AddPage("نمای امروز",home);
        AddProcessPage();
        var con=new Panel();
        _connectionsButton.Click+=(_,_)=>new ConnectionsWindow().Show(this);
        con.Controls.Add(NewLabel("ارتباط‌های TCP / IPv4 همراه پردازش و مقصد\nاین فهرست تعداد بایت هر اتصال را نشان نمی‌دهد.",12,Ink));
        con.Controls.Add(Actions(_connectionsButton));AddPage("اتصال‌ها",con);
        AddSecurityPage();
        span.DropDownStyle=ComboBoxStyle.DropDownList;span.Items.AddRange(new[]{"یک روز","۷ روز","۳۰ روز"});span.SelectedIndex=0;
        _historyButton.Text="نمایش گزارش"; _historyButton.Click+=(_,_)=>ShowHistory(); _exportButton.Click+=(_,_)=>ExportHistory();
        var reports=new Panel();reports.Controls.Add(report);
        reports.Controls.Add(Actions(_historyDay,span,_historyButton,_exportButton,ActionButton("پوشهٔ تاریخچه",(_,_)=>System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(_history.Folder){UseShellExecute=true}))));
        reports.Controls.Add(new Label{Text="گزارش شبکه   /   تاریخ پایان و طول بازه",Dock=DockStyle.Top,Height=60,Font=Brand.Font(15)});
        AddPage("گزارش‌ها",reports);
        int[] choices={30,60,180,360,720,1440};
        var settings=new FlowLayoutPanel{FlowDirection=FlowDirection.TopDown,WrapContents=false,AutoScroll=true};
        settings.Controls.Add(new Label{Text="تنظیمات رها",AutoSize=true,Font=Brand.Font(17)});
        settings.Controls.Add(Pick(new[]{"هماهنگ با ویندوز","تیره","روشن"},Math.Clamp(options.Theme,0,2),i=>{options=options with{Theme=i};SaveOptions();Theme();}));
        settings.Controls.Add(new Label{Text="فاصلهٔ نمایش خلاصهٔ مصرف هنگام اجرای برنامه",AutoSize=true});
        settings.Controls.Add(Pick(new[]{"۳۰ دقیقه","۱ ساعت","۳ ساعت","۶ ساعت","۱۲ ساعت","۲۴ ساعت"},Array.IndexOf(choices,options.Minutes),i=>{options=options with{Minutes=choices[i]};SaveOptions();next=DateTime.UtcNow.AddMinutes(options.Minutes);}));
        var hide=new CheckBox{Text="با کوچک‌کردن پنجره کنار ساعت بماند",AutoSize=true,Checked=options.HideOnMinimize};
        hide.CheckedChanged+=(_,_)=>{options=options with{HideOnMinimize=hide.Checked};SaveOptions();};settings.Controls.Add(hide);
        settings.Controls.Add(new Label {AutoSize=true,Text="هشدار مصرف روزانه • مبی‌بایت"});
        int[] budgets={0,500,1024,2048,5120,10240};
        settings.Controls.Add(Pick(new[]{"خاموش","۵۰۰","۱۰۲۴","۲۰۴۸","۵۱۲۰","۱۰۲۴۰"},Array.IndexOf(budgets,options.Limit),i=>{options=options with{Limit=budgets[i]};SaveOptions();}));
        AddArchive(settings);
        AddPage("تنظیمات",settings);
        Theme();
        tray.Icon=Icon;tray.Visible=true;tray.Text="Raha Net Monitor";tray.ContextMenuStrip=new ContextMenuStrip();
        void Restore(){Show();WindowState=FormWindowState.Normal;Activate();}
        tray.DoubleClick+=(_,_)=>Restore();
        tray.ContextMenuStrip.Items.Add("باز کردن",null,(_,_)=>Restore());tray.ContextMenuStrip.Items.Add("خروج",null,(_,_)=>Close());
        Resize+=(_,_)=>{if(WindowState==FormWindowState.Minimized && options.HideOnMinimize)Hide();};
        next=DateTime.UtcNow.AddMinutes(options.Minutes);
    }
    DateTime next;
}
