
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

    [Inject] private Microsoft.JSInterop.IJSRuntime Js { get; set; } = default!;
    private string? _presentationAccount;
    private async Task LoadPresentationAsync()
    {
        var account = Auth.User?.Id;
        if (_presentationAccount == account) return;
        _presentationAccount = account;
        _listPresentation = false;
        if (string.IsNullOrWhiteSpace(account)) return;
        try
        {
            var value = await Microsoft.JSInterop.JSRuntimeExtensions.InvokeAsync<string?>(Js, "localStorage.getItem", new object?[] { "worksync.projects.presentation." + account });
            if (!_disposed && Auth.User?.Id == account) _listPresentation = value == "list";
        }
        catch { /* Storage is optional; the current view remains usable. */ }
    }
    private async Task SetPresentationAsync(bool list)
    {
        _listPresentation = list;
        var account = Auth.User?.Id;
        if (string.IsNullOrWhiteSpace(account)) return;
        try { await Microsoft.JSInterop.JSRuntimeExtensions.InvokeVoidAsync(Js, "localStorage.setItem", new object?[] { "worksync.projects.presentation." + account, list ? "list" : "grid" }); }
        catch { /* A blocked browser store must not prevent switching views. */ }
    }
    private static string ProjectAccent(string projectId)
    {
        string[] palette = ["#6554ff", "#009e91", "#e88b0a", "#df2477", "#008bc9", "#853bfa"];
        uint hash = 2166136261;
        foreach (var character in projectId.ToLowerInvariant()) hash = unchecked((hash ^ character) * 16777619);
        return palette[hash % (uint)palette.Length];
    }

    [Inject] private ProjectApiService ProjectApi { get; set; } = default!;
    private readonly Dictionary<string, Worksync.Frontend.Models.Projects.Api.ProjectMemberPageApiResponse?> _teams = new();
    private static string MemberInitials(string name) => string.Concat(name.Split(' ', StringSplitOptions.RemoveEmptyEntries).Take(2).Select(part => part[0])).ToUpperInvariant();

    [Inject] private WorkItemApiService WorkItems { get; set; } = default!;
    private readonly Dictionary<string, Worksync.Frontend.Models.WorkItems.Api.TaskProgressResponse?> _progress = new();
    private readonly HashSet<string> _progressPending = new();
    private readonly SemaphoreSlim _progressSlots = new(3);
    private bool _disposed;
    private int _progressGeneration;

    protected override async Task OnAfterRenderAsync(bool firstRender)
    {
        if (_isLoading || _disposed || _errorMessage is not null) return;
        var generation = _progressGeneration;
        var visible = PageProjects.Where(p => !IsLifecycleRestricted(p.Status) &&
            p.CurrentUserRole != ProjectRole.VIEWER &&
            !_progress.ContainsKey(p.Id) && !_progressPending.Contains(p.Id)).ToList();
        foreach (var project in visible) _progressPending.Add(project.Id);
        await Task.WhenAll(visible.Select(async project =>
        {
            await _progressSlots.WaitAsync();
            try
            {
                if (_disposed || generation != _progressGeneration) return;
                var result = await WorkItems.GetTaskProgressAsync(project.Id);
                if (!_disposed && generation == _progressGeneration)
                    _progress[project.Id] = result.IsSuccess && result.Data?.IsValid == true ? result.Data : null;
                if (_disposed || generation != _progressGeneration) return;
                var members = await ProjectApi.GetMembersPageAsync(project.Id, size: 3);
                if (!_disposed && generation == _progressGeneration)
                    _teams[project.Id] = members.IsSuccess ? members.Data : null;
            }
            catch { if (!_disposed && generation == _progressGeneration) _progress[project.Id] = null; }
            finally { _progressSlots.Release(); if (generation == _progressGeneration) _progressPending.Remove(project.Id); }
        }));
        if (visible.Count > 0 && !_disposed) await InvokeAsync(StateHasChanged);
    }

    private bool _isLoading = true;
    private string? _errorMessage;

    private string _projectSearch="",_statusSelection="ALL",_membershipScope="all";
    private bool _listPresentation;
    private string _sortSelection = "newest";
    private int OwnedProjectCount=>Projects.Count(p=>p.IsCurrentUserOwner);
    private int JoinedProjectCount=>Projects.Count(p=>!p.IsCurrentUserOwner);
    private void SetMembershipScope(string scope){if(scope is not ("all" or "owned" or "joined"))return;_membershipScope=scope;ResetProjectPage();}
    private string? _openingProjectId;
    private int _projectPage;
    private const int ProjectsPerPage=12;
    private bool HasProjectFilters=>!string.IsNullOrWhiteSpace(_projectSearch)||_statusSelection!="ALL"||_membershipScope!="all";
    // The existing loader fetches all API pages before publishing this collection.
    private List<ProjectSummary> FilteredProjects
    {
        get
        {
            var filtered = Projects.Where(p=>(_membershipScope=="all"||(_membershipScope=="owned"?p.IsCurrentUserOwner:!p.IsCurrentUserOwner))&&p.Name.Contains(_projectSearch.Trim(),StringComparison.OrdinalIgnoreCase)&&(_statusSelection=="ALL"||p.Status.ToString()==_statusSelection));
            return (_sortSelection == "name"
                ? filtered.OrderBy(project => project.Name, StringComparer.OrdinalIgnoreCase).ThenBy(project => project.Id, StringComparer.Ordinal)
                : filtered).ToList();
        }
    }
    private int ProjectPageCount=>Math.Max(1,(FilteredProjects.Count+ProjectsPerPage-1)/ProjectsPerPage);
    private int CurrentProjectPage=>Math.Clamp(_projectPage,0,ProjectPageCount-1);
    private IEnumerable<ProjectSummary> PageProjects=>FilteredProjects.Skip(CurrentProjectPage*ProjectsPerPage).Take(ProjectsPerPage);
    private void ResetProjectPage()=>_projectPage=0;
    private void ClearProjectFilters(){_projectSearch="";_statusSelection="ALL";_membershipScope="all";ResetProjectPage();}
    private void PreviousProjectPage()=>_projectPage=Math.Max(0,CurrentProjectPage-1);
    private void NextProjectPage()=>_projectPage=Math.Min(ProjectPageCount-1,CurrentProjectPage+1);

    private List<WorkItemRecord> _assignedWork = new();

    // Stable grouping preserves the API's createdAt DESC / id DESC order within each status.
   private List<ProjectSummary> Projects =>
    ProjectContext.AccessibleProjects
        .OrderByDescending(p => p.Status == ProjectStatus.ACTIVE)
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
        await Setup.InitializeAsync();
        await LoadPresentationAsync();
        ProjectContext.OnChange += HandleProjectContextChanged;
        Auth.OnChange += HandleProjectContextChanged;

        await LoadHomeDataAsync();
    }

    private async Task LoadHomeDataAsync()
    {
        _progressGeneration++;
        _progress.Clear();
        _teams.Clear();
        _progressPending.Clear();
        _isLoading = true;
        _errorMessage = null;
        ResetProjectPage();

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
        if (_openingProjectId is not null || string.IsNullOrWhiteSpace(projectId))
            return;

        if(ProjectContext.AccessibleProjects.FirstOrDefault(p=>p.Id==projectId)?.Status==ProjectStatus.PENDING_SETUP){Navigation.NavigateTo($"/projects/{Uri.EscapeDataString(projectId)}/setup-governance");return;}
        if (ProjectContext.IsSetupProject(projectId)) { Navigation.NavigateTo($"/projects/new?projectId={Uri.EscapeDataString(projectId)}"); return; }
        _errorMessage = null;
        _openingProjectId=projectId;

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
        finally{_openingProjectId=null;}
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
            ProjectStatus.PENDING_SETUP => "ws-status-pending",
            ProjectStatus.CANCELLED => "ws-status-cancelled",
            _ => string.Empty
        };
    }

    private static bool IsLifecycleRestricted(ProjectStatus status) =>
        status is ProjectStatus.PENDING_SETUP or ProjectStatus.CANCELLED;

    private static string ProjectStatusLabel(ProjectStatus status) => status switch
    {
        ProjectStatus.ACTIVE => "Active",
        ProjectStatus.ARCHIVED => "Archived",
        ProjectStatus.PENDING_SETUP => "Pending setup",
        ProjectStatus.CANCELLED => "Cancelled",
        _ => status.ToString()
    };

    private string WorkspaceActionLabel(ProjectSummary project) =>
        IsLifecycleRestricted(project.Status)
            ? ProjectStatusLabel(project.Status)
            : ProjectContext.IsSetupProject(project.Id)
                ? "Resume setup"
                : "Open workspace";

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
        _progressGeneration++;
        _progress.Clear();
        _teams.Clear();
        _progressPending.Clear();
        _ = InvokeAsync(async () => { await LoadPresentationAsync(); StateHasChanged(); });
    }

    public void Dispose()
    {
        _disposed = true;
        _progressGeneration++;
        ProjectContext.OnChange -= HandleProjectContextChanged;
        Auth.OnChange -= HandleProjectContextChanged;
    }
}
