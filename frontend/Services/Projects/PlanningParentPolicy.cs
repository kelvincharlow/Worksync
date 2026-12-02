using Worksync.Frontend.Models.WorkItems.Api;
namespace Worksync.Frontend.Services.Projects;

/// <summary>UI eligibility mirrors the existing M3 hierarchy. Server validation stays authoritative.</summary>
public static class PlanningParentPolicy
{
    public static bool IsEligible(WorkItemType child, WorkItemResponse parent,
        IReadOnlyDictionary<Guid, WorkItemType> ancestorTypes)
    {
        if (child == WorkItemType.STORY) return parent.Type == WorkItemType.EPIC;
        if (child != WorkItemType.TASK) return false;
        if (parent.Type == WorkItemType.STORY) return true;
        if (parent.Type != WorkItemType.TASK) return false;
        if (parent.ParentId is not { } id) return true;
        // A Task under a Story may own subtasks; a Task already under a Task may not.
        return ancestorTypes.TryGetValue(id, out var ancestor) && ancestor == WorkItemType.STORY;
    }
}
