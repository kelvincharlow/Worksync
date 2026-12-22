
using Worksync.Frontend.Models.WorkItems.Api;

namespace Worksync.Frontend.Models.Agile;

public sealed class SprintDashboardModel
{
    public string ProjectName { get; set; } = "Orbit launch";
    public string SprintName { get; set; } = "Sprint 24";
    public string DateRange { get; set; } = "Oct 20 – Oct 31";
    public int CurrentDay { get; set; } = 4;
    public int TotalDays { get; set; } = 10;

    public int CompletedTasks { get; set; } = 68;
    public int TotalTasks { get; set; } = 92;
    public string ProgressDelta { get; set; } = "+9 since yesterday";

    public int VelocityPoints { get; set; } = 44;
    public string VelocitySubtitle { get; set; } = "Best in 6 sprints";
    public List<int> RecentSprintScores { get; set; } = [28, 35, 31, 39, 36, 44];

    public double FocusHours { get; set; } = 15.1;
    public double AverageFocusHours { get; set; } = 3.0;
    public List<int> FocusTrend { get; set; } = [3, 5, 4, 7, 6, 8, 5];

    public int BlockerCount { get; set; } = 3;
    public string BlockerSummary { get; set; } = "2 waiting on design";

    public List<string> TeamAvatars { get; set; } = ["AM", "JK", "LM", "PK", "SW"];

    public List<SprintWorkstream> Workstreams { get; set; } = [];
    public List<SprintScheduleItem> Schedule { get; set; } = [];
    public List<SprintTaskItem> Tasks { get; set; } = [];

    public int ProgressPercentage =>
        TotalTasks == 0 ? 0 : (int)Math.Round(CompletedTasks * 100.0 / TotalTasks);
}

public sealed class SprintWorkstream
{
    public string Name { get; set; } = "";
    public string LeadInitials { get; set; } = "";
    public List<SprintTimelineBar> Bars { get; set; } = [];
}

public sealed class SprintTimelineBar
{
    public string Title { get; set; } = "";
    public int StartDayIndex { get; set; }
    public int SpanDays { get; set; }
    public string ColorHex { get; set; } = "#8B5CF6";
}

public sealed class SprintScheduleItem
{
    public string Time { get; set; } = "";
    public string Title { get; set; } = "";
    public string Subtitle { get; set; } = "";
    public string AccentColor { get; set; } = "#8B5CF6";
    public int DurationMinutes { get; set; } = 30;
}

public sealed class SprintTaskItem
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public string Title { get; set; } = "";
    public string Category { get; set; } = "Backend";
    public WorkItemStatus Status { get; set; } = WorkItemStatus.TODO;
    public int CompletedSubtasks { get; set; }
    public int TotalSubtasks { get; set; }
    public string DueDate { get; set; } = "";
    public int CommentCount { get; set; }
    public string AssigneeInitials { get; set; } = "";
    public int StoryPoints { get; set; }
}
