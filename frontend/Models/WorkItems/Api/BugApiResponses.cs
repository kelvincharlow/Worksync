using System.Text.Json.Serialization;

namespace Worksync.Frontend.Models.WorkItems.Api;

public class BugResponse
{
    public Guid Id { get; set; }
    public Guid ProjectId { get; set; }
    public string Title { get; set; } = string.Empty;
    public string? Description { get; set; }
    public WorkItemStatus Status { get; set; }
    public WorkItemPriority? Priority { get; set; }
    public BugSeverity Severity { get; set; }
    public string AffectedArea { get; set; } = string.Empty;
    public string ReproductionSteps { get; set; } = string.Empty;
    public string ExpectedResult { get; set; } = string.Empty;
    public string ActualResult { get; set; } = string.Empty;
    public TriageOutcome? TriageOutcome { get; set; }
    public string? TriageReason { get; set; }
    public Guid ReporterId { get; set; }
    public Guid? FixerId { get; set; }
    public Guid? VerifierId { get; set; }
    public Guid? RelatedWorkItemId { get; set; }
    public DateTimeOffset CreatedAt { get; set; }
    public DateTimeOffset UpdatedAt { get; set; }
}

public class BugPageResponse
{
    public List<BugResponse> Content { get; set; } = new();
    public int Number { get; set; }
    public int Page { get; set; }
    public int Size { get; set; }
    public long TotalElements { get; set; }
    public int TotalPages { get; set; }
    public bool Last { get; set; }

    [JsonIgnore]
    public int CurrentPage => Page > 0 ? Page : Number;
}

public class BugVerificationResponse
{
    public Guid Id { get; set; }
    public Guid BugId { get; set; }
    public Guid VerifierId { get; set; }
    public VerificationResult Result { get; set; }
    public string Notes { get; set; } = string.Empty;
    public DateTimeOffset VerifiedAt { get; set; }
}

public class BugHistoryResponse
{
    public Guid Id { get; set; }
    public Guid WorkItemId { get; set; }
    public Guid ActorId { get; set; }
    public string Action { get; set; } = string.Empty;
    public string? OldValue { get; set; }
    public string? NewValue { get; set; }
    public string? Details { get; set; }
    public DateTimeOffset CreatedAt { get; set; }
}