
using Microsoft.AspNetCore.Components;
using Worksync.Frontend.Models.Projects;

namespace Worksync.Frontend.Pages.Projects;

public partial class NewProject : ComponentBase
{
    protected int CurrentStep { get; set; } = 1;
    protected int TotalSteps => 6;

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
    // This stays empty until the backend team provides
    // the dedicated approved-employees endpoint.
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

    [Inject]
    protected NavigationManager Navigation { get; set; } = default!;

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

        DateError = StartDate.HasValue
                    && TargetDate.HasValue
                    && TargetDate.Value < StartDate.Value
            ? "Target date cannot be earlier than the start date."
            : null;

        return NameError is null
            && GoalError is null
            && DateError is null;
    }

    // Shared Continue / Create Project button
    protected Task HandleContinue()
    {
        if (CurrentStep == 1 && !ValidateProjectBasics())
        {
            return Task.CompletedTask;
        }

        if (CurrentStep < TotalSteps)
        {
            CurrentStep++;
            return Task.CompletedTask;
        }

        // Project creation will be connected to the backend service later.
        return Task.CompletedTask;
    }

    protected void HandleBack()
    {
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
    protected Task HandleTeamMembersChanged(List<ProjectWizardTeamMember> members)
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
        // Draft saving will be connected to the backend service later.
        return Task.CompletedTask;
    }
}
