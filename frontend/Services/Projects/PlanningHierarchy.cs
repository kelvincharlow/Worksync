using Worksync.Frontend.Models.WorkItems.Api;

namespace Worksync.Frontend.Services.Projects;

public sealed record PlanningHierarchyResult(bool Available, IReadOnlyList<WorkItemResponse> Ancestors);

/// <summary>Resolve only parentId hierarchy; independent links never become parents.</summary>
public static class PlanningHierarchy
{
    public static string Summary(WorkItemResponse item,IReadOnlyDictionary<Guid,WorkItemResponse> records,
        bool parentUnavailable=false,bool hasRelatedWork=false,bool linksUnavailable=false)
    {
        var hierarchy=Resolve(item,records);
        if(parentUnavailable||!hierarchy.Available)return "Hierarchy unavailable";
        if(item.Type==WorkItemType.BUG)return "Bug report";
        if(hierarchy.Ancestors.LastOrDefault() is { } parent)
            return parent.Type==WorkItemType.TASK?"Subtask":parent.Type==WorkItemType.STORY?"Story-linked":"Epic-linked";
        if(linksUnavailable)return "Context unavailable";
        return hasRelatedWork?"Related work":"Standalone";
    }

    public static PlanningHierarchyResult Resolve(WorkItemResponse item, IReadOnlyDictionary<Guid,WorkItemResponse> records)
    {
        var nodes = new List<WorkItemResponse>();
        if (item.Type == WorkItemType.BUG) return new(true, nodes);
        var visited = new HashSet<Guid> { item.Id };
        var child = item;
        while (child.ParentId is { } id)
        {
            if (nodes.Count >= 3 || !visited.Add(id) || !records.TryGetValue(id,out var parent)
                || parent.Id != id || parent.ProjectId != item.ProjectId)
                return new(false, Array.Empty<WorkItemResponse>());
            var valid = child.Type == WorkItemType.STORY ? parent.Type == WorkItemType.EPIC
                : child.Type == WorkItemType.TASK && parent.Type is WorkItemType.STORY or WorkItemType.TASK;
            if (!valid || (parent.Type == WorkItemType.TASK && nodes.Any(n=>n.Type == WorkItemType.TASK)))
                return new(false, Array.Empty<WorkItemResponse>());
            nodes.Add(parent);
            child = parent;
        }
        nodes.Reverse();
        return new(true,nodes);
    }
}
