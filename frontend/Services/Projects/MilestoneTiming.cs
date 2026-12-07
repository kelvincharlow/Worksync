namespace Worksync.Frontend.Services.Projects;

public record MilestoneTiming(string Value, string Caption, string Tone, string Description)
{
    // Calendar days, rather than elapsed hours, match the API's date-only contract.
    public static MilestoneTiming Resolve(DateOnly dueDate, string status, DateOnly today)
    {
        if (status == "ACHIEVED") return new("✓", "Complete", "complete", "Milestone achieved");
        var days = dueDate.DayNumber - today.DayNumber;
        if (days == 0) return new("Today", "Due today", "today", "Milestone due today");
        var count = Math.Abs(days);
        var unit = count == 1 ? "day" : "days";
        return days > 0
            ? new(count.ToString(System.Globalization.CultureInfo.InvariantCulture), $"{unit} left", "upcoming", $"Due in {count} {unit}")
            : new(count.ToString(System.Globalization.CultureInfo.InvariantCulture), $"{unit} overdue", "overdue", $"{count} {unit} overdue");
    }
}
