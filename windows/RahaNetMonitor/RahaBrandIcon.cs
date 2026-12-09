using System.Drawing;
using System.Drawing.Drawing2D;
using System.Runtime.InteropServices;

namespace RahaNetMonitor;

/// <summary>Distinct Raha symbol for the Windows window and taskbar; no external font/assets required.</summary>
internal static class RahaBrandIcon
{
    [DllImport("user32.dll")]
    private static extern bool DestroyIcon(IntPtr handle);

    public static Icon Create()
    {
        using var bitmap = new Bitmap(64, 64);
        using (var graphics = Graphics.FromImage(bitmap))
        {
            graphics.SmoothingMode = SmoothingMode.AntiAlias;
            graphics.Clear(Color.Transparent);
            using var fill = new SolidBrush(Color.FromArgb(10, 197, 171));
            using var navy = new Pen(Color.FromArgb(17, 65, 96), 5f)
                { StartCap = LineCap.Round, EndCap = LineCap.Round };
            using var shield = new GraphicsPath();
            shield.AddPolygon(new[] {
                new Point(32, 3), new Point(56, 15), new Point(56, 40),
                new Point(49, 52), new Point(32, 62), new Point(15, 52),
                new Point(8, 40), new Point(8, 15)
            });
            graphics.FillPath(fill, shield);
            graphics.DrawArc(navy, 18, 15, 28, 24, 200, 140);
            graphics.DrawArc(navy, 23, 23, 18, 15, 200, 140);
            graphics.FillEllipse(Brushes.White, 30, 33, 5, 5);
            graphics.FillRectangle(Brushes.White, 20, 44, 7, 10);
            graphics.FillRectangle(Brushes.White, 29, 40, 7, 14);
            graphics.FillRectangle(Brushes.White, 38, 37, 7, 17);
        }
        var handle = bitmap.GetHicon();
        try
        {
            using var original = Icon.FromHandle(handle);
            return (Icon)original.Clone();
        }
        finally { DestroyIcon(handle); }
    }
}
