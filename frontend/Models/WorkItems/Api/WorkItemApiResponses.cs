namespace Worksync.Frontend.Models.WorkItems.Api;

public class WorkItemResponse
{
    public Guid Id { get; set; }
    public Guid ProjectId { get; set; }
    public WorkItemType Type { get; set; }
    public string Title { get; set; } = string.Empty;
    public string? Description { get; set; }
    public WorkItemStatus Status { get; set; }
    public WorkItemPriority? Priority { get; set; }
    public Guid CreatorId { get; set; }
    public Guid? AssigneeId { get; set; }
    public Guid? ParentId { get; set; }
    public DateTimeOffset CreatedAt { get; set; }
    public DateTimeOffset UpdatedAt { get; set; }
}

public class WorkItemPageResponse
{
    public List<WorkItemResponse> Content { get; set; } = new();
    public int Page { get; set; }
    public int Size { get; set; }
    public long TotalElements { get; set; }
    public int TotalPages { get; set; }
    public bool Last { get; set; }
}

public class WorkItemLinkResponse
{
    public Guid Id { get; set; }
    public Guid ProjectId { get; set; }
    public Guid SourceId { get; set; }
    public Guid TargetId { get; set; }
    public WorkItemLinkType LinkType { get; set; }
    public DateTimeOffset CreatedAt { get; set; }
}

public class WorkItemSummaryResponse
{
    public Guid ProjectId { get; set; }
    public int TotalItems { get; set; }
    public int TodoCount { get; set; }
    public int InProgressCount { get; set; }
    public int InReviewCount { get; set; }
    public int DoneCount { get; set; }
    public int EpicCount { get; set; }
    public int StoryCount { get; set; }
    public int TaskCount { get; set; }
    public int BugCount { get; set; }
}

public class ClientWorkProgressSummary
{
    public Guid ProjectId { get; set; }
    public int TotalDeliverables { get; set; }
    public int CompletedDeliverables { get; set; }
    public int InProgressDeliverables { get; set; }
    public double ProgressPercentage { get; set; }
}

public class WorkItemErrorResponse
{
    public string Code { get; set; } = string.Empty;
    public string Message { get; set; } = string.Empty;
    public DateTimeOffset Timestamp { get; set; }
}