using Worksync.Frontend.Models.Projects;

namespace Worksync.Frontend.Services.Projects;

public class ProjectContextState : IDisposable
{
    private readonly AuthState _authState;
    private string? _accountId;

    public ProjectContextState(AuthState authState)
    {
        _authState = authState;
        _accountId = authState.User?.Id;
        _authState.OnChange += HandleAuthChanged;
    }

    public IReadOnlyList<ProjectSummary> AccessibleProjects { get; private set; } =
        Array.Empty<ProjectSummary>();

    public ProjectDetail? ActiveProject { get; private set; }
    public EffectiveProjectPermissions? ActivePermissions { get; private set; }
    public ProjectConfigurationModel? ActiveConfiguration { get; private set; }
    public ProjectPreferenceModel? ActivePreference { get; private set; }

    public string CardPalette { get; private set; } = "DEFAULT";
    public string DisplayDensity { get; private set; } = "COMPACT";
    public void SetPersonalAppearance(string projectId,string palette,string density)
    {
        if (ActiveProject?.Id != projectId || ActivePermissions?.Role != ProjectRole.MEMBER) return;
        CardPalette = palette is "PLAIN" or "OCEAN" or "FOREST" or "SUNSET" ? palette : "DEFAULT";
        DisplayDensity = density == "COMFORTABLE" ? density : "COMPACT";
        OnChange?.Invoke();
    }

    public string? SetupProjectId { get; private set; }
    public void SetSetupProject(string? projectId)
    {
        if (SetupProjectId == projectId) return;
        SetupProjectId = projectId;
        OnChange?.Invoke();
    }
    public bool IsSetupProject(string projectId) => string.Equals(SetupProjectId, projectId, StringComparison.OrdinalIgnoreCase);

    public event Action? OnChange;

    public bool HasActiveProject => ActiveProject is not null;
    public bool IsProjectArchived => ActiveProject?.Status == ProjectStatus.ARCHIVED;

    private bool _hasCreationAuthorization;
    public void SetCreationAuthorization(bool available){_hasCreationAuthorization=available;OnChange?.Invoke();}
    public bool CanCreateProjects => _authState.IsActiveUser && _hasCreationAuthorization;

    public EffectiveWorkspaceRole WorkspaceRole
    {
        get
        {
            if (ActivePermissions is null)
                return EffectiveWorkspaceRole.None;

            return ActivePermissions.Role switch
            {
                ProjectRole.MANAGER => ActivePermissions.IsOwner
                    ? EffectiveWorkspaceRole.Owner
                    : EffectiveWorkspaceRole.Manager,

                ProjectRole.VIEWER => EffectiveWorkspaceRole.Viewer,

                ProjectRole.MEMBER => ActivePermissions.Responsibility switch
                {
                    ProjectResponsibility.TECHNICAL_LEAD =>
                        EffectiveWorkspaceRole.TechnicalLead,

                    ProjectResponsibility.QA_TESTER =>
                        EffectiveWorkspaceRole.QaTester,

                    _ => EffectiveWorkspaceRole.Developer
                },

                _ => EffectiveWorkspaceRole.None
            };
        }
    }

    public bool IsManagerOrOwner =>
        WorkspaceRole is EffectiveWorkspaceRole.Owner
            or EffectiveWorkspaceRole.Manager;

    public bool IsOwner =>
        WorkspaceRole == EffectiveWorkspaceRole.Owner && !IsProjectArchived;

    public bool Can(ProjectAction action) =>
        ActivePermissions?.AllowedActions.Contains(action) == true;

    public bool CanMutate(ProjectAction action) =>
        _authState.IsActiveUser && !IsProjectArchived && Can(action);

    public void SetAccessibleProjects(IEnumerable<ProjectSummary> projects)
    {
        AccessibleProjects = projects.ToList();
        OnChange?.Invoke();
    }

    public void SetActiveProject(
        ProjectDetail project,
        EffectiveProjectPermissions permissions,
        ProjectConfigurationModel configuration,
        ProjectPreferenceModel? preference = null)
    {
        CardPalette="DEFAULT";DisplayDensity="COMPACT";
        ActiveProject = project;
        ActivePermissions = permissions;
        ActiveConfiguration = configuration;
        ActivePreference = preference
            ?? new ProjectPreferenceModel { ProjectId = project.Id };

        OnChange?.Invoke();
    }

    public void UpdateConfiguration(ProjectConfigurationModel configuration)
    {
        ActiveConfiguration = configuration;
        OnChange?.Invoke();
    }

    public void UpdatePreference(ProjectPreferenceModel preference)
    {
        ActivePreference = preference;
        OnChange?.Invoke();
    }

    public void ClearActiveProject()
    {
        CardPalette="DEFAULT";DisplayDensity="COMPACT";
        ActiveProject = null;
        ActivePermissions = null;
        ActiveConfiguration = null;
        ActivePreference = null;

        OnChange?.Invoke();
    }

   private void HandleAuthChanged()
{
    if (!_authState.IsAuthenticated || _accountId != _authState.User?.Id)
    {
        SetupProjectId = null;
        _hasCreationAuthorization=false;
        AccessibleProjects = Array.Empty<ProjectSummary>();
        CardPalette="DEFAULT";DisplayDensity="COMPACT";
        ActiveProject = null;
        ActivePermissions = null;
        ActiveConfiguration = null;
        ActivePreference = null;
    }

    _accountId = _authState.User?.Id;
    // Notify subscribers whenever authentication or user details change.
    OnChange?.Invoke();
}
    public void Dispose()
    {
        _authState.OnChange -= HandleAuthChanged;
    }
}