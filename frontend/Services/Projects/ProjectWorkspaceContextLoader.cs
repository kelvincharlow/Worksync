using Worksync.Frontend.Models.Projects;
using Worksync.Frontend.Models.Projects.Api;

namespace Worksync.Frontend.Services.Projects;

public class ProjectWorkspaceContextLoader
{
    private readonly ProjectApiService _projectApi;
    private readonly ProjectContextState _projectContext;
    private readonly AuthState _authState;

    public ProjectWorkspaceContextLoader(
        ProjectApiService projectApi,
        ProjectContextState projectContext,
        AuthState authState)
    {
        _projectApi = projectApi;
        _projectContext = projectContext;
        _authState = authState;
    }

    public Guid? CurrentUserId =>
        Guid.TryParse(_authState.User?.Id?.ToString(), out var id) ? id : null;

    public bool IsViewer =>
        _projectContext.ActivePermissions?.Role == ProjectRole.VIEWER;

    public bool IsArchived =>
        _projectContext.IsProjectArchived;

    public bool IsManagerOrLead =>
        _projectContext.ActivePermissions?.Role == ProjectRole.MANAGER
        || (_projectContext.ActivePermissions?.Role == ProjectRole.MEMBER
            && _projectContext.ActivePermissions?.Responsibility == ProjectResponsibility.TECHNICAL_LEAD);

    public bool IsDeveloper =>
        _projectContext.ActivePermissions?.Role == ProjectRole.MEMBER
        && _projectContext.ActivePermissions?.Responsibility == ProjectResponsibility.DEVELOPER;

    public bool IsQaTester =>
        _projectContext.ActivePermissions?.Role == ProjectRole.MEMBER
        && _projectContext.ActivePermissions?.Responsibility == ProjectResponsibility.QA_TESTER;

    public bool CanCreateWorkItem => !IsArchived && !IsViewer && !IsQaTester;
    public bool CanReportBug => !IsArchived && !IsViewer;

    public bool ListViewEnabled => _projectContext.ActiveConfiguration?.ListViewEnabled ?? true;
    public bool BoardViewEnabled => _projectContext.ActiveConfiguration?.BoardViewEnabled ?? true;

    public async Task<ProjectWorkspaceLoadResult> LoadAsync(string projectId, bool forceRefresh = false)
    {
        if (!forceRefresh
            && _projectContext.HasActiveProject
            && string.Equals(_projectContext.ActiveProject?.Id, projectId, StringComparison.OrdinalIgnoreCase)
            && _projectContext.ActivePermissions is not null)
        {
            return ProjectWorkspaceLoadResult.Success(_projectContext.ActiveProject!, _projectContext.ActivePermissions);
        }

        var projectTask = _projectApi.GetProjectAsync(projectId);
        var permTask = _projectApi.GetMyPermissionsAsync(projectId);

        await Task.WhenAll(projectTask, permTask);

        var projectResult = projectTask.Result;
        if (!projectResult.IsSuccess || projectResult.Data is null)
        {
            return ProjectWorkspaceLoadResult.Fail(
                projectResult.ErrorMessage ?? "Unable to load this project.",
                projectResult.StatusCode);
        }

        var project = projectResult.Data;
        var permissionsApi = permTask.Result.IsSuccess && permTask.Result.Data is not null
            ? permTask.Result.Data
            : project.Permissions;

        var detail = new ProjectDetail
        {
            Id = project.Id,
            Name = project.Name,
            Description = project.Description ?? string.Empty,
            Requirements = project.Requirements,
            Deliverables = project.Deliverables,
            Expectations = project.SuccessCriteria,
            OwnerUserId = project.OwnerUserId,
            CreatorUserId = project.CreatorUserId,
            Status = project.Status,
            StartDate = project.StartDate,
            DueDate = project.DueDate,
            CreatedAt = project.CreatedAt,
            UpdatedAt = project.UpdatedAt
        };

        var effectivePermissions = new EffectiveProjectPermissions
        {
            ProjectId = project.Id,
            Role = permissionsApi.Role,
            Responsibility = permissionsApi.Responsibility,
            IsOwner = permissionsApi.IsOwner,
            AllowedActions = permissionsApi.Actions.ToHashSet()
        };

        var enabledViews = permissionsApi.Configuration?.EnabledViews ?? new List<string>();
        var enabledTypes = permissionsApi.Configuration?.EnabledWorkTypes ?? new List<string>();

        var config = new ProjectConfigurationModel
        {
            ProjectId = project.Id,
            ListViewEnabled = enabledViews.Count == 0 || enabledViews.Contains("LIST", StringComparer.OrdinalIgnoreCase),
            BoardViewEnabled = enabledViews.Count == 0 || enabledViews.Contains("BOARD", StringComparer.OrdinalIgnoreCase),
            EpicsEnabled = enabledTypes.Count == 0 || enabledTypes.Contains("EPIC", StringComparer.OrdinalIgnoreCase),
            StoriesEnabled = enabledTypes.Count == 0 || enabledTypes.Contains("STORY", StringComparer.OrdinalIgnoreCase),
            MilestonesEnabled = enabledViews.Contains("MILESTONES", StringComparer.OrdinalIgnoreCase),
            ReportsEnabled = enabledViews.Count == 0 || enabledViews.Contains("REPORTS", StringComparer.OrdinalIgnoreCase),
            ActivityEnabled = enabledViews.Contains("ACTIVITY", StringComparer.OrdinalIgnoreCase)
        };

        _projectContext.SetActiveProject(detail, effectivePermissions, config);

        return ProjectWorkspaceLoadResult.Success(detail, effectivePermissions);
    }

    public async Task<List<ProjectMemberApiResponse>> LoadEligibleAssigneesAsync(string projectId)
    {
        var result = await _projectApi.GetProjectMembersAsync(projectId);
        if (!result.IsSuccess || result.Data is null)
            return new List<ProjectMemberApiResponse>();

        return result.Data
            .Where(m => !string.Equals(m.Role, "VIEWER", StringComparison.OrdinalIgnoreCase))
            .OrderBy(m => m.DisplayName)
            .ToList();
    }
}

public record ProjectWorkspaceLoadResult(
    bool IsSuccess,
    ProjectDetail? Project,
    EffectiveProjectPermissions? Permissions,
    string? ErrorMessage,
    int? StatusCode)
{
    public static ProjectWorkspaceLoadResult Success(ProjectDetail project, EffectiveProjectPermissions permissions)
        => new(true, project, permissions, null, 200);

    public static ProjectWorkspaceLoadResult Fail(string message, int? statusCode)
        => new(false, null, null, message, statusCode);
}