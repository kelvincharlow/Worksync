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

    public bool IsManager => _projectContext.ActivePermissions?.Role == ProjectRole.MANAGER;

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

    public bool CanCreateWorkItem => IsManagerOrLead && !IsArchived && new[]{ProjectAction.CREATE_TASK,ProjectAction.CREATE_EPIC,ProjectAction.CREATE_STORY}.Any(_projectContext.Can);
    public bool CanReportBug => _projectContext.CanMutate(ProjectAction.REPORT_BUG);

    public bool ListViewEnabled => _projectContext.ActiveConfiguration?.ListViewEnabled ?? false;
    public bool BoardViewEnabled => _projectContext.ActiveConfiguration?.BoardViewEnabled ?? false;

    public async Task<ProjectWorkspaceLoadResult> LoadAsync(string projectId, bool forceRefresh = false, bool activateCompletedSetup = false)
    {
        if (_projectContext.IsSetupProject(projectId) && !activateCompletedSetup)
            return ProjectWorkspaceLoadResult.Fail("This project's setup is incomplete. Resume the wizard to open its workspace.", 409);
        if (!forceRefresh
            && _projectContext.HasActiveProject
            && string.Equals(_projectContext.ActiveProject?.Id, projectId, StringComparison.OrdinalIgnoreCase)
            && _projectContext.ActivePermissions is not null)
        {
            return ProjectWorkspaceLoadResult.Success(_projectContext.ActiveProject!, _projectContext.ActivePermissions);
        }

        var accountId = _authState.User?.Id;
        var projectTask = _projectApi.GetProjectAsync(projectId);
        var permTask = _projectApi.GetMyPermissionsAsync(projectId);

        await Task.WhenAll(projectTask, permTask);

        if (!_authState.IsActiveUser || accountId != _authState.User?.Id)
            return ProjectWorkspaceLoadResult.Fail("The account changed. Please reopen your workspace.", 401);
        var projectResult = projectTask.Result;
        if (!projectResult.IsSuccess || projectResult.Data is null)
        {
            return ProjectWorkspaceLoadResult.Fail(
                projectResult.ErrorMessage ?? "Unable to load this project.",
                projectResult.StatusCode);
        }

        if (projectResult.Data.Status is ProjectStatus.PENDING_SETUP or ProjectStatus.CANCELLED)
            return ProjectWorkspaceLoadResult.Fail(
                "This project is not active and cannot be opened for normal work.",
                409);

        if (!permTask.Result.IsSuccess || permTask.Result.Data is null)
            return ProjectWorkspaceLoadResult.Fail(permTask.Result.ErrorMessage ?? "Unable to load project permissions.", permTask.Result.StatusCode);
        var project = projectResult.Data;
        var permissionsApi = permTask.Result.Data;

        var detail = new ProjectDetail
        {
            Id = project.Id,
            Methodology = project.Methodology,
            Name = project.Name,
            Description = project.Description ?? string.Empty,
            Requirements = project.Requirements,
            Scope = project.Scope,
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
            ListViewEnabled = enabledViews.Contains("LIST", StringComparer.OrdinalIgnoreCase),
            BoardViewEnabled = enabledViews.Contains("BOARD", StringComparer.OrdinalIgnoreCase),
            EpicsEnabled = enabledTypes.Contains("EPIC", StringComparer.OrdinalIgnoreCase),
            StoriesEnabled = enabledTypes.Contains("STORY", StringComparer.OrdinalIgnoreCase),
            MilestonesEnabled = effectivePermissions.AllowedActions.Contains(ProjectAction.VIEW_PROJECT_MILESTONES),
            ReportsEnabled = false,
            ActivityEnabled = false
        };

        if (_projectContext.IsSetupProject(projectId) && !activateCompletedSetup)
            return ProjectWorkspaceLoadResult.Fail("Resume project setup before opening this workspace.", 409);
        ProjectPreferenceApiResponse? personal = null;
        if (effectivePermissions.Role == ProjectRole.MEMBER) {
            var appearance = await _projectApi.GetPreferencesAsync(projectId);
            if (!_authState.IsActiveUser || accountId != _authState.User?.Id)
                return ProjectWorkspaceLoadResult.Fail("The account changed. Please reopen your workspace.",401);
            if (appearance.IsSuccess) personal = appearance.Data;
        }
        _projectContext.SetActiveProject(detail, effectivePermissions, config);
        if (personal is not null) _projectContext.SetPersonalAppearance(projectId,personal.Preferences.CardPalette,personal.Preferences.Density);

        return ProjectWorkspaceLoadResult.Success(detail, effectivePermissions);
    }

    public async Task<ApiResult<string>> EntryRouteAsync(string projectId) {
        var load=await LoadAsync(projectId,forceRefresh:true);
        if(!load.IsSuccess)return ApiResult<string>.Fail(load.ErrorMessage??"Project unavailable",load.StatusCode);
        if(IsViewer)return ApiResult<string>.Ok($"/projects/{projectId}/delivery");
        if(IsManager)return ApiResult<string>.Ok($"/projects/{projectId}/overview");
        var preferences=await _projectApi.GetPreferencesAsync(projectId);
        if(!preferences.IsSuccess||preferences.Data is null)return ApiResult<string>.Fail(preferences.ErrorMessage??"Preferences unavailable",preferences.StatusCode);
        var suffix=preferences.Data.EffectiveLandingPage switch {
            "TECHNICAL_OVERVIEW"=>"technical-overview","DEVELOPMENT_OVERVIEW"=>"development-overview","TESTING_OVERVIEW"=>"testing-overview",
            "LIST" when ListViewEnabled=>"list","BOARD" when BoardViewEnabled=>"board",_=>"planning"};
        return ApiResult<string>.Ok($"/projects/{projectId}/{suffix}");
    }

    public async Task<ApiResult<List<ProjectSummary>>> RefreshProjectsAsync()
    {
        var creationAccount=_authState.User?.Id;
        var creation=await _projectApi.GetCreationAuthorizationsAsync();
        if(creationAccount==_authState.User?.Id)_projectContext.SetCreationAuthorization(creation.IsSuccess && creation.Data?.Count>0);

        var accountId = _authState.User?.Id;
        var result = await _projectApi.GetMyProjectsAsync();
        if (!_authState.IsActiveUser || accountId != _authState.User?.Id)
            return ApiResult<List<ProjectSummary>>.Fail("The account changed. Please reopen your workspace.");
        if (!result.IsSuccess || result.Data is null)
            return ApiResult<List<ProjectSummary>>.Fail(result.ErrorMessage ?? "Unable to load projects.", result.StatusCode);
        var projects = result.Data.Select(p => new ProjectSummary {
            Id = p.Id, Name = p.Name, Status = p.Status, CurrentUserRole = p.Role,
            CurrentUserResponsibility = p.Responsibility, IsCurrentUserOwner = p.IsOwner
        }).ToList();
        _projectContext.SetAccessibleProjects(projects);
        return ApiResult<List<ProjectSummary>>.Ok(projects);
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