using Microsoft.AspNetCore.Components;
using Microsoft.AspNetCore.Components.Routing;
using MudBlazor;
using Worksync.Frontend.Extensions;
using Worksync.Frontend.Models.Projects;
using Worksync.Frontend.Services;
using Worksync.Frontend.Services.Projects;

namespace Worksync.Frontend.Components.Layout;

public partial class MainLayout
{
    [Inject] private AuthState Auth { get; set; } = default!;
    [Inject] private ProjectContextState ProjectContext { get; set; } = default!;
    [Inject] private ProjectWorkspaceContextLoader WorkspaceLoader { get; set; } = default!;
    [Inject] private NavigationManager Navigation { get; set; } = default!;
    [Inject] private IDialogService DialogService { get; set; } = default!;

    [Inject] private ProjectSetupState Setup { get; set; } = default!;

    private bool _drawerOpen = true;
    private string? _workspaceError;

    private IReadOnlyList<ProjectSummary> NavigableProjects => ProjectContext.AccessibleProjects
        .Where(p => !ProjectContext.IsSetupProject(p.Id)).ToList();

    private static string ProjectNavIcon(string label)=>label switch {
        "Overview" or "Technical Overview" or "Development Overview" or "Testing Overview"=>Icons.Material.Outlined.Dashboard,
        "Planning"=>Icons.Material.Outlined.Layers,
        "Sprint Board" => Icons.Material.Outlined.ViewKanban,
        "Views"=>Icons.Material.Outlined.ViewColumn,
        "Testing"=>Icons.Material.Outlined.FactCheck,
        "Bugs"=>Icons.Material.Outlined.BugReport,
        "Team & Access" or "Team Workload"=>Icons.Material.Outlined.Group,
        "Milestones"=>Icons.Material.Outlined.Flag,
        "Project Configuration" or "My Preferences"=>Icons.Material.Outlined.Tune,
        "Project Settings"=>Icons.Material.Outlined.Settings,
        "My Assigned Tasks" or "My Assignments"=>Icons.Material.Outlined.Assignment,
        "Delivery Summary"=>Icons.Material.Outlined.Assessment,
        _=>Icons.Material.Outlined.FolderOpen
    };

    private string GreetingName => FirstNameOrDisplay;
    private string AccountInitials => string.Concat(new[]{Auth.User?.FirstName,Auth.User?.LastName}
        .Where(name=>!string.IsNullOrWhiteSpace(name))
        .Select(name=>System.Globalization.StringInfo.GetNextTextElement(name!.Trim()))).ToUpperInvariant() is {Length:>0} initials?initials:"A";

    private string FirstNameOrDisplay
{
    get
    {
        var fullName = Auth.User?.FirstName?.Trim();

        if (!string.IsNullOrWhiteSpace(fullName))
        {
            return fullName.Split(
                ' ',
                StringSplitOptions.RemoveEmptyEntries
            )[0];
        }

        return "there";
    }
}

    private string WorkspaceRoleLabel => ProjectContext.WorkspaceRole switch
    {
        EffectiveWorkspaceRole.Owner => "Project Owner",
        EffectiveWorkspaceRole.Manager => "Project Manager",
        EffectiveWorkspaceRole.TechnicalLead => "Technical Lead",
        EffectiveWorkspaceRole.Developer => "Developer",
        EffectiveWorkspaceRole.QaTester => "QA Tester",
        EffectiveWorkspaceRole.Viewer => "Viewer",
        _ => "Member"
    };

    private bool IsInProjectWorkspace => ProjectContext.ActiveProject is { } project
        && (CurrentRoute == $"projects/{project.Id}" || CurrentRoute.StartsWith($"projects/{project.Id}/", StringComparison.OrdinalIgnoreCase));

    private string CurrentRoute => Navigation.ToBaseRelativePath(Navigation.Uri)
        .Split('?', '#')[0]
        .Trim('/')
        .ToLowerInvariant();

    private string PageTitleText
    {
        get
        {
            if (CurrentRoute is "home" or "projects") return "My Projects";
            if (CurrentRoute == "dashboard") return "Overview";
            if (CurrentRoute == "projects/new") return "Create Project";
            if (CurrentRoute == "admin/approvals") return "Approvals";
            if (CurrentRoute == "admin/users") return "User Management";
            if (CurrentRoute == "profile") return "My Profile";
            if (CurrentRoute == "pending-approval") return "Approval Status";
            if (CurrentRoute.EndsWith("/technical-overview")) return "Technical Overview";
            if (CurrentRoute.EndsWith("/development-overview")) return "Development Overview";
            if (CurrentRoute.EndsWith("/testing-overview")) return "Testing Overview";
            if (CurrentRoute.EndsWith("/delivery")) return "Delivery Summary";
            if (CurrentRoute.EndsWith("/milestones")) return "Milestones";
            if (CurrentRoute.EndsWith("/planning")) return "Planning";
            if (CurrentRoute.EndsWith("/sprint-dashboard")) return "Sprint Board";
            if (CurrentRoute.EndsWith("/views")) return "Views";
            if (CurrentRoute.EndsWith("/list")) return "List view";
            if (CurrentRoute.EndsWith("/board")) return "Board view";
            if (CurrentRoute.Contains("/work-items/")) return "Work Item Detail";
            if (CurrentRoute.EndsWith("/testing")) return "Testing";
            if (CurrentRoute.EndsWith("/bugs")) return "Bugs";
            if (CurrentRoute.Contains("/bugs/")) return "Bug Detail";
            if (CurrentRoute.EndsWith("/team")) return "Team & Access";
            if (CurrentRoute.EndsWith("/reports")) return "Reports";
            if (CurrentRoute.EndsWith("/configuration")) return "Project Configuration";
            if (CurrentRoute.EndsWith("/settings")) return "Project Settings";
            if (CurrentRoute.EndsWith("/preferences")) return "My Preferences";
            if (CurrentRoute.EndsWith("/team-workload") || CurrentRoute.EndsWith("/workload")) return "Team Workload";
            if (CurrentRoute.EndsWith("/triage")) return "Bug Triage";
            if (CurrentRoute.EndsWith("/verify-queue") || CurrentRoute.EndsWith("/verify")) return "Fixes to Verify";
            if (CurrentRoute.EndsWith("/my-work")) return "My Assigned Tasks";
            if (CurrentRoute.EndsWith("/my-bugs")) return "Assigned Bugs";
            if (CurrentRoute.EndsWith("/reported-bugs")) return "Bugs I Reported";
            if (CurrentRoute.EndsWith("/deliverables")) return "Milestones & Delivery";
            if (CurrentRoute.EndsWith("/progress")) return "Progress Report";
            if (CurrentRoute.Contains("/capabilities/")) return "Advanced Capabilities";
            if (CurrentRoute.StartsWith("projects/")) return ProjectContext.WorkspaceRole==EffectiveWorkspaceRole.Viewer?"Delivery Summary":"Project Overview";

            return "WorkSync";
        }
    }

    protected override async Task OnInitializedAsync()
    {
        Auth.OnChange += HandleAuthChanged;
        ProjectContext.OnChange += HandleStateChanged;
        Navigation.LocationChanged += HandleLocationChanged;

        await Auth.InitializeAsync();
        await Setup.InitializeAsync();

        if (Auth.IsActiveUser)
        {
            var projects = await WorkspaceLoader.RefreshProjectsAsync();
            if (!projects.IsSuccess) _workspaceError = projects.ErrorMessage;
            var segments = CurrentRoute.Split('/');
            if (segments.Length >= 2 && segments[0] == "projects" && Guid.TryParse(segments[1], out _))
            {
                if (ProjectContext.IsSetupProject(segments[1])) Navigation.NavigateTo("/projects/new", replace: true);
                else await WorkspaceLoader.LoadAsync(segments[1], forceRefresh: true);
            }
        }
    }

    private void HandleAuthChanged() => _ = InvokeAsync(async () =>
    {
        if (Auth.IsActiveUser)
        {
            await Setup.InitializeAsync();
            var projects = await WorkspaceLoader.RefreshProjectsAsync();
            _workspaceError = projects.IsSuccess ? null : projects.ErrorMessage;
        }
        StateHasChanged();
    });

    private void ToggleDrawer() => _drawerOpen = !_drawerOpen;

    private void HandleStateChanged() =>
        _ = InvokeAsync(StateHasChanged);

    private void HandleLocationChanged(
        object? sender,
        LocationChangedEventArgs e) =>
        _ = InvokeAsync(StateHasChanged);

    private Task OnProjectSelectedAsync(string projectId) => OnProjectChangedAsync(new ChangeEventArgs { Value = projectId });

    private async Task OnProjectChangedAsync(ChangeEventArgs e)
    {
        var projectId = e.Value?.ToString();

        if (string.IsNullOrWhiteSpace(projectId))
            return;

        if (ProjectContext.IsSetupProject(projectId)) { Navigation.NavigateTo("/projects/new"); return; }
        _workspaceError = null;
        var load = await WorkspaceLoader.LoadAsync(projectId, forceRefresh: true);
        if (!load.IsSuccess) { _workspaceError = load.ErrorMessage; return; }
        if(load.IsSuccess){var entry=await WorkspaceLoader.EntryRouteAsync(projectId);if(entry.IsSuccess&&entry.Data is not null)Navigation.NavigateTo(entry.Data);else _workspaceError=entry.ErrorMessage??"Unable to resolve project landing.";}
    }

    private Task OpenLogoutDialogAsync() =>
        DialogService.ShowLogoutConfirmAsync();

    private static string ProjectMonogram(string name) =>
        string.IsNullOrWhiteSpace(name)
            ? "P"
            : char.ToUpperInvariant(name.Trim()[0]).ToString();

    public void Dispose()
    {
        Auth.OnChange -= HandleAuthChanged;
        ProjectContext.OnChange -= HandleStateChanged;
        Navigation.LocationChanged -= HandleLocationChanged;
    }
}