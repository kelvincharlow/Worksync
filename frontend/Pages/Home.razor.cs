
using Microsoft.AspNetCore.Components;
using Worksync.Frontend.Models.Projects;
using Worksync.Frontend.Models.WorkItems;
using Worksync.Frontend.Services.Projects;

namespace Worksync.Frontend.Pages;

public partial class Home : IDisposable
{
    [Inject]
    private ProjectContextState ProjectContext { get; set; } = default!;

    [Inject]
    private ProjectWorkspaceContextLoader WorkspaceLoader { get; set; } = default!;

    [Inject]
    private NavigationManager Navigation { get; set; } = default!;

    [Inject] private ProjectSetupState Setup { get; set; } = default!;
    [Inject] private Worksync.Frontend.Services.AuthState Auth { get; set; } = default!;

    private bool _isLoading = true;
    private string? _errorMessage;

    private List<WorkItemRecord> _assignedWork = new();

    // Projects accessible to the signed-in user.
   private List<ProjectSummary> Projects =>
    ProjectContext.AccessibleProjects
        .OrderByDescending(p => p.Status == ProjectStatus.ACTIVE)
        .ThenBy(p => p.Name)
        .ToList();

    // Work assigned to the current user, excluding completed items.
    private List<WorkItemRecord> OpenAssignments =>
        _assignedWork
            .Where(item => item.Status != WorkItemStatus.DONE)
            .OrderBy(item => item.DueDate ?? DateOnly.MaxValue)
            .ToList();

    // Number of projects managed or owned by the current user.
    private int ManagedProjectsCount =>
        ProjectContext.AccessibleProjects.Count(project =>
            project.IsCurrentUserOwner ||
            project.CurrentUserRole == ProjectRole.MANAGER);

    protected override async Task OnInitializedAsync()
    {
        if (Auth.IsActiveAdmin) { Navigation.NavigateTo("/dashboard", replace: true); return; }
        await Setup.InitializeAsync();
        ProjectContext.OnChange += HandleProjectContextChanged;

        await LoadHomeDataAsync();
    }

    private async Task LoadHomeDataAsync()
    {
        _isLoading = true;
        _errorMessage = null;

        try
        {
            var result = await WorkspaceLoader.RefreshProjectsAsync();
            if (!result.IsSuccess) _errorMessage = result.ErrorMessage;

        }
        catch (Exception)
        {
            _errorMessage = "Something went wrong while loading your home page.";
        }
        finally
        {
            _isLoading = false;
        }
    }

    // Opens a project and loads its workspace context.
    private async Task OpenProjectAsync(string projectId)
    {
        if (string.IsNullOrWhiteSpace(projectId))
            return;

        if (ProjectContext.IsSetupProject(projectId)) { Navigation.NavigateTo("/projects/new"); return; }
        _errorMessage = null;

        try
        {
            var load = await WorkspaceLoader.LoadAsync(projectId, forceRefresh: true);
            if(load.IsSuccess){var entry=await WorkspaceLoader.EntryRouteAsync(projectId);if(entry.IsSuccess&&entry.Data is not null)Navigation.NavigateTo(entry.Data);else _errorMessage=entry.ErrorMessage??"Unable to resolve project landing.";}
            else _errorMessage = load.ErrorMessage;
        }
        catch (Exception)
        {
            _errorMessage = "Something went wrong while opening this project.";
        }
    }

    // Returns the first letter of a project name.
    private static string ProjectMonogram(string name)
    {
        return string.IsNullOrWhiteSpace(name)
            ? "P"
            : char.ToUpperInvariant(name.Trim()[0]).ToString();
    }

    // Project status CSS class.
    private static string ProjectStatusClass(ProjectStatus status)
    {
        return status switch
        {
            ProjectStatus.ACTIVE => "ws-status-active",
            ProjectStatus.ARCHIVED => "ws-status-archived",
            _ => string.Empty
        };
    }

    private static string ParticipantLabel(ProjectSummary project) => project.CurrentUserRole == ProjectRole.MEMBER
        ? project.CurrentUserResponsibility switch { ProjectResponsibility.TECHNICAL_LEAD=>"Technical Lead",ProjectResponsibility.DEVELOPER=>"Developer",ProjectResponsibility.QA_TESTER=>"QA Tester",_=>"Member" }
        : RoleLabel(project.CurrentUserRole);

    // Converts project roles into readable labels.
    private static string RoleLabel(ProjectRole role)
    {
        return role switch
        {
            ProjectRole.MANAGER => "Manager",
            ProjectRole.MEMBER => "Member",
            ProjectRole.VIEWER => "Viewer",
            _ => "Member"
        };
    }

    // Finds the project name associated with an assigned work item.
    private string ProjectNameFor(string projectId)
    {
        return ProjectContext.AccessibleProjects
            .FirstOrDefault(p => p.Id == projectId)?.Name
            ?? "Unknown project";
    }

    // Work item priority CSS class.
    private static string PriorityClass(WorkItemPriority priority)
    {
        return priority switch
        {
            WorkItemPriority.LOW => "ws-priority-low",
            WorkItemPriority.MEDIUM => "ws-priority-medium",
            WorkItemPriority.HIGH => "ws-priority-high",
            WorkItemPriority.URGENT => "ws-priority-urgent",
            _ => string.Empty
        };
    }

    private void HandleProjectContextChanged()
    {
        _ = InvokeAsync(StateHasChanged);
    }

    public void Dispose()
    {
        ProjectContext.OnChange -= HandleProjectContextChanged;
    }
}
