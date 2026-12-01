using MudBlazor;
using Worksync.Frontend.Models.Projects.Api;
using Worksync.Frontend.Models.WorkItems.Api;

namespace Worksync.Frontend.Pages.Projects.WorkItems;

public static class WorkItemUiHelpers
{
    public static Color StatusColor(WorkItemStatus status) => status switch
    {
        WorkItemStatus.TODO or WorkItemStatus.REPORTED => Color.Default,
        WorkItemStatus.TRIAGE or WorkItemStatus.ASSIGNED => Color.Info,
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
        WorkItemPriority.MEDIUM => Color.Info,
        WorkItemPriority.LOW => Color.Default,
        _ => Color.Default
    };

    public static Color SeverityColor(BugSeverity severity) => severity switch
    {
        BugSeverity.CRITICAL => Color.Error,
        BugSeverity.HIGH => Color.Warning,
        BugSeverity.MEDIUM => Color.Info,
        BugSeverity.LOW => Color.Default,
        _ => Color.Default
    };

    public static Color TypeColor(WorkItemType type) => type switch
    {
        WorkItemType.EPIC => Color.Secondary,
        WorkItemType.STORY => Color.Primary,
        WorkItemType.TASK => Color.Info,
        WorkItemType.BUG => Color.Error,
        _ => Color.Default
    };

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