using System.Drawing.Printing;
using System.IO.Compression;
using System.Reflection;
using System.Xml;
using System.Globalization;

namespace RahaNetMonitor;

internal sealed record DailyTraffic(DateTime Day, long Rx, long Tx, long MaxRx, long MaxTx, int Count) {
    public static DailyTraffic[] Summarize(IEnumerable<Sample> events) =>
        events.GroupBy(s=>s.At.LocalDateTime.Date).OrderBy(g=>g.Key)
            .Select(g=>new DailyTraffic(g.Key,g.Sum(s=>s.TotalRxDelta),g.Sum(s=>s.TotalTxDelta),
                g.Max(s=>s.RxBytesPerSec),g.Max(s=>s.TxBytesPerSec),g.Count())).ToArray();
    public static double? RemainingDays(long limit,long used,IReadOnlyList<DailyTraffic> previous) {
        if(limit<=0 || previous.Count<3)return null;
        var rate=previous.Average(d=>(double)d.Rx+d.Tx);
        return rate<=0 ? null : Math.Max(0,limit-used)/rate;
    }
}
internal static class Workbook {
    const string Schema="http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    public static void Write(Stream stream,IEnumerable<object[]> data) {
        using var zip=new ZipArchive(stream,ZipArchiveMode.Create,true);
        foreach(var (asset,path) in new[]{("types","[Content_Types].xml"),("root","_rels/.rels"),
            ("book","xl/workbook.xml"),("sheet","xl/_rels/workbook.xml.rels")}) {
            using var input=Assembly.GetExecutingAssembly().GetManifestResourceStream($"workbook.{asset}.xml")
                ??throw new InvalidOperationException(asset);
            using var output=zip.CreateEntry(path).Open();
            input.CopyTo(output);
        }
        using var sheet=zip.CreateEntry("xl/worksheets/sheet1.xml").Open();
        using var xml=XmlWriter.Create(sheet);
        xml.WriteStartElement("worksheet",Schema);
        xml.WriteStartElement("cols",Schema);
        xml.WriteStartElement("col",Schema);
        xml.WriteAttributeString("min","1");xml.WriteAttributeString("max","8");
        xml.WriteAttributeString("width","25");xml.WriteAttributeString("customWidth","1");
        xml.WriteEndElement();xml.WriteEndElement();
        xml.WriteStartElement("sheetData",Schema);
        int count=0;
        foreach(var row in data) {
            if(++count>1048576)throw new InvalidDataException("Excel row limit");
            xml.WriteStartElement("row",Schema);
            foreach(var cell in row) {
                xml.WriteStartElement("c",Schema);
                if(cell is long or int)
                    xml.WriteElementString("v",Schema,Convert.ToString(cell,CultureInfo.InvariantCulture));
                else {
                    xml.WriteAttributeString("t","inlineStr");
                    xml.WriteStartElement("is",Schema);
                    xml.WriteElementString("t",Schema,cell.ToString());
                    xml.WriteEndElement();
                }
                xml.WriteEndElement();
            }
            xml.WriteEndElement();
        }
        xml.WriteEndElement();xml.WriteEndElement();
    }
}
internal sealed partial class Dashboard {
    static string DateText(DateTime day)=>day.ToString("yyyy-MM-dd",CultureInfo.InvariantCulture);
    async void SaveExcel(IEnumerable<object[]> rows,string filename) {
        using var dialog=new SaveFileDialog{Filter="Excel|*.xlsx",FileName=filename+".xlsx"};
        if(dialog.ShowDialog(this)!=DialogResult.OK)return;
        var path=dialog.FileName;
        try {
            await Task.Run(()=>{
                var tmp=path+"."+Guid.NewGuid().ToString("N")+".tmp";
                try {
                    using(var file=File.Open(tmp,FileMode.CreateNew,FileAccess.Write))Workbook.Write(file,rows);
                    File.Move(tmp,path,true);
                } finally {File.Delete(tmp);}
            });
            if(!IsDisposed)MessageBox.Show(this,Ui.T("گزارش ذخیره شد","Report saved"));
        } catch(Exception e) {if(!IsDisposed)MessageBox.Show(this,e.Message);}
    }
    async void ExportRange(bool print) {
        try {
            var name="Raha-"+DateText(_historyDay.Value);
            var rows=await SelectedDay();
            var days=await Task.Run(()=>DailyTraffic.Summarize(rows));
            if(IsDisposed)return;
            if(days.Length==0){MessageBox.Show(this,Ui.T("بازهٔ انتخابی داده ندارد","No readings in this period"));return;}
            if(print){PrintDays(days);return;}
            SaveExcel(days.Select(d=>new object[]{DateText(d.Day),d.Rx,d.Tx,d.MaxRx,d.MaxTx,d.Count})
                .Prepend(new object[]{"Local date","RX bytes","TX bytes","Peak RX bytes/s","Peak TX bytes/s","Samples"}),name);
        } catch(Exception e){if(!IsDisposed)MessageBox.Show(this,e.Message);}
    }
    void PrintDays(DailyTraffic[] days) {
        using var doc=new PrintDocument{DocumentName="Raha usage"};
        var printer=PrinterSettings.InstalledPrinters.Cast<string>().FirstOrDefault(p=>p=="Microsoft Print to PDF");
        if(printer!=null)doc.PrinterSettings.PrinterName=printer;
        using var dialog=new PrintDialog{Document=doc,UseEXDialog=true};
        if(dialog.ShowDialog(this)!=DialogResult.OK)return;
        using var heading=Brand.Font(15);
        using var body=Brand.Font(10);
        using var fmt=new StringFormat{Alignment=StringAlignment.Center,Trimming=StringTrimming.EllipsisCharacter,FormatFlags=StringFormatFlags.NoWrap};
        int index=0;
        doc.PrintPage+=(_,e)=>{
            var g=e.Graphics??throw new InvalidOperationException();
            var r=e.MarginBounds;
            if(r.Width<420 || r.Height<220) throw new InvalidOperationException(Ui.T("کاغذ بزرگ‌تری انتخاب کنید","Choose larger paper"));
            int y=r.Top;
            void Row(Font font,Brush brush,params string[] values) {
                float width=r.Width/(float)values.Length;
                for(int i=0;i<values.Length;i++)g.DrawString(values[i],font,brush,new RectangleF(r.Left+i*width,y,width,28),fmt);
                y+=28;
            }
            Row(heading,Brushes.Teal,"Raha Net Monitor");
            Row(body,Brushes.Black,Ui.T("ترافیک ثبت‌شده شامل شبکهٔ محلی است. روزهای بدون داده حذف شده‌اند.","Includes LAN. Days without readings are omitted."));
            Row(body,Brushes.Teal,Ui.T("روز","Date"),Ui.T("دریافت","Received"),Ui.T("ارسال","Sent"),Ui.T("اوج دریافت","Peak RX"),Ui.T("اوج ارسال","Peak TX"));
            while(index<days.Length && y<=r.Bottom-64) {
                var d=days[index++];
                Row(body,Brushes.Black,DateText(d.Day),Format(d.Rx),Format(d.Tx),Format(d.MaxRx)+"/s",Format(d.MaxTx)+"/s");
            }
            e.HasMorePages=index<days.Length;
            if(!e.HasMorePages)Row(body,Brushes.Teal,Ui.T("کل بازه","Period"),Format(days.Sum(d=>d.Rx)),Format(days.Sum(d=>d.Tx)),"","");
        };
        doc.Print();
    }
    async void MonthlyEstimate() {
        if(options.MonthGiB<=0){report.Text=Ui.T("سقف ماهانه را در تنظیمات انتخاب کنید.","Set the monthly budget in Preferences.");return;}
        try {
            FlushPendingHistory();
            var now=DateTime.Now;
            var start=new DateTime(now.Year,now.Month,1);
            var limit=options.MonthGiB*1073741824L;
            var data=await Task.Run(()=>DailyTraffic.Summarize(_history.Read(start,now)));
            if(IsDisposed)return;
            var prior=data.Where(d=>d.Day<now.Date).ToArray();
            var total=data.Sum(d=>d.Rx+d.Tx);
            var remaining=DailyTraffic.RemainingDays(limit,total,prior);
            string forecast=total>=limit?Ui.T("سقف تکمیل شده است","Budget reached"):
                remaining==null?Ui.T("حداقل سه روز قبلی با مصرف ثبت‌شده لازم است.","Requires three earlier days with recorded usage."):
                remaining>=(start.AddMonths(1)-now).TotalDays?Ui.T("با روند ثبت‌شده تا پایان ماه کافی است.","At this rate the budget lasts this month."):
                Ui.T($"برآورد تا تکمیل سقف {remaining:0.0} روز",$"Estimated time left  {remaining:0.0} days");
            report.Text=Ui.T($"از ابتدای ماه میلادی   {Format(total)} از {Format(limit)}\nمانده   {Format(Math.Max(0,limit-total))}\n{forecast}\n\nمیانگین {prior.Length} روز قبلی دارای داده، شامل شبکهٔ محلی. ساعات بدون پایش لحاظ نشده است.",
                $"This month   {Format(total)} of {Format(limit)}\nRemaining   {Format(Math.Max(0,limit-total))}\n{forecast}\n\nAverage over {prior.Length} prior recorded days including LAN. Unmonitored hours excluded.");
        } catch(Exception e){if(!IsDisposed)report.Text=e.Message;}
    }
}
