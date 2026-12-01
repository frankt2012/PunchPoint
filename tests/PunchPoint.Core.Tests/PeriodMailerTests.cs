using PunchPoint.Core.Email;
using PunchPoint.Core.Models;
using PunchPoint.Core.Storage;

namespace PunchPoint.Core.Tests;

/// <summary>
/// The end-of-period email must go out the day after the period's last day — never on the
/// morning of the last day. A database imported from timeQplus keeps leftover periods from the
/// old grid; one of those ending a day earlier must not be mistaken for the real period.
/// </summary>
public sealed class PeriodMailerTests : IDisposable
{
    private readonly string _dbPath = TestPaths.NewDatabasePath();
    private readonly Database _database;
    private readonly Store _store;
    private readonly AppSettings _settings;

    public PeriodMailerTests()
    {
        _database = Database.Open(_dbPath);
        _store = new Store(_database);

        _settings = _store.GetSettings();
        _settings.PeriodType = PayPeriodType.Weekly;
        _settings.PeriodAnchor = new DateTime(2026, 11, 25); // a Wednesday
        _store.SaveSettings(_settings);
    }

    public void Dispose()
    {
        _database.Dispose();
        foreach (string suffix in new[] { "", "-wal", "-shm" })
        {
            try { File.Delete(_dbPath + suffix); } catch { }
        }
    }

    private void Period(DateTime start, DateTime end) =>
        _store.UpsertPayPeriod(new PayPeriod { Start = start, End = end, Type = PayPeriodType.Weekly });

    [Fact]
    public void A_leftover_grid_ending_a_day_earlier_is_never_picked()
    {
        // The real weekly grid: Wed 18 Nov – Tue 24 Nov, then Wed 25 Nov – Tue 1 Dec.
        Period(new DateTime(2026, 11, 18), new DateTime(2026, 11, 24));
        Period(new DateTime(2026, 11, 25), new DateTime(2026, 12, 1));

        // A period left over from the old system's Monday grid, ending on the Monday.
        Period(new DateTime(2026, 11, 23), new DateTime(2026, 11, 30));

        // Tuesday 1 December: the real period is still being worked. The only thing that may be
        // due is the previous real period — never the leftover ending on 30 November.
        var due = PeriodMailer.FindDuePeriod(_store, _settings, new DateTime(2026, 12, 1));
        Assert.NotNull(due);
        Assert.Equal(new DateTime(2026, 11, 18), due!.Start);
        Assert.NotEqual(new DateTime(2026, 11, 23), due.Start);

        // Wednesday 2 December: the real period has finished, so that is the one to send.
        due = PeriodMailer.FindDuePeriod(_store, _settings, new DateTime(2026, 12, 2));
        Assert.NotNull(due);
        Assert.Equal(new DateTime(2026, 11, 25), due!.Start);
        Assert.Equal(new DateTime(2026, 12, 1), due.End);
    }

    [Fact]
    public void Nothing_is_due_while_the_last_day_is_still_running()
    {
        // Only the current period exists, and its last day is today.
        Period(new DateTime(2026, 11, 25), new DateTime(2026, 12, 1));

        Assert.Null(PeriodMailer.FindDuePeriod(_store, _settings, new DateTime(2026, 12, 1)));
    }

    [Fact]
    public void A_database_with_no_aligned_grid_still_uses_what_it_has()
    {
        // Settings say Wednesday, but the only period starts on a Monday (an old import with
        // settings not yet applied). Better to email that than nothing at all.
        Period(new DateTime(2026, 11, 23), new DateTime(2026, 11, 29));

        var due = PeriodMailer.FindDuePeriod(_store, _settings, new DateTime(2026, 11, 30));
        Assert.NotNull(due);
        Assert.Equal(new DateTime(2026, 11, 23), due!.Start);
    }
}
