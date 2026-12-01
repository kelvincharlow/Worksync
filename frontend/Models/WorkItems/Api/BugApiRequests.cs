using System.ComponentModel.DataAnnotations;

namespace Worksync.Frontend.Models.WorkItems.Api;

public class ReportBugRequest
{
    [Required, StringLength(255, MinimumLength = 1)]
    public string Title { get; set; } = string.Empty;

    [Required, StringLength(255, MinimumLength = 1)]
    public string AffectedArea { get; set; } = string.Empty;

    [Required]
    public BugSeverity Severity { get; set; } = BugSeverity.MEDIUM;

    [Required]
    public string ReproductionSteps { get; set; } = string.Empty;

    [Required]
    public string ExpectedResult { get; set; } = string.Empty;

    [Required]
    public string ActualResult { get; set; } = string.Empty;

    public WorkItemPriority? Priority { get; set; }
    public Guid? RelatedWorkItemId { get; set; }
}

public class TriageBugRequest
{
    [Required]
    public TriageOutcome Outcome { get; set; } = TriageOutcome.ACCEPTED;

    public WorkItemPriority? Priority { get; set; }
    public string? Reason { get; set; }
    public Guid? DuplicateBugId { get; set; }
}

public class AssignBugVerifierRequest
{
    [Required]
    public Guid VerifierId { get; set; }
}

public class SubmitBugFixRequest
{
    [Required]
    public string FixSummary { get; set; } = string.Empty;

    [StringLength(500)]
    public string? Reference { get; set; }
}

public class VerifyBugRequest
{
    [Required]
    public VerificationResult Result { get; set; } = VerificationResult.PASS;

    [Required]
    public string Notes { get; set; } = string.Empty;
}