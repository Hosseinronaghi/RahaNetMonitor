using System.Diagnostics;
using System.Security.Cryptography;
using System.Text.Json;
namespace RahaNetMonitor;

internal sealed record FilePin(string Path,string Digest) {
    public static FilePin? Read(ProcessUsage row) {
        if(row.Pid<=0 || row.Started<=0)return null;
        using var process=Process.GetProcessById(row.Pid);
        if(process.HasExited || process.StartTime.ToUniversalTime().Ticks!=row.Started)return null;
        string? path=process.MainModule?.FileName;
        if(path==null || path.StartsWith(@"\\",StringComparison.Ordinal) || !System.IO.Path.IsPathFullyQualified(path))return null;
        if(new DriveInfo(System.IO.Path.GetPathRoot(path)!).DriveType!=DriveType.Fixed)return null;
        using var file=File.Open(path,FileMode.Open,FileAccess.Read,FileShare.Read|FileShare.Delete);
        var hash=Convert.ToHexString(SHA256.HashData(file));
        return process.HasExited?null:new(path,hash);
    }
}
internal sealed partial class Dashboard {
    string PinPath=>Path.Combine(_history.Folder,"trusted-files.json");
    List<FilePin> GetPins()=>File.Exists(PinPath)?JsonSerializer.Deserialize<List<FilePin>>(File.ReadAllText(PinPath))??[]:[];
    void SavePins(List<FilePin> pins) {
        File.WriteAllText(PinPath+".tmp",JsonSerializer.Serialize(pins));
        File.Move(PinPath+".tmp",PinPath,true);
    }
    async Task ReviewFile(ProcessUsage row,string details) {
        FilePin? pin=null;
        try {pin=await Task.Run(()=>FilePin.Read(row));} catch(Exception ex){System.Diagnostics.Debug.WriteLine(ex.Message);}
        if(IsDisposed)return;
        if(pin==null) { MessageBox.Show(this,details,row.Program);return; }
        var pins=GetPins();
        bool same=pins.Contains(pin);
        bool changed=pins.Any(p=>string.Equals(p.Path,pin.Path,StringComparison.OrdinalIgnoreCase))&&!same;
        string state=same?Ui.T("اثر انگشت با فایل مورد اعتماد یکسان است.","Matches trusted file."):
            changed?Ui.T("فایل تغییر کرده است. اعتماد قبلی معتبر نیست.","File changed. Previous trust no longer applies."):
            Ui.T("این فایل در فهرست اعتماد نیست.","File is not on your trusted list.");
        string question=same?Ui.T("از فهرست حذف شود؟","Remove from list?"):
            Ui.T("این اثر انگشت به فهرست اعتماد اضافه شود؟ هشدارهای امنیتی همچنان نمایش داده می‌شوند.","Trust this file fingerprint? Security alerts will remain enabled.");
        if(MessageBox.Show(this,details+"\n\nSHA-256\n"+pin.Digest+"\n"+state+"\n"+question,row.Program,
            MessageBoxButtons.YesNo,changed?MessageBoxIcon.Warning:MessageBoxIcon.Question,MessageBoxDefaultButton.Button2)!=DialogResult.Yes)return;
        if(!same && await Task.Run(()=>FilePin.Read(row))!=pin) {
            if(!IsDisposed)MessageBox.Show(this,Ui.T("هویت فایل تغییر کرد. ذخیره نشد.","File identity changed. Nothing saved."));
            return;
        }
        pins=GetPins();
        pins.RemoveAll(p=>string.Equals(p.Path,pin.Path,StringComparison.OrdinalIgnoreCase));
        if(!same)pins.Add(pin);
        SavePins(pins);
    }
    void ManagePins() {
        try {
            var pins=GetPins();
            using var dlg=new Form{Text=Ui.T("اعتماد محلی","Local trust"),Size=new(760,420),Font=Font,StartPosition=FormStartPosition.CenterParent};
            var list=new ListBox {Dock=DockStyle.Fill,HorizontalScrollbar=true};
            foreach(var pin in pins) list.Items.Add(pin.Path+"    •    "+pin.Digest);
            dlg.Controls.Add(list);
            var remove=ActionButton(Ui.T("حذف مورد انتخابی","Remove selected"),(_,_)=>{
                int index=list.SelectedIndex;
                if(index<0)return;
                try {
                    var copy=pins.ToList();copy.RemoveAt(index);
                    SavePins(copy);pins=copy;list.Items.RemoveAt(index);
                }catch(Exception ex){MessageBox.Show(dlg,ex.Message);}
            });
            remove.Dock=DockStyle.Bottom;dlg.Controls.Add(remove);
            dlg.Controls.Add(new Label{Dock=DockStyle.Top,Height=55,Text=Ui.T("برای افزودن یا بررسی مجدد از برنامه‌ها ← بررسی فایل و سرویس‌ها استفاده کنید.","Add or recheck a file from Apps → File and services.")});
            dlg.ShowDialog(this);
        }catch(Exception e){MessageBox.Show(this,e.Message);}
    }
}
