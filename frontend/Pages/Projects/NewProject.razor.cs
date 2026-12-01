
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

    private bool EligibleUsersLoaded { get; set; }

    [Inject]
    protected ProjectApiService ProjectApi { get; set; } = default!;

    [Inject]
    protected NavigationManager Navigation { get; set; } = default!;

    // Step 1: Project basics
    protected string ProjectName { get; set; } = string.Empty;
    protected string ProjectGoal { get; set; } = string.Empty;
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

    // Step 2: Work approach
    protected string? SelectedApproachId { get; set; } = "task-tracking";

    protected string SelectedApproachDisplay =>
        SelectedApproachId switch
        {
            "task-tracking" => "Simple task tracking",
            "visual-board" => "Visual board",
            "sprint-planning" => "Sprint planning",
            _ => "Not selected"
        };

    // Step 3: Planning tools
    protected List<string> SelectedPlanningToolIds { get; set; } = new()
    {
        "tasks-bugs"
    };

    protected List<string> SelectedPlanningToolNames =>
        SelectedPlanningToolIds.Select(id => id switch
        {
            "tasks-bugs" => "Tasks and bugs",
            "epics" => "Epics",
            "user-stories" => "User stories",
            "milestones" => "Milestones",
            _ => id
        }).ToList();

    // Step 4: Team
    protected List<ApprovedEmployeeOption> ApprovedEmployees { get; set; } = new();
    protected List<ProjectWizardTeamMember> TeamMembers { get; set; } = new();

    // Step 5: Workspace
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

    // Step 1 validation
    private bool ValidateProjectBasics()
    {
        NameError = string.IsNullOrWhiteSpace(ProjectName)
            ? "Project name is required."
            : ProjectName.Trim().Length > 100
                ? "Project name cannot exceed 100 characters."
                : null;

        GoalError = string.IsNullOrWhiteSpace(ProjectGoal)
            ? "Please describe the goal of this project."
            : ProjectGoal.Trim().Length > 1000
                ? "Project description cannot exceed 1000 characters."
                : null;

        DateError = StartDate.HasValue &&
                    TargetDate.HasValue &&
                    TargetDate.Value < StartDate.Value
            ? "Target date cannot be earlier than the start date."
            : null;

        return NameError is null &&
               GoalError is null &&
               DateError is null;
    }

    // Continue button
    
protected async Task HandleContinue()
{
    if (IsBusy)
    {
        return;
    }

    ApiErrorMessage = null;

    if (CurrentStep == 1)
    {
        if (!ValidateProjectBasics())
        {
            return;
        }

        CurrentStep = 2;
        return;
    }

    if (CurrentStep == 2)
    {
        CurrentStep = 3;
        return;
    }

    if (CurrentStep == 3)
    {
        await CreateProjectAndLoadEligibleUsersAsync();
        return;
    }

    if (CurrentStep == 5)
    {
        CurrentStep = 6;
        return;
    }

    if (CurrentStep == 6)
    {
        if (string.IsNullOrWhiteSpace(CreatedProjectId))
        {
            ApiErrorMessage =
                "The project ID is missing. Please try again.";

            return;
        }

        Navigation.NavigateTo(
            $"/projects/{Uri.EscapeDataString(CreatedProjectId)}");

        return;
    }

    if (CurrentStep < TotalSteps)
    {
        CurrentStep++;
    }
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
                var request = new CreateProjectApiRequest
                {
                    Name = ProjectName.Trim(),
                    Description = ProjectGoal.Trim(),
                    StartDate = StartDate,
                    DueDate = TargetDate
                };

                var createResult =
                    await ProjectApi.CreateProjectAsync(request);

                if (!createResult.IsSuccess)
                {
                    ApiErrorMessage = createResult.ErrorMessage
                        ?? "The project could not be created.";

                    return;
                }

                CreatedProjectId = createResult.Data?.Id;

                if (string.IsNullOrWhiteSpace(CreatedProjectId))
                {
                    ApiErrorMessage =
                        "The project was created, but the server did not return its project ID.";

                    return;
                }
            }

            // If employee loading failed previously, retry it using
            // the existing project ID. Do not create another project.
            if (!EligibleUsersLoaded)
            {
                var eligibleResult =
                    await ProjectApi.GetEligibleUsersAsync(
                        CreatedProjectId,
                        page: 0,
                        size: 100);

                if (!eligibleResult.IsSuccess)
                {
                    ApiErrorMessage = eligibleResult.ErrorMessage
                        ?? "The project was created, but eligible employees could not be loaded.";

                    return;
                }

                ApprovedEmployees = eligibleResult.Data?.Content
                    .Select(user => new ApprovedEmployeeOption
                    {
                        EmployeeId = user.Id,
                        Name = user.DisplayName
                    })
                    .ToList() ?? new List<ApprovedEmployeeOption>();

                EligibleUsersLoaded = true;
            }

            // Move to Step 4 only after employee loading succeeds.
            CurrentStep = 4;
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

    protected void HandleBack()
    {
        if (IsBusy)
        {
            return;
        }

        ApiErrorMessage = null;

        if (CurrentStep > 1)
        {
            CurrentStep--;
        }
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
    protected Task HandleTeamMembersChanged(
        List<ProjectWizardTeamMember> members)
    {
        TeamMembers = members.ToList();
        return Task.CompletedTask;
    }

    // Step 5 callbacks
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
        // Draft saving will be connected separately.
        return Task.CompletedTask;
    }
}
