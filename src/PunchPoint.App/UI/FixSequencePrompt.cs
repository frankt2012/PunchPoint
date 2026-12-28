using PunchPoint.App.UI;
using PunchPoint.Core.Models;
using PunchPoint.Core.Storage;

namespace PunchPoint.App.UI;

internal enum FixScope
{
    None,
    ThisEmployee,
    AllEmployees,
}

/// <summary>
/// Asks whether "Fix in/out" should repair the employee on screen or everyone with punches in
/// the period.
/// </summary>
internal static class FixSequencePrompt
{
    public static FixScope Ask(IWin32Window? owner, Store store, Employee selected, PayPeriod period)
    {
        var punches = store.ListPunches(period.Start, period.End.AddDays(1));
        int mineCount = punches.Count(p => p.EmployeeId == selected.Id);
        int people = punches.Select(p => p.EmployeeId).Distinct().Count();

        using var form = new Form
        {
            Text = "Fix in/out",
            FormBorderStyle = FormBorderStyle.FixedDialog,
            StartPosition = FormStartPosition.CenterParent,
            MinimizeBox = false,
            MaximizeBox = false,
            ShowInTaskbar = false,
            BackColor = Theme.Surface,
            Font = Theme.Body,
            ClientSize = new Size(520, 300),
            Padding = new Padding(22, 16, 22, 14),
        };
        Theme.ApplyTitleBar(form);

        var heading = new Label
        {
            Text = $"Fix in/out — {period.Start:MMM d} – {period.End:MMM d, yyyy}",
            Font = Theme.H2,
            ForeColor = Theme.Text,
            Dock = DockStyle.Top,
            Height = 34,
        };

        var explain = new Label
        {
            Text = "Re-types punches so each day alternates IN, OUT, IN, OUT. Punches that are already " +
                   "in sequence are left alone; breaks and paid hours are never touched.",
            Font = Theme.Small,
            ForeColor = Theme.TextMuted,
            Dock = DockStyle.Top,
            Height = 46,
        };

        var thisEmployee = new RadioButton
        {
            Text = $"This employee — {selected.SortName} ({mineCount} punch{(mineCount == 1 ? "" : "es")})",
            AutoSize = true,
            Checked = true,
            ForeColor = Theme.Text,
            Font = Theme.Body,
        };

        var all = new RadioButton
        {
            Text = $"All employees — {people} with punches in this period",
            AutoSize = true,
            ForeColor = Theme.Text,
            Font = Theme.Body,
            Enabled = people > 1,
        };

        var choices = new FlowLayoutPanel
        {
            FlowDirection = FlowDirection.TopDown,
            WrapContents = false,
            Dock = DockStyle.Top,
            AutoSize = true,
            Padding = new Padding(0, 8, 0, 0),
        };
        choices.Controls.Add(thisEmployee);
        choices.Controls.Add(all);

        var buttons = new FlowLayoutPanel
        {
            Dock = DockStyle.Bottom,
            FlowDirection = FlowDirection.RightToLeft,
            Height = 52,
            Padding = new Padding(0, 10, 0, 0),
        };

        var fix = Theme.PrimaryButton("Fix", 110);
        var cancel = Theme.SecondaryButton("Cancel", 100);
        cancel.Click += (_, _) => form.Close();
        fix.Click += (_, _) => form.DialogResult = DialogResult.OK;
        buttons.Controls.Add(fix);
        buttons.Controls.Add(cancel);

        form.Controls.Add(choices);
        form.Controls.Add(explain);
        form.Controls.Add(heading);
        form.Controls.Add(buttons);
        form.AcceptButton = fix;
        form.CancelButton = cancel;

        return form.ShowDialog(owner) == DialogResult.OK
            ? (all.Checked ? FixScope.AllEmployees : FixScope.ThisEmployee)
            : FixScope.None;
    }
}
