using Worksync.Frontend.Models.Projects;

namespace Worksync.Frontend.Services.Projects;

public sealed record ProjectNavigationItem(string Label, string? Route, string? Gap = null);
public sealed record ProjectNavigationGroup(string Title, IReadOnlyList<ProjectNavigationItem> Items);

public static class ProjectNavigation
{
    public static bool HasCoreInternalNavigation(ProjectContextState state)=>state.Can(ProjectAction.VIEW_INTERNAL_WORK)&&state.ActivePermissions?.Role!=ProjectRole.VIEWER;

    public static IReadOnlyList<ProjectNavigationGroup> Groups(ProjectContextState state)
    {
        var groups = new List<ProjectNavigationGroup>();
        if (state.ActiveProject is not { } project || !state.Can(ProjectAction.VIEW_PROJECT)) return groups;
        string Route(string suffix) => $"/projects/{project.Id}/{suffix}";
        var internalRead = HasCoreInternalNavigation(state);
        var heading = state.WorkspaceRole == EffectiveWorkspaceRole.Viewer ? "Project" : "Work";
        var core=new List<ProjectNavigationItem>();
        switch(state.WorkspaceRole){
         case EffectiveWorkspaceRole.TechnicalLead:
          core.AddRange(new[]{new ProjectNavigationItem("Technical Overview",Route("technical-overview")),new("Team Workload",Route("team-workload")),new("Planning",Route("planning"))});break;
         case EffectiveWorkspaceRole.Developer:
          core.AddRange(new[]{new ProjectNavigationItem("Development Overview",Route("development-overview")),new("My Assigned Work",Route("my-work")),new("Planning",Route("planning"))});break;
         case EffectiveWorkspaceRole.QaTester:
          core.AddRange(new[]{new ProjectNavigationItem("Testing Overview",Route("testing-overview")),new("Planning",Route("planning"))});break;
         case EffectiveWorkspaceRole.Viewer:core.Add(new("Delivery Summary",Route("delivery")));break;
         default:core.Add(new("Overview",Route("overview")));if(internalRead)core.Add(new("Planning",Route("planning")));break;
        }
        if(!internalRead&&state.WorkspaceRole!=EffectiveWorkspaceRole.Viewer){core.Clear();core.Add(new("Overview",Route("overview")));}
        if(internalRead)core.Add(new("Bugs",Route("bugs")));
        groups.Add(new(heading, core));
        var people = new List<ProjectNavigationItem>();
        if (state.Can(ProjectAction.VIEW_PROJECT_TEAM)) people.Add(new("Team & Access", Route("team")));
        if (state.Can(ProjectAction.VIEW_PROJECT_MILESTONES)) people.Add(new("Milestones / Delivery", Route("milestones")));
        var management = new List<ProjectNavigationItem>();
        if (state.Can(ProjectAction.VIEW_PROJECT_CONFIGURATION)) management.Add(new("Workflow Configuration", Route("configuration")));
        if (state.Can(ProjectAction.VIEW_PROJECT) && state.ActivePermissions?.Role == ProjectRole.MANAGER) management.Add(new("Project Settings", Route("settings")));
        people.AddRange(management);
        if(state.ActivePermissions?.Role==ProjectRole.MEMBER && state.Can(ProjectAction.VIEW_PROJECT_PREFERENCES))people.Add(new("My Preferences",Route("preferences")));
        if(people.Count>0)groups.Add(new("Project",people));
        return groups;
    }
}
