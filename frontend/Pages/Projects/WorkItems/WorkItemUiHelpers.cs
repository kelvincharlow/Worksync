using MudBlazor;
using Worksync.Frontend.Models.Projects.Api;
using Worksync.Frontend.Models.WorkItems.Api;

namespace Worksync.Frontend.Pages.Projects.WorkItems;

public static class WorkItemUiHelpers
{
    public static IReadOnlyList<WorkItemStatus> NextStatuses(WorkItemStatus status)=>status switch {
        WorkItemStatus.TODO=>new[]{WorkItemStatus.IN_PROGRESS},
        WorkItemStatus.IN_PROGRESS=>new[]{WorkItemStatus.IN_REVIEW,WorkItemStatus.DONE,WorkItemStatus.TODO},
        WorkItemStatus.IN_REVIEW=>new[]{WorkItemStatus.DONE,WorkItemStatus.IN_PROGRESS},
        WorkItemStatus.DONE=>new[]{WorkItemStatus.TODO,WorkItemStatus.IN_PROGRESS},_=>Array.Empty<WorkItemStatus>()};
    public static Color StatusColor(WorkItemStatus status) => status switch
    {
        WorkItemStatus.TODO or WorkItemStatus.REPORTED => Color.Default,
        WorkItemStatus.TRIAGE or WorkItemStatus.ASSIGNED => Color.Default,
        WorkItemStatus.IN_PROGRESS => Color.Primary,
        WorkItemStatus.IN_REVIEW or WorkItemStatus.READY_FOR_VERIFICATION => Color.Warning,
        WorkItemStatus.DONE or WorkItemStatus.CLOSED => Color.Success,
        WorkItemStatus.REOPENED => Color.Error,
        _ => Color.Default
    };

    public static Color PriorityColor(WorkItemPriority? priority) => priority switch
    {
        WorkItemPriority.URGENT => Color.Error,
        WorkItemPriority.HIGH => Color.Warning,
        WorkItemPriority.MEDIUM => Color.Default,
        WorkItemPriority.LOW => Color.Default,
        _ => Color.Default
    };

    public static Color SeverityColor(BugSeverity severity) => severity switch
    {
        BugSeverity.CRITICAL => Color.Error,
        BugSeverity.HIGH => Color.Warning,
        BugSeverity.MEDIUM => Color.Default,
        BugSeverity.LOW => Color.Default,
        _ => Color.Default
    };

    public static Color TypeColor(WorkItemType type) => Color.Default;

    public static string ResolveUserName(Guid? userId, IEnumerable<ProjectMemberApiResponse> members)
    {
        if (!userId.HasValue)
            return "Unassigned";

        var match = members.FirstOrDefault(m =>
            Guid.TryParse(m.UserId, out var parsed) && parsed == userId.Value);

        return match is not null && !string.IsNullOrWhiteSpace(match.DisplayName)
            ? match.DisplayName
            : userId.Value.ToString()[..8];
    }
}