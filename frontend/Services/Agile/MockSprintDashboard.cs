
using Worksync.Frontend.Models.Agile;
using Worksync.Frontend.Models.WorkItems.Api;

namespace Worksync.Frontend.Services.Agile;

public sealed class MockSprintDashboardService : ISprintDashboardService
{
    private readonly SprintDashboardModel _dashboard = CreateDashboard();

    public Task<SprintDashboardModel> GetDashboardAsync(Guid projectId)
    {
        // Demo data only. The project ID is accepted so the service
        // can later be replaced with a project-specific data source.
        return Task.FromResult(_dashboard);
    }

    public Task MoveTaskAsync(Guid taskId, WorkItemStatus newStatus)
    {
        var task = _dashboard.Tasks.FirstOrDefault(x => x.Id == taskId);

        if (task is not null &&
            WorkItemStatusGroups.OrdinaryStatuses.Contains(newStatus))
        {
            task.Status = newStatus;

            _dashboard.CompletedTasks = _dashboard.Tasks.Count(x =>
                x.Status == WorkItemStatus.DONE);

            // The dashboard demo includes a larger sprint total than
            // the visible sample cards. Keep the KPI total unchanged.
        }

        return Task.CompletedTask;
    }

    public Task StartFocusModeAsync(int durationMinutes)
    {
        // Visual/demo action only. No system notifications are changed.
        return Task.CompletedTask;
    }

    private static SprintDashboardModel CreateDashboard()
    {
        var model = new SprintDashboardModel
        {
            Workstreams =
            [
                new()
                {
                    Name = "Auth & billing",
                    LeadInitials = "AM",
                    Bars =
                    [
                        new() { Title = "Authentication flow", StartDayIndex = 0, SpanDays = 4, ColorHex = "#8B5CF6" },
                        new() { Title = "Payment webhooks", StartDayIndex = 4, SpanDays = 3, ColorHex = "#6366F1" }
                    ]
                },
                new()
                {
                    Name = "Design system",
                    LeadInitials = "JK",
                    Bars =
                    [
                        new() { Title = "Component library", StartDayIndex = 1, SpanDays = 4, ColorHex = "#EC4899" },
                        new() { Title = "Accessibility review", StartDayIndex = 6, SpanDays = 3, ColorHex = "#D946EF" }
                    ]
                },
                new()
                {
                    Name = "Mobile app",
                    LeadInitials = "LM",
                    Bars =
                    [
                        new() { Title = "Navigation updates", StartDayIndex = 0, SpanDays = 5, ColorHex = "#0EA5E9" },
                        new() { Title = "Push notifications", StartDayIndex = 5, SpanDays = 4, ColorHex = "#0284C7" }
                    ]
                },
                new()
                {
                    Name = "Launch",
                    LeadInitials = "PK",
                    Bars =
                    [
                        new() { Title = "Release checklist", StartDayIndex = 6, SpanDays = 3, ColorHex = "#10B981" },
                        new() { Title = "Go-live preparation", StartDayIndex = 8, SpanDays = 2, ColorHex = "#059669" }
                    ]
                }
            ],

            Schedule =
            [
                new() { Time = "09:30", Title = "Stand-up", Subtitle = "Daily team sync", AccentColor = "#8B5CF6", DurationMinutes = 30 },
                new() { Time = "11:00", Title = "Design review: billing", Subtitle = "Review updated billing screens", AccentColor = "#EC4899", DurationMinutes = 60 },
                new() { Time = "14:00", Title = "Deep work: webhooks", Subtitle = "Focus session · Engineering", AccentColor = "#0EA5E9", DurationMinutes = 90 },
                new() { Time = "16:30", Title = "Launch go/no-go", Subtitle = "Release readiness check", AccentColor = "#10B981", DurationMinutes = 30 }
            ],

            Tasks =
            [
                new() { Title = "Implement OAuth refresh flow", Category = "Backend", Status = WorkItemStatus.IN_PROGRESS, CompletedSubtasks = 3, TotalSubtasks = 5, DueDate = "Today", CommentCount = 4, AssigneeInitials = "AM", StoryPoints = 5 },
                new() { Title = "Create billing settings screen", Category = "Design", Status = WorkItemStatus.IN_REVIEW, CompletedSubtasks = 4, TotalSubtasks = 4, DueDate = "Oct 24", CommentCount = 6, AssigneeInitials = "JK", StoryPoints = 3 },
                new() { Title = "Add push notification support", Category = "Mobile", Status = WorkItemStatus.TODO, CompletedSubtasks = 0, TotalSubtasks = 3, DueDate = "Oct 26", CommentCount = 2, AssigneeInitials = "LM", StoryPoints = 8 },
                new() { Title = "Prepare release checklist", Category = "Launch", Status = WorkItemStatus.DONE, CompletedSubtasks = 3, TotalSubtasks = 3, DueDate = "Oct 22", CommentCount = 1, AssigneeInitials = "PK", StoryPoints = 2 },
                new() { Title = "Integrate payment webhooks", Category = "Backend", Status = WorkItemStatus.IN_PROGRESS, CompletedSubtasks = 2, TotalSubtasks = 4, DueDate = "Oct 25", CommentCount = 3, AssigneeInitials = "SW", StoryPoints = 5 },
                new() { Title = "Review mobile navigation", Category = "Mobile", Status = WorkItemStatus.TODO, CompletedSubtasks = 0, TotalSubtasks = 2, DueDate = "Oct 27", CommentCount = 0, AssigneeInitials = "LM", StoryPoints = 3 },
                new() { Title = "Update component documentation", Category = "Design", Status = WorkItemStatus.DONE, CompletedSubtasks = 2, TotalSubtasks = 2, DueDate = "Oct 21", CommentCount = 2, AssigneeInitials = "JK", StoryPoints = 2 },
                new() { Title = "Verify checkout error states", Category = "Backend", Status = WorkItemStatus.IN_REVIEW, CompletedSubtasks = 3, TotalSubtasks = 3, DueDate = "Oct 24", CommentCount = 5, AssigneeInitials = "AM", StoryPoints = 3 }
            ]
        };

        return model;
    }
}
