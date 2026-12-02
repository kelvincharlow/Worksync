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
    public long TotalItems { get; set; }
    public long TodoCount { get; set; }
    public long InProgressCount { get; set; }
    public long InReviewCount { get; set; }
    public long DoneCount { get; set; }
    public long EpicCount { get; set; }
    public long StoryCount { get; set; }
    public long TaskCount { get; set; }
    public long BugCount { get; set; }
}

public class ClientWorkProgressSummary
{
    public string PublicationStatus {get;set;}="UNPUBLISHED";
    public Guid ProjectId { get; set; }
    public long? TotalDeliverables { get; set; }
    public long? CompletedDeliverables { get; set; }
    public long? InProgressDeliverables { get; set; }
    public double? ProgressPercentage { get; set; }
}

public class WorkItemErrorResponse
{
    public string Code { get; set; } = string.Empty;
    public string Message { get; set; } = string.Empty;
    public DateTimeOffset Timestamp { get; set; }
}
public class PersonalWorkSummary {
 public long AssignedWork {get;set;}public long InProgressWork {get;set;}public long BugsToFix {get;set;}public long FixesToVerify {get;set;}
 public long BugsReported {get;set;}public long TriageBugs {get;set;}public long UnassignedWork {get;set;}
}
