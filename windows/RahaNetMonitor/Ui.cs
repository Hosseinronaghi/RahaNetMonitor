namespace RahaNetMonitor;
internal static class Ui {
    public static string Preference=>Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"RahaNetMonitor","language.txt");
    public static readonly bool English=Read();
    private static bool Read(){try{return File.Exists(Preference) && File.ReadAllText(Preference)=="en";}catch(IOException){return false;}}
    public static string T(string fa,string en)=>English?en:fa;
}
