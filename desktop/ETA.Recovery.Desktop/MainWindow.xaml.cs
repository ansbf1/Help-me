using System.Collections.ObjectModel;
using System.IO;
using System.Windows;
using System.Windows.Forms;

namespace ETA.Recovery.Desktop;

public partial class MainWindow : Window
{
    private string? _source;
    private string? _destination;
    private readonly ObservableCollection<RecoveryItem> _items = new();

    public MainWindow()
    {
        InitializeComponent();
        FilesGrid.ItemsSource = _items;
    }

    private void ChooseSource_Click(object sender, RoutedEventArgs e)
    {
        using var dialog = new FolderBrowserDialog { Description = "اختر مجلد المصدر للفحص" };
        if (dialog.ShowDialog() == System.Windows.Forms.DialogResult.OK)
        {
            _source = dialog.SelectedPath;
            StatusText.Text = "المصدر: " + _source;
        }
    }

    private void ChooseDestination_Click(object sender, RoutedEventArgs e)
    {
        using var dialog = new FolderBrowserDialog { Description = "اختر مجلدًا منفصلًا لحفظ الملفات المستعادة" };
        if (dialog.ShowDialog() == System.Windows.Forms.DialogResult.OK)
        {
            _destination = dialog.SelectedPath;
            StatusText.Text = "وجهة الاستعادة: " + _destination;
        }
    }

    private async void Scan_Click(object sender, RoutedEventArgs e)
    {
        if (string.IsNullOrWhiteSpace(_source) || !Directory.Exists(_source))
        {
            StatusText.Text = "اختر مجلد مصدر صالحًا أولًا.";
            return;
        }

        SetBusy(true, "جارٍ فحص الملفات المتاحة...");
        try
        {
            var found = await Task.Run(() =>
            {
                var result = new List<RecoveryItem>();
                var options = new EnumerationOptions
                {
                    RecurseSubdirectories = true,
                    IgnoreInaccessible = true,
                    ReturnSpecialDirectories = false,
                    AttributesToSkip = FileAttributes.ReparsePoint
                };
                foreach (var path in Directory.EnumerateFiles(_source, "*", options))
                {
                    try
                    {
                        var info = new FileInfo(path);
                        result.Add(new RecoveryItem(path, info.Length, info.LastWriteTime));
                    }
                    catch (IOException) { }
                    if (result.Count >= 100000) break;
                }
                return result.OrderByDescending(x => x.Size).ToList();
            });

            _items.Clear();
            foreach (var item in found) _items.Add(item);
            StatusText.Text = "اكتمل الفحص: " + _items.Count + " ملف متاح. لم يتم فحص القطاعات المحذوفة.";
        }
        catch (Exception ex)
        {
            StatusText.Text = "تعذر إكمال الفحص: " + ex.Message;
        }
        finally { SetBusy(false, StatusText.Text); }
    }

    private async void Recover_Click(object sender, RoutedEventArgs e)
    {
        if (FilesGrid.SelectedItem is not RecoveryItem selected)
        {
            StatusText.Text = "حدد ملفًا من النتائج أولًا.";
            return;
        }
        if (string.IsNullOrWhiteSpace(_destination) || !Directory.Exists(_destination))
        {
            StatusText.Text = "اختر مجلد استعادة منفصلًا أولًا.";
            return;
        }

        SetBusy(true, "جارٍ نسخ الملف والتحقق من وجود الناتج...");
        try
        {
            var target = Path.Combine(_destination, GetUniquePath(_destination, Path.GetFileName(selected.FullPath)));
            await Task.Run(() => File.Copy(selected.FullPath, target, overwrite: false));
            var sourceLength = new FileInfo(selected.FullPath).Length;
            var targetLength = new FileInfo(target).Length;
            StatusText.Text = sourceLength == targetLength
                ? "تم نسخ الملف بنجاح إلى: " + target
                : "تم النسخ لكن الحجم لا يتطابق؛ تحقق من الملف: " + target;
        }
        catch (Exception ex) { StatusText.Text = "فشل النسخ: " + ex.Message; }
        finally { SetBusy(false, StatusText.Text); }
    }

    private static string GetUniquePath(string folder, string name)
    {
        var candidate = Path.Combine(folder, name);
        if (!File.Exists(candidate)) return name;
        var stem = Path.GetFileNameWithoutExtension(name);
        var ext = Path.GetExtension(name);
        for (var i = 1; ; i++)
        {
            var next = stem + "-recovered-" + i + ext;
            if (!File.Exists(Path.Combine(folder, next))) return next;
        }
    }

    private void SetBusy(bool busy, string message)
    {
        IsEnabled = !busy;
        StatusText.Text = message;
    }
}

public sealed class RecoveryItem
{
    public string FullPath { get; }
    public string Name => Path.GetFileName(FullPath);
    public long Size { get; }
    public string SizeText => Size.ToString("N0") + " bytes";
    public string ModifiedText { get; }
    public RecoveryItem(string fullPath, long size, DateTime modified)
    {
        FullPath = fullPath;
        Size = size;
        ModifiedText = modified.ToString("yyyy-MM-dd HH:mm");
    }
}
