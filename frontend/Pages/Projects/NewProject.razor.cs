
using Microsoft.AspNetCore.Components;
using Worksync.Frontend.Models.Projects;
using Worksync.Frontend.Models.Projects.Api;
using Worksync.Frontend.Services.Projects;

namespace Worksync.Frontend.Pages.Projects;

public partial class NewProject : ComponentBase
{
    protected int CurrentStep { get; set; } = 1;
    protected int TotalSteps => 6;

    // Backend project state
    protected string? CreatedProjectId { get; set; }
    protected bool IsBusy { get; set; }
    protected string? ApiErrorMessage { get; set; }

    [Inject] protected ProjectContextState Context { get; set; } = default!;
    [Inject] protected ProjectSetupState Setup { get; set; } = default!;
    protected bool RecoveryFailed { get; set; }

    private string? setupAccountId;
    private bool EligibleUsersLoaded { get; set; }
    private bool CreationOutcomeUnknown;
    [Inject] protected ProjectWorkspaceContextLoader WorkspaceLoader { get; set; } = default!;

    [Inject]
    protected ProjectApiService ProjectApi { get; set; } = default!;

    [Inject]
    protected NavigationManager Navigation { get; set; } = default!;

    // Step 1: Project basics
    private string projectName = string.Empty;
    protected string ProjectName
    {
        get => projectName;
        set
        {
            projectName = value;
            if (NameError is not null) NameError = ValidateName(value);
        }
    }
    private static string? ValidateName(string value) => string.IsNullOrWhiteSpace(value)
        ? "Project name is required." : value.Trim().Length > 200
            ? "Project name cannot exceed 200 characters." : null;
    protected string ProjectGoal { get; set; } = string.Empty;
    protected string Requirements { get; set; } = string.Empty;
    protected string Scope { get; set; } = string.Empty;
    protected string Deliverables { get; set; } = string.Empty;
    protected string SuccessCriteria { get; set; } = string.Empty;
    protected DateOnly? StartDate { get; set; }
    protected DateOnly? TargetDate { get; set; }

    protected Task HandleStartDateChanged()
    {
        if (StartDate.HasValue &&
            TargetDate.HasValue &&
            TargetDate.Value < StartDate.Value)
        {
            TargetDate = null;
            DateError = null;
        }

        return Task.CompletedTask;
    }

    protected string? NameError { get; set; }
    protected string? GoalError { get; set; }
    protected string? DateError { get; set; }

    // Step 2: Persisted management methodology
    protected string? SelectedApproachId { get; set; } = "SIMPLE_TASKING";

    protected string SelectedApproachDisplay => SelectedApproachId == "SIMPLE_TASKING" ? "Simple Tasking" : "Unsupported methodology";

    // Step 3: Mandatory core and optional work types
    protected List<string> SelectedPlanningToolIds { get; set; } = new()
    {
        "TASK", "BUG"
    };

    protected List<string> SelectedPlanningToolNames =>
        SelectedPlanningToolIds.Select(id => id switch
        {
            "TASK" => "Tasks", "BUG" => "Bugs",
            "EPIC" => "Epics",
            "STORY" => "User stories",
            "milestones" => "Milestones",
            _ => id
        }).ToList();

    // Step 4: Team
    protected List<ApprovedEmployeeOption> ApprovedEmployees { get; set; } = new();
    protected List<ProjectWizardTeamMember> TeamMembers { get; set; } = new();

    // Step 6: Optional List/Board views
    protected List<string> EnabledModuleIds { get; set; } = new();

    protected List<string> SelectedWorkspaceToolNames =>
        EnabledModuleIds.Select(id => id switch
        {
            "list-view" => "List view",
            "board-view" => "Board view",
            "reports" => "Reports",
            "activity" => "Activity",
            _ => id
        }).ToList();

    protected string DefaultProjectPage { get; set; } = "Overview";

    protected override async Task OnInitializedAsync()
    {
        IsBusy = true;
        try
        {
            await Setup.InitializeAsync();
            setupAccountId = Setup.AccountId;
            if (Setup.Checkpoint is not { } saved)
            {
                if (!Context.CanCreateProjects)
                {
                    RecoveryFailed = true;
                    ApiErrorMessage = "PROJECT_CREATE is required to start a new project.";
                }
                return;
            }
            CreatedProjectId = saved.ProjectId; // Never repeat POST when recovery fails.
            CurrentStep = saved.Step;
            var result = await ProjectApi.GetProjectAsync(saved.ProjectId);
            if (!result.IsSuccess || result.Data is null || !result.Data.Permissions.IsOwner)
            {
                RecoveryFailed = true;
                ApiErrorMessage = result.ErrorMessage ?? "Setup recovery requires current Owner access. The saved project has not been deleted.";
                return;
            }
            // Reload the real team; a checkpoint can predate a successful membership request.
            if (!await ReloadTeamAsync()) { RecoveryFailed = true; return; }
            ApplyPersistedDetails(result.Data);
            // The server is authoritative. Legacy cached choices must never overwrite configuration on recovery.
            ApplyConfiguration(result.Data.Permissions.Configuration);
            if (SelectedApproachId != "SIMPLE_TASKING")
            {
                RecoveryFailed = true;
                ApiErrorMessage = "This project does not report the supported V2 methodology. Setup is preserved; check the backend version.";
                return;
            }
            if (CurrentStep == 4) await LoadEligibleUsersAsync();
        }
        finally { IsBusy = false; }
    }

    protected async Task RetryRecoveryAsync()
    {
        RecoveryFailed = false;
        await OnInitializedAsync();
    }

    private void ApplyPersistedDetails(ProjectResponse data)
    {
        ProjectName=data.Name;ProjectGoal=data.Description??"";Requirements=data.Requirements??"";
        Scope=data.Scope??"";Deliverables=data.Deliverables??"";SuccessCriteria=data.SuccessCriteria??"";
        StartDate=data.StartDate;TargetDate=data.DueDate;
        SelectedApproachId=data.Methodology;
    }

    private static string? Optional(string value) => string.IsNullOrWhiteSpace(value) ? null : value.Trim();

    private Task SaveSetupAsync() => string.IsNullOrWhiteSpace(CreatedProjectId)
        ? Task.CompletedTask : Setup.SaveAsync(CreatedProjectId, CurrentStep, TeamMembers, setupAccountId ?? Setup.AccountId, SelectedApproachId,SelectedPlanningToolIds,EnabledModuleIds);

    // Step 1 validation
    private bool ValidateProjectBasics()
    {
        NameError = ValidateName(ProjectName);

        GoalError = null; // Description is optional; no guessed backend length limit.

        DateError = StartDate.HasValue &&
                    TargetDate.HasValue &&
                    TargetDate.Value < StartDate.Value
            ? "Target date cannot be earlier than the start date."
            : null;

        return NameError is null &&
               GoalError is null &&
               DateError is null;
    }

    private void ApplyConfiguration(ProjectConfigurationApiResponse configuration)
    {
        SelectedPlanningToolIds = configuration.EnabledWorkTypes.ToList();
        EnabledModuleIds = configuration.EnabledViews.Select(v => v == "LIST" ? "list-view" : v == "BOARD" ? "board-view" : v).ToList();
    }

    protected async Task HandleContinue()
    {
        if (IsBusy || RecoveryFailed) return;
        IsBusy = true;
        ApiErrorMessage = null;
        try
        {
            if (CurrentStep == 1)
            {
                if (!ValidateProjectBasics()) return;
                CurrentStep = 2;
            }
            else if (CurrentStep == 2)
            {
                if (SelectedApproachId != "SIMPLE_TASKING") { ApiErrorMessage = "Choose the available Simple Tasking methodology."; return; }
                CurrentStep = 3;
            }
            else if (CurrentStep == 3)
            {
                await CreateProjectAndLoadEligibleUsersAsync();
                return;
            }
            else if (CurrentStep == 4)
            {
                if (!await ReloadTeamAsync()) return;
                CurrentStep = 5;
            }
            else if (CurrentStep == 6)
            {
                if (string.IsNullOrWhiteSpace(CreatedProjectId)) { ApiErrorMessage = "The saved project ID is missing."; return; }
                var result = await ProjectApi.UpdateViewsAsync(CreatedProjectId,
                    EnabledModuleIds.Select(v => v == "list-view" ? "LIST" : v == "board-view" ? "BOARD" : v));
                if (!result.IsSuccess || result.Data is null) { ApiErrorMessage = result.ErrorMessage ?? "Views could not be saved. Retry with the same project."; return; }
                ApplyConfiguration(result.Data);
                await SaveSetupAsync();
                var projects = await WorkspaceLoader.RefreshProjectsAsync();
                if (!projects.IsSuccess) { ApiErrorMessage = projects.ErrorMessage; return; }
                var load = await WorkspaceLoader.LoadAsync(CreatedProjectId, forceRefresh: true, activateCompletedSetup: true);
                if (!load.IsSuccess) { ApiErrorMessage = load.ErrorMessage; return; }
                await Setup.CompleteAsync(CreatedProjectId, setupAccountId ?? Setup.AccountId);
                Navigation.NavigateTo($"/projects/{Uri.EscapeDataString(CreatedProjectId)}/overview");
                return;
            }
            else CurrentStep++;
            await SaveSetupAsync();
        }
        catch (Exception) { ApiErrorMessage = "Setup could not be completed. Your saved project is preserved; retry this step."; }
        finally { IsBusy = false; }
    }

    private async Task CreateProjectAndLoadEligibleUsersAsync()
    {
        IsBusy = true;
        ApiErrorMessage = null;

        try
        {
            // Create the project only if it has not already been created.
            if (string.IsNullOrWhiteSpace(CreatedProjectId))
            {
                if (CreationOutcomeUnknown)
                {
                    ApiErrorMessage = "The previous creation outcome is uncertain. Check My Projects before starting another project.";
                    return;
                }
                var request = new CreateProjectApiRequest
                {
                    Name = ProjectName.Trim(),
                    Description = Optional(ProjectGoal),
                    Requirements = Optional(Requirements), Scope = Optional(Scope),
                    Deliverables = Optional(Deliverables), SuccessCriteria = Optional(SuccessCriteria),
                    StartDate = StartDate,
                    DueDate = TargetDate,
                    Methodology = SelectedApproachId ?? "SIMPLE_TASKING"
                };

                var createResult =
                    await ProjectApi.CreateProjectAsync(request);

                if (!createResult.IsSuccess)
                {
                    CreationOutcomeUnknown = createResult.StatusCode is null or >= 200 and < 300;
                    ApiErrorMessage = createResult.ErrorMessage
                        ?? "The project could not be created.";

                    return;
                }

                if (createResult.Data is not null) ApplyPersistedDetails(createResult.Data);
                CreatedProjectId = createResult.Data?.Id;

                if (string.IsNullOrWhiteSpace(CreatedProjectId))
                {
                    CreationOutcomeUnknown = true;
                    ApiErrorMessage =
                        "The project was created, but the server did not return its project ID.";

                    return;
                }
            }

            // Checkpoint creation before configuration so retries never duplicate a project.
            await SaveSetupAsync();
            var config=await ProjectApi.UpdateWorkTypesAsync(CreatedProjectId,SelectedPlanningToolIds);
            if(!config.IsSuccess || config.Data is null){ApiErrorMessage=config.ErrorMessage??"Project created. Retry configuration.";return;}
            ApplyConfiguration(config.Data);
            // Persistence is required for team setup; workspace activation is Step 6 only.
            CurrentStep = 4;
            await SaveSetupAsync();
            await LoadEligibleUsersAsync();
        }
        catch (Exception)
        {
            ApiErrorMessage =
                "Something went wrong while setting up the project. Please try again.";
        }
        finally
        {
            IsBusy = false;
        }
    }

    private async Task<bool> ReloadTeamAsync()
    {
        if (string.IsNullOrWhiteSpace(CreatedProjectId)) return false;
        var result = await ProjectApi.GetProjectMembersAsync(CreatedProjectId);
        if (!result.IsSuccess || result.Data is null)
        {
            ApiErrorMessage = result.ErrorMessage ?? "The saved team could not be loaded. Retry without creating another project.";
            return false;
        }
        TeamMembers = result.Data.Where(m => !m.IsOwner).Select(m => new ProjectWizardTeamMember {
            EmployeeId = m.UserId, Name = m.DisplayName,
            Role = Enum.Parse<ProjectRole>(m.Role),
            Responsibility = Enum.TryParse<ProjectResponsibility>(m.Responsibility, out var responsibility) ? responsibility : null
        }).ToList();
        return true;
    }

    private async Task LoadEligibleUsersAsync()
    {
            if (!EligibleUsersLoaded)
            {
                var available = new List<ApprovedEmployeeOption>();
                for (var page = 0; ; page++)
                {
                    var eligibleResult = await ProjectApi.GetEligibleUsersAsync(CreatedProjectId, page: page, size: 100);
                    if (!eligibleResult.IsSuccess || eligibleResult.Data is null)
                    {
                        ApiErrorMessage = eligibleResult.ErrorMessage ?? "Project created. Retry loading eligible users; do not create another project.";
                        return;
                    }
                    available.AddRange(eligibleResult.Data.Content.Select(user => new ApprovedEmployeeOption {
                        EmployeeId = user.Id, Name = user.DisplayName
                    }));
                    if (available.Count >= eligibleResult.Data.TotalElements || eligibleResult.Data.Content.Count == 0) break;
                }
                ApprovedEmployees = available;

                EligibleUsersLoaded = true;
            }

    }

    protected async Task HandleBack()
    {
        if (IsBusy)
        {
            return;
        }

        ApiErrorMessage = null;

        if (CurrentStep > 1)
        {
            CurrentStep--;
            await SaveSetupAsync();
        }
    }

    protected async Task RetryEligibleUsersAsync()
    {
        if (IsBusy || RecoveryFailed) return;
        IsBusy = true;
        ApiErrorMessage = null;
        try { await LoadEligibleUsersAsync(); }
        finally { IsBusy = false; }
    }

    // Step 2 callback
    protected Task HandleApproachChanged(string? approachId)
    {
        SelectedApproachId = approachId;
        return Task.CompletedTask;
    }

    // Step 3 callback
    protected Task HandlePlanningToolsChanged(List<string> toolIds)
    {
        SelectedPlanningToolIds = toolIds.ToList();
        return Task.CompletedTask;
    }

    // Step 4 callback
    protected async Task HandleTeamMembersChanged(
        List<ProjectWizardTeamMember> members)
    {
        TeamMembers = members.ToList();
        await SaveSetupAsync();
    }

    // Step 6 callbacks
    protected Task HandleModulesChanged(List<string> moduleIds)
    {
        EnabledModuleIds = moduleIds.ToList();
        return Task.CompletedTask;
    }

    protected Task HandleDefaultPageChanged(string page)
    {
        DefaultProjectPage = page;
        return Task.CompletedTask;
    }

    protected Task HandleCancel()
    {
        Navigation.NavigateTo("/home");
        return Task.CompletedTask;
    }

    protected Task HandleSaveDraft()
    {
        ApiErrorMessage = "Draft saving is not available. A project saved at Step 3 remains in My Projects.";
        return Task.CompletedTask;
    }
}
