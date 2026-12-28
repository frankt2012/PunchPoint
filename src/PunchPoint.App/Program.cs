using System.Text;
using Microsoft.Data.Sqlite;
using PunchPoint.App.UI;
using PunchPoint.App.UI.Screens;
using PunchPoint.Core.Models;
using PunchPoint.Core.Services;
using PunchPoint.Core.Storage;
using PunchPoint.Core.Security;
using PunchPoint.Core.TimeCalc;

namespace PunchPoint.App;

internal static class Program
{
    private static Mutex? _singleInstance;

    [STAThread]
    static void Main(string[] args)
    {
        // Only one copy may run against the database at a time.
        _singleInstance = new Mutex(true, @"Local\PunchPointTimeClock", out bool isFirst);
        if (!isFirst)
        {
            MessageBox.Show("PunchPoint is already running.", "PunchPoint",
                MessageBoxButtons.OK, MessageBoxIcon.Information);
            return;
        }

        // The layout is written in 96-DPI pixels and the theme draws its own controls, so let
        // Windows scale the finished window. PerMonitorV2 left forms at half size on a scaled
        // display (text clipped, cards squeezed) because WinForms scaled the controls but not
        // the window.
        Application.SetHighDpiMode(HighDpiMode.DpiUnaware);
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        Application.SetDefaultFont(Theme.Body);

        Application.ThreadException += (_, e) => ReportFatal(e.Exception);
        AppDomain.CurrentDomain.UnhandledException += (_, e) => ReportFatal(e.ExceptionObject as Exception);

        try
        {
            AppPaths.EnsureDataDirectory();

            // Optional overrides, used by the diagnostic tour and by technicians.
            string? dbOverride = ValueOf(args, "--db");
            string? tourFolder = ValueOf(args, "--tour");
            string? startScreen = ValueOf(args, "--screen");

            // The clock has just checked the supervisor password; do not ask again.
            string? launchToken = ValueOf(args, "--launch-token");

            // Diagnostics: pretend to be an older version when checking for updates.
            string? pretendVersion = ValueOf(args, "--current-version");
            if (pretendVersion is not null && Version.TryParse(pretendVersion, out var pretend))
                UpdateNotifier.SetCurrentVersionOverride(pretend);

            var database = dbOverride is null ? Database.OpenDefault() : Database.Open(dbOverride);
            var store = new Store(database);

            // A daily safety copy, kept for 30 days. Cheap insurance on a work PC.
            Maintenance.DailyBackup(database);

            // Always have a period covering today so the first screen is useful.
            Maintenance.RealignPeriods(store);

            var settings = store.GetSettings();

            // --theme light|dark|system overrides the saved appearance (diagnostics/screenshots).
            string? themeOverride = ValueOf(args, "--theme");
            Theme.Use(themeOverride?.ToLowerInvariant() switch
            {
                "dark" => AppTheme.Dark,
                "light" => AppTheme.Light,
                "system" => AppTheme.System,
                _ => settings.Theme,
            });

            Fmt.Totals = settings.TotalsFormat;

            // The management app is password protected. On a fresh installation the
            // supervisor is asked to create the password before anything is shown.
            if (tourFolder is null)
            {
                if (string.IsNullOrWhiteSpace(settings.AdminPasswordHash))
                {
                    string? created = AdminPassword.Create(null, allowCancel: false);
                    if (created is null) return;

                    settings.AdminPasswordHash = created;
                    settings.LegacyAdminPin = "";
                    store.SaveSettings(settings);
                    store.Audit("Supervisor password created", Environment.UserName);
                }
                else if (!LaunchHandoff.Consume(launchToken) &&
                         !AdminPassword.Unlock(null, settings.AdminPasswordHash))
                {
                    return;
                }
            }

            var services = new AppServices(store);
            var form = new MainForm(services, startScreen ?? "dashboard", checkForUpdates: tourFolder is null);

            if (tourFolder is not null)
            {
                // Diagnostic mode: walk every screen, save a screenshot of each, write a
                // small report, then exit. Used to verify the UI on a real desktop.
                Directory.CreateDirectory(tourFolder);
                form.WindowState = FormWindowState.Maximized;
                form.Shown += (_, _) => new ScreenTour(form, tourFolder, database.Path, services).Start();
            }

            // If a pay period has just ended and email is enabled, send its summary.
            string dbPathForMail = database.Path;
            _ = Task.Run(() =>
            {
                try
                {
                    using var mailDb = Database.Open(dbPathForMail);
                    var mailStore = new Store(mailDb);

                    // One backup a day, with retention and the optional cloud-folder copy.
                    Core.Storage.BackupService.EnsureDailyBackup(
                        mailStore, mailStore.GetSettings(), DateTime.Now);

                    Core.Email.PeriodMailer.RunIfDue(mailStore);
                }
                catch
                {
                    // email must never stop the app from starting
                }
            });

            Application.Run(form);
            database.Dispose();
        }
        catch (Exception ex)
        {
            ReportFatal(ex);
        }
    }

    private static string? ValueOf(string[] args, string name)
    {
        for (int i = 0; i < args.Length; i++)
        {
            if (args[i].StartsWith(name + "=", StringComparison.OrdinalIgnoreCase))
                return args[i][(name.Length + 1)..];
            if (string.Equals(args[i], name, StringComparison.OrdinalIgnoreCase) && i + 1 < args.Length)
                return args[i + 1];
        }
        return null;
    }

    private static void ReportFatal(Exception? ex)
    {
        if (ex is null) return;

        try
        {
            AppPaths.EnsureDataDirectory();
            string log = Path.Combine(AppPaths.LogsDirectory, $"error-{DateTime.Now:yyyyMMdd}.log");
            File.AppendAllText(log,
                $"[{DateTime.Now:yyyy-MM-dd HH:mm:ss}] {ex}{Environment.NewLine}{new string('-', 70)}{Environment.NewLine}",
                Encoding.UTF8);
        }
        catch
        {
            // ignore
        }

        MessageBox.Show(
            "PunchPoint hit an unexpected problem.\r\n\r\n" +
            ex.Message +
            "\r\n\r\nDetails were written to:\r\n" + Path.Combine(AppPaths.LogsDirectory) +
            "\r\n\r\nYour data has not been changed by this error.",
            "PunchPoint", MessageBoxButtons.OK, MessageBoxIcon.Error);
    }
}

/// <summary>Shared state handed to every screen.</summary>
public sealed class AppServices
{
    public AppServices(Store store)
    {
        Store = store;
        Settings = store.GetSettings();
        Clock = new ClockService(store);
    }

    public Store Store { get; }
    public string DatabasePath => Store.Db.Path;
    public AppSettings Settings { get; set; }
    public ClockService Clock { get; }

    public event Action? DataChanged;

    public void NotifyDataChanged()
    {
        Settings = Store.GetSettings();
        DataChanged?.Invoke();
    }

    public List<Employee> ActiveEmployees() => Store.ListEmployees(includeInactive: false);

    public TimeCardResultSummary SummaryFor(Employee employee, PayPeriod period)
    {
        var punches = Store.ListPunches(employee.Id, period.Start, period.End.AddDays(1));
        var shift = employee.ShiftId is int id ? Store.GetShift(id) : null;
        var card = Store.GetTimeCard(employee.Id, period.Id);
        var result = TimeCardCalculator.Calculate(employee, shift, period, punches, Settings,
            Store.ListHolidays(), card);

        return new TimeCardResultSummary(result);
    }
}

public sealed class TimeCardResultSummary
{
    public TimeCardResultSummary(TimeCardResult result) => Result = result;
    public TimeCardResult Result { get; }
    public int TotalMinutes => Result.TotalMinutes;
    public int RegularMinutes => Result.RegularMinutes;
    public int OverTime1Minutes => Result.OverTime1Minutes;
    public int OverTime2Minutes => Result.OverTime2Minutes;
    public int HolidayMinutes => Result.HolidayMinutes;
    public int IssueCount => Result.Issues.Count;
}
