
namespace Worksync.Frontend.Models.Notifications;

public class ProjectNotificationItem
{
    public Guid Id { get; set; }

    public string Title { get; set; } = string.Empty;

    public string Message { get; set; } = string.Empty;

    public DateTime CreatedAt { get; set; } = DateTime.UtcNow;

    public bool IsRead { get; set; }

    public string TargetUrl { get; set; } = string.Empty;

    // Notification classification
    public NotificationCategory Category { get; set; }

    public NotificationType Type { get; set; }

    // Related project
    public string? ProjectId { get; set; }

    public string? ProjectName { get; set; }

    // Person who performed the action
    public string? ActorName { get; set; }

    public string? ActorProfileImage { get; set; }

    // Related work item
    public string? RelatedEntityId { get; set; }

    public RelatedEntityType? RelatedEntityType { get; set; }

    // Notification importance
    public NotificationPriority Priority { get; set; }
}

public enum NotificationCategory
{
    Project,
    Task,
    Bug,
    Mention,
    Request
}

public enum NotificationType
{
    ProjectCreated,
    ParticipantAdded,
    ParticipantRemoved,
    ProjectUpdated,
    ProjectStatusChanged,
    ProjectDeadlineChanged,
    ProjectDeadlineApproaching,
    ProjectArchived,
    ProjectRestored,
    ProjectDeleted,
    TaskAssigned,
    TaskReassigned,
    TaskDeadlineChanged,
    TaskDeadlineApproaching,
    TaskStatusChanged,
    TaskCommentAdded,
    BugReported,
    BugAssigned,
    BugStatusChanged,
    BugCommentAdded,
    Mention,
    ProjectInvitation
}

public enum RelatedEntityType
{
    Project,
    Task,
    Bug
}

public enum NotificationPriority
{
    Normal,
    Important,
    Urgent
}
