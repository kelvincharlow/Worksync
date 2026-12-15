
namespace Worksync.Frontend.Models.Notifications;

public class ProjectNotificationItem
{
    public Guid Id { get; set; }

    public string Title { get; set; } = string.Empty;

    public string Message { get; set; } = string.Empty;

    public DateTime CreatedAt { get; set; }

    public bool IsRead { get; set; }

    public string TargetUrl { get; set; } = string.Empty;
}
