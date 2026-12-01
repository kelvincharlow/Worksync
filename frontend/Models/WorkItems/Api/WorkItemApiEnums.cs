using System.Text.Json.Serialization;

namespace Worksync.Frontend.Models.WorkItems.Api;

[JsonConverter(typeof(JsonStringEnumConverter))]
public enum WorkItemType
{
    EPIC,
    STORY,
    TASK,
    BUG
}

[JsonConverter(typeof(JsonStringEnumConverter))]
public enum WorkItemStatus
{
    // Ordinary Work Items
    TODO,
    IN_PROGRESS,
    IN_REVIEW,
    DONE,

    // Bugs (IN_PROGRESS is shared)
    REPORTED,
    TRIAGE,
    ASSIGNED,
    READY_FOR_VERIFICATION,
    REOPENED,
    CLOSED
}

[JsonConverter(typeof(JsonStringEnumConverter))]
public enum WorkItemPriority
{
    LOW,
    MEDIUM,
    HIGH,
    URGENT
}

[JsonConverter(typeof(JsonStringEnumConverter))]
public enum BugSeverity
{
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL
}

[JsonConverter(typeof(JsonStringEnumConverter))]
public enum WorkItemLinkType
{
    BLOCKS,
    BLOCKED_BY,
    RELATES_TO,
    DUPLICATE_OF
}

[JsonConverter(typeof(JsonStringEnumConverter))]
public enum TriageOutcome
{
    ACCEPTED,
    INVALID,
    DUPLICATE
}

[JsonConverter(typeof(JsonStringEnumConverter))]
public enum VerificationResult
{
    PASS,
    FAIL
}

public static class WorkItemStatusGroups
{
    public static readonly WorkItemStatus[] OrdinaryStatuses =
    [
        WorkItemStatus.TODO,
        WorkItemStatus.IN_PROGRESS,
        WorkItemStatus.IN_REVIEW,
        WorkItemStatus.DONE
    ];

    public static readonly WorkItemStatus[] BugStatuses =
    [
        WorkItemStatus.REPORTED,
        WorkItemStatus.TRIAGE,
        WorkItemStatus.ASSIGNED,
        WorkItemStatus.IN_PROGRESS,
        WorkItemStatus.READY_FOR_VERIFICATION,
        WorkItemStatus.REOPENED,
        WorkItemStatus.CLOSED
    ];
}