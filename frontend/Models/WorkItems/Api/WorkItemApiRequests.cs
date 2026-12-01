using System.ComponentModel.DataAnnotations;

namespace Worksync.Frontend.Models.WorkItems.Api;

public class CreateWorkItemRequest
{
    [Required]
    public WorkItemType Type { get; set; } = WorkItemType.TASK;

    [Required, StringLength(255, MinimumLength = 1)]
    public string Title { get; set; } = string.Empty;

    public string? Description { get; set; }
    public WorkItemPriority? Priority { get; set; }
    public Guid? AssigneeId { get; set; }
    public Guid? ParentId { get; set; }
    public Guid? MilestoneId { get; set; }
}

public class UpdateWorkItemRequest
{
    [StringLength(255, MinimumLength = 1)]
    public string? Title { get; set; }

    public string? Description { get; set; }
    public WorkItemStatus? Status { get; set; }
    public WorkItemPriority? Priority { get; set; }
    public Guid? MilestoneId { get; set; }
}

public class AssignWorkItemRequest
{
    [Required]
    public Guid AssigneeId { get; set; }
}

public class CreateSubtaskRequest
{
    [Required, StringLength(255, MinimumLength = 1)]
    public string Title { get; set; } = string.Empty;

    public string? Description { get; set; }
    public WorkItemPriority? Priority { get; set; }
    public Guid? AssigneeId { get; set; }
}

public class CreateWorkItemLinkRequest
{
    [Required]
    public Guid TargetId { get; set; }

    [Required]
    public WorkItemLinkType LinkType { get; set; } = WorkItemLinkType.RELATES_TO;
}