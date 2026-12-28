using System.ComponentModel;
using System.Diagnostics;
using PunchPoint.App.UI;
using PunchPoint.Core.Updates;

namespace PunchPoint.App.UI;

/// <summary>
/// Shown when a newer release exists: release notes, "Install now" (download, verify and run the
/// installer silently), a link to the release page, and "skip this version".
/// </summary>
public sealed class UpdateDialog : Form
{
    private readonly UpdateInfo _update;
    private readonly CheckBox _skip;
    private readonly Button _install;
    private readonly Button _release;
    private readonly Button _later;
    private readonly Panel _progressPanel;
    private readonly ProgressBar _progress;
    private readonly Label _status;

    public bool SkipRequested { get; private set; }

    public UpdateDialog(UpdateInfo update, Version current)
    {
        _update = update;

        Text = "PunchPoint update";
        Theme.ApplyTitleBar(this);
        StartPosition = FormStartPosition.CenterParent;
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MinimizeBox = false;
        MaximizeBox = false;
        ShowInTaskbar = false;
        BackColor = Theme.Surface;
        Font = Theme.Body;
        ClientSize = new Size(620, 580);
        Padding = new Padding(24, 20, 24, 16);

        var heading = new Label
        {
            Text = $"Version {update.Display} is available",
            Font = Theme.H2,
            ForeColor = Theme.Text,
            Dock = DockStyle.Top,
            Height = 34,
        };

        var subtitle = new Label
        {
            Text = $"You are running {current}. Install it now, or open the release page in your browser.",
            Font = Theme.Small,
            ForeColor = Theme.TextMuted,
            Dock = DockStyle.Top,
            Height = 26,
        };

        var notes = new TextBox
        {
            Multiline = true,
            ReadOnly = true,
            ScrollBars = ScrollBars.Vertical,
            Dock = DockStyle.Fill,
            Font = Theme.Body,
            BackColor = Theme.InputBackground,
            ForeColor = Theme.Text,
            BorderStyle = BorderStyle.FixedSingle,
            Text = string.IsNullOrWhiteSpace(update.Notes)
                ? "No notes were published with this release."
                : Trim(update.Notes, 4000),
            WordWrap = true,
        };

        _skip = Theme.Check("Skip this version (do not remind me again)");

        _status = new Label
        {
            Text = "",
            Font = Theme.Small,
            ForeColor = Theme.TextMuted,
            Dock = DockStyle.Top,
            Height = 20,
        };

        _progress = new ProgressBar
        {
            Dock = DockStyle.Top,
            Height = 14,
            Style = ProgressBarStyle.Continuous,
        };

        _progressPanel = new Panel { Dock = DockStyle.Bottom, Height = 40, Visible = false };
        _progressPanel.Controls.Add(_progress);
        _progressPanel.Controls.Add(_status);

        var buttons = new FlowLayoutPanel
        {
            Dock = DockStyle.Bottom,
            FlowDirection = FlowDirection.RightToLeft,
            Height = 52,
            Padding = new Padding(0, 10, 0, 0),
        };

        _install = Theme.PrimaryButton("Install now", 130);
        _install.Click += async (_, _) => await InstallAsync();

        _release = Theme.SecondaryButton("Release page", 130);
        _release.Click += (_, _) => OpenReleasePage();

        _later = Theme.SecondaryButton("Later", 100);
        _later.Click += (_, _) => Close();

        buttons.Controls.Add(_install);
        buttons.Controls.Add(_release);
        buttons.Controls.Add(_later);

        var footer = new Panel { Dock = DockStyle.Bottom, Height = 34 };
        footer.Controls.Add(_skip);

        Controls.Add(notes);
        Controls.Add(footer);
        Controls.Add(_progressPanel);
        Controls.Add(buttons);
        Controls.Add(subtitle);
        Controls.Add(heading);

        AcceptButton = _install;
        CancelButton = _later;

        FormClosing += (_, _) => SkipRequested = _skip.Checked;

        // Focus the primary button, not the read-only notes (which would show up fully selected).
        ActiveControl = _install;
    }

    protected override void OnShown(EventArgs e)
    {
        base.OnShown(e);
        // The notes box is read-only; a selected block just looks like a glitch.
        foreach (Control control in Controls)
        {
            if (control is TextBox { ReadOnly: true } notes)
            {
                notes.SelectionLength = 0;
                notes.Select(0, 0);
            }
        }
    }

    private void OpenReleasePage()
    {
        string url = _update.ReleaseUrl;
        if (url.Length == 0) return;

        try { Process.Start(new ProcessStartInfo(url) { UseShellExecute = true }); }
        catch { /* no browser; the URL is in the notes footer */ }
    }

    private async Task InstallAsync()
    {
        _install.Enabled = false;
        _release.Enabled = false;
        _later.Enabled = false;
        _progressPanel.Visible = true;
        _progress.Value = 0;
        _status.Text = "Downloading the installer…";

        var progress = new Progress<int>(percent =>
        {
            if (IsDisposed) return;
            _progress.Value = Math.Clamp(percent, 0, 100);
            _status.Text = $"Downloading the installer… {percent}%";
        });

        UpdateDownloadResult result;
        try
        {
            result = await Task.Run(() => UpdateDownloader.DownloadAsync(_update, progress));
        }
        catch (Exception ex)
        {
            result = new UpdateDownloadResult(false, "", ex.Message);
        }

        if (IsDisposed) return;

        if (!result.Ok)
        {
            _status.Text = result.Message;
            _install.Enabled = _release.Enabled = _later.Enabled = true;
            return;
        }

        _status.Text = "Starting the installer…";
        _progress.Value = 100;

        try
        {
            // The installer closes the clock; the new app opens it again when it starts.
            if (Process.GetProcessesByName("PunchPointClock").Length > 0)
                File.WriteAllText(UpdateNotifier.ClockRestartMarker, "1");

            string log = Path.Combine(Path.GetDirectoryName(result.Path)!, "setup.log");
            var start = new ProcessStartInfo(result.Path, $"/S /START /LOG=\"{log}\"")
            {
                UseShellExecute = true,
                Verb = "runas", // the installer needs administrator rights
            };

            Process.Start(start);
            // PunchPoint itself is closed by the installer, so there is nothing more to do here.
        }
        catch (Win32Exception ex) when (ex.NativeErrorCode == 1223)
        {
            _status.Text = "Update cancelled.";
            _install.Enabled = _release.Enabled = _later.Enabled = true;
        }
        catch (Exception ex)
        {
            _status.Text = "Could not start the installer: " + ex.Message;
            _install.Enabled = _release.Enabled = _later.Enabled = true;
        }
    }

    private static string Trim(string text, int max) =>
        text.Length <= max ? text : text[..max] + "…";
}
