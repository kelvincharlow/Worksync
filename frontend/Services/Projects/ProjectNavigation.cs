using Worksync.Frontend.Models.Projects;

namespace Worksync.Frontend.Services.Projects;

public sealed record ProjectNavigationItem(string Label, string? Route, string? Gap = null);
public sealed record ProjectNavigationGroup(string Title, IReadOnlyList<ProjectNavigationItem> Items);

public static class ProjectNavigation
{
    public static bool HasCoreInternalNavigation(ProjectContextState state) =>
        state.Can(ProjectAction.VIEW_INTERNAL_WORK) && state.ActivePermissions?.Role != ProjectRole.VIEWER;

    public static IReadOnlyList<ProjectNavigationGroup> Groups(ProjectContextState state)
    {
        var groups = new List<ProjectNavigationGroup>();
        if (state.ActiveProject is not { } project || !state.Can(ProjectAction.VIEW_PROJECT)) return groups;
        string Route(string suffix) => $"/projects/{project.Id}/{suffix}";
        if (state.WorkspaceRole == EffectiveWorkspaceRole.Viewer)
            return new[] { new ProjectNavigationGroup("Project", new[] { new ProjectNavigationItem("Delivery Summary", Route("delivery")) }) };

        var work = new List<ProjectNavigationItem>();
        var overview = state.WorkspaceRole switch
        {
            EffectiveWorkspaceRole.TechnicalLead => ("Technical Overview", "technical-overview"),
            EffectiveWorkspaceRole.Developer => ("Development Overview", "development-overview"),
            EffectiveWorkspaceRole.QaTester => ("Testing Overview", "testing-overview"),
            _ => ("Overview", "overview")
        };
        work.Add(new(overview.Item1, Route(overview.Item2)));
        if (HasCoreInternalNavigation(state))
        {
            if (state.WorkspaceRole is EffectiveWorkspaceRole.Owner or EffectiveWorkspaceRole.Manager
                or EffectiveWorkspaceRole.TechnicalLead or EffectiveWorkspaceRole.Developer)
                work.Add(new("My Assigned Tasks", Route("my-work")));
            if (state.WorkspaceRole is EffectiveWorkspaceRole.Owner or EffectiveWorkspaceRole.Manager or EffectiveWorkspaceRole.TechnicalLead)
                work.Add(new("Planning", Route("planning")));
            if (state.WorkspaceRole != EffectiveWorkspaceRole.QaTester && state.ActiveConfiguration is { } config && (config.ListViewEnabled || config.BoardViewEnabled))
                work.Add(new("Views", Route("views")));
            if (state.WorkspaceRole == EffectiveWorkspaceRole.QaTester)
                work.Add(new("Testing", Route("testing")));
            work.Add(new("Bugs", Route("bugs")));
            work.Add(new("Sprint Board", Route("sprint-dashboard")));
        }
        groups.Add(new("Work", work));

        var projectItems = new List<ProjectNavigationItem>();
        if (state.Can(ProjectAction.VIEW_PROJECT_MILESTONES)) projectItems.Add(new("Milestones", Route("milestones")));
        if (state.Can(ProjectAction.VIEW_PROJECT_TEAM)) projectItems.Add(new("Team & Access", Route("team")));
        if (state.ActivePermissions?.Role == ProjectRole.MANAGER)
        {
            if (state.Can(ProjectAction.VIEW_PROJECT_CONFIGURATION)) projectItems.Add(new("Project Configuration", Route("configuration")));
            projectItems.Add(new("Project Settings", Route("settings")));
        }
        if (state.ActivePermissions?.Role == ProjectRole.MEMBER && state.Can(ProjectAction.VIEW_PROJECT_PREFERENCES))
            projectItems.Add(new("My Preferences", Route("preferences")));
        if (projectItems.Count > 0) groups.Add(new("Project", projectItems));
        return groups;
    }
}
