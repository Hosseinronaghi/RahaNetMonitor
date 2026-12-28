using System.IO.Compression;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace RahaNetMonitor;
internal sealed partial class Dashboard {
    static bool Allowed(string name)=>Regex.IsMatch(name,@"\A(?:traffic-|processes/)[0-9]{4}-[0-9]{2}-[0-9]{2}\.jsonl\z");
    void SaveArchive(string destination) {
        using var output=new FileStream(destination,FileMode.Create,FileAccess.Write,FileShare.None);
        using var zip=new ZipArchive(output,ZipArchiveMode.Create);
        using(var tag=new StreamWriter(zip.CreateEntry("version.txt").Open()))tag.Write("RAHA-WIN-1");
        foreach(var dir in new[]{"","processes"}){
            string root=Path.Combine(_history.Folder,dir);
            if(!Directory.Exists(root))continue;
            foreach(var file in Directory.EnumerateFiles(root,"*.jsonl")){
                string key=Path.GetRelativePath(_history.Folder,file).Replace('\\','/');
                if(!Allowed(key))continue;
                using var source=new FileStream(file,FileMode.Open,FileAccess.Read,FileShare.ReadWrite);
                using var dest=zip.CreateEntry(key).Open();
                source.CopyTo(dest);
            }
        }
    }
    int ImportArchive(string file){
        using var zip=ZipFile.OpenRead(file);
        if(zip.Entries.Count>740 || zip.Entries.Sum(e=>e.Length)>256L*1024*1024)throw new InvalidDataException(Ui.T("حجم پشتیبان بیش از حد مجاز است", "Backup exceeds the size limit"));
        var meta=zip.GetEntry("version.txt")??throw new InvalidDataException();
        if(meta.Length>60)throw new InvalidDataException();
        using(var tag=new StreamReader(meta.Open()))if(tag.ReadToEnd()!="RAHA-WIN-1")throw new InvalidDataException();
        var staged=Directory.CreateDirectory(Path.Combine(_history.Folder,"import-"+Guid.NewGuid().ToString("N"))).FullName;
        int count=0;
        try {
            List<string> keys=new();
            foreach(var entry in zip.Entries){
                if(entry.FullName=="version.txt")continue;
                if(!Allowed(entry.FullName))throw new InvalidDataException();
                if(File.Exists(Path.Combine(_history.Folder,entry.FullName)))continue;
                string dest=Path.Combine(staged,entry.FullName);
                Directory.CreateDirectory(Path.GetDirectoryName(dest)!);
                using var input=new StreamReader(entry.Open());
                using var writer=new StreamWriter(new FileStream(dest,FileMode.CreateNew,FileAccess.Write));
                while(input.ReadLine() is string line){
                    if(line.Length>4000000)throw new InvalidDataException();
                    if(entry.FullName.StartsWith("traffic-")){
                        var item=JsonSerializer.Deserialize<Sample>(line)??throw new InvalidDataException();
                        if(item.TotalRxDelta<0||item.TotalTxDelta<0||item.TotalRxDelta>1L<<50||item.TotalTxDelta>1L<<50)throw new InvalidDataException();
                        writer.WriteLine(JsonSerializer.Serialize(item));
                    }else{
                        var items=JsonSerializer.Deserialize<ProcessUsage[]>(line)??throw new InvalidDataException();
                        if(items.Any(x=>x==null || string.IsNullOrEmpty(x.Program) || x.Hour is <0 or >23 || x.Started<0 || x.Started>DateTime.MaxValue.Ticks || string.IsNullOrEmpty(x.Scope) || string.IsNullOrEmpty(x.Protocol) || x.Rx<0 || x.Tx<0 || x.Rx>1L<<50 || x.Tx>1L<<50))throw new InvalidDataException();
                        writer.WriteLine(JsonSerializer.Serialize(items));
                    }
                }
                keys.Add(entry.FullName);
            }
            foreach(var key in keys){
                string final=Path.Combine(_history.Folder,key);
                Directory.CreateDirectory(Path.GetDirectoryName(final)!);
                if(!File.Exists(final)){ File.Move(Path.Combine(staged,key),final,false);count++; }
            }
        } finally { Directory.Delete(staged,true); }
        return count;
    }
    void AddArchive(FlowLayoutPanel settings) {
        settings.Controls.Add(new Label{AutoSize=true,Text=Ui.T("پشتیبان محلی روزهای مصرف و پردازش‌ها • حاوی اطلاعات خصوصی", "Private archive of daily network and process totals")});
        settings.Controls.Add(ActionButton(Ui.T("ذخیرهٔ پشتیبان", "Back up"),async(_,_)=>{
            using var dlg=new SaveFileDialog{Filter="Raha archive (*.zip)|*.zip",FileName="Raha-Usage.zip"};
            if(dlg.ShowDialog()!=DialogResult.OK)return;
            try{FlushPendingHistory();var name=dlg.FileName;await Task.Run(()=>SaveArchive(name));MessageBox.Show(Ui.T("پشتیبان ذخیره شد.", "Backup saved."));}
            catch(Exception e){MessageBox.Show(e.Message);}
        }));
        settings.Controls.Add(ActionButton(Ui.T("بازیابی روزهای فاقد فایل", "Restore missing days"),async(_,_)=>{
            using var dlg=new OpenFileDialog{Filter="Raha archive (*.zip)|*.zip"};
            if(dlg.ShowDialog()!=DialogResult.OK)return;
            if(MessageBox.Show(Ui.T("فقط پشتیبان شخصی خود را باز کنید. فایل‌های موجود جایگزین نمی‌شوند.", "Use only your own backup. Existing files will remain intact."),Ui.T("بازیابی", "Restore"),MessageBoxButtons.OKCancel)!=DialogResult.OK)return;
            try{var name=dlg.FileName;int n=await Task.Run(()=>ImportArchive(name));MessageBox.Show(Ui.T($"{n} فایل بازیابی شد. برای بازخوانی خانه، برنامه را دوباره باز کنید.", $"Restored {n} files. Restart to refresh Home."));}
            catch(Exception e){MessageBox.Show(e.Message);}
        }));
    }
}
