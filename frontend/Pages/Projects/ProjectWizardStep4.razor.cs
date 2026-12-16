
using Microsoft.AspNetCore.Components;
using Worksync.Frontend.Models.Projects;
using Worksync.Frontend.Models.Projects.Api;
using Worksync.Frontend.Services.Projects;

namespace Worksync.Frontend.Components.Projects;

public partial class ProjectWizardStep4 : ComponentBase
{
    [Inject]
    protected ProjectApiService ProjectApi { get; set; } = default!;

    [Inject] protected ProjectSetupApiService SetupApi {get;set;}=default!;
    [Parameter] public bool ServerSetupMode {get;set;}
    [Parameter] public string? SetupETag {get;set;}
    [Parameter] public EventCallback OnSetupConflict {get;set;}
    [Parameter] public bool ShowWizardHeader {get;set;}=true;
    [Parameter] public bool CanAppointManagers {get;set;}=true;
    [Parameter] public bool Disabled {get;set;}

    [Parameter]
    public string ProjectId { get; set; } = string.Empty;

    [Parameter]
    public int CurrentStep { get; set; } = 4;

    [Parameter]
    public int TotalSteps { get; set; } = 6;

    [Parameter]
    public string OwnerName { get; set; } = "You";

    [Parameter]
    public List<ApprovedEmployeeOption> ApprovedEmployees { get; set; } = new();

    [Parameter]
    public List<ProjectWizardTeamMember> AddedMembers { get; set; } = new();

    [Parameter]
    public EventCallback<List<ProjectWizardTeamMember>> OnTeamMembersChanged { get; set; }

    protected string SelectedEmployeeId { get; set; } = string.Empty;

    protected ProjectRole SelectedRole { get; set; } = ProjectRole.MEMBER;

    protected ProjectResponsibility? SelectedResponsibility { get; set; }

    protected string? _errorMessage;

    protected bool IsAddingMember { get; set; }

    protected IEnumerable<ProjectRole> ProjectRoles => CanAppointManagers
        ? new[]{ProjectRole.MEMBER,ProjectRole.MANAGER,ProjectRole.VIEWER}
        : new[]{ProjectRole.MEMBER,ProjectRole.VIEWER};

    protected List<ProjectResponsibility> ResponsibilityOptions { get; } = new()
    {
        ProjectResponsibility.TECHNICAL_LEAD,
        ProjectResponsibility.DEVELOPER,
        ProjectResponsibility.QA_TESTER
    };

    protected IEnumerable<ApprovedEmployeeOption> AvailableEmployees =>
        ApprovedEmployees.Where(employee =>
            !AddedMembers.Any(member =>
                member.EmployeeId == employee.EmployeeId));

    protected bool ShowResponsibilityField =>
        SelectedRole == ProjectRole.MEMBER;

    protected bool CanAddMember =>
        !Disabled && !IsAddingMember &&
        (SelectedRole != ProjectRole.MANAGER || CanAppointManagers) &&
        !string.IsNullOrWhiteSpace(ProjectId) &&
        !string.IsNullOrWhiteSpace(SelectedEmployeeId) &&
        AvailableEmployees.Any(employee =>
            employee.EmployeeId == SelectedEmployeeId) &&
        (SelectedRole != ProjectRole.MEMBER ||
         SelectedResponsibility.HasValue);

    protected override void OnParametersSet()
    {
        if (!ProjectRoles.Contains(SelectedRole)) { SelectedRole=ProjectRole.MEMBER; SelectedResponsibility=null; }
        if (!CanAddMember &&
            !IsAddingMember &&
            !AvailableEmployees.Any(employee =>
                employee.EmployeeId == SelectedEmployeeId))
        {
            SelectedEmployeeId =
                AvailableEmployees.FirstOrDefault()?.EmployeeId
                ?? string.Empty;
        }
    }

    protected async Task AddToProjectAsync()
    {
        _errorMessage = null;

        if (string.IsNullOrWhiteSpace(ProjectId))
        {
            _errorMessage = "The project ID is missing. Please return to the previous step and try again.";
            return;
        }

        if (string.IsNullOrWhiteSpace(SelectedEmployeeId))
        {
            _errorMessage = "Please select an employee.";
            return;
        }

        if (SelectedRole == ProjectRole.MEMBER &&
            !SelectedResponsibility.HasValue)
        {
            _errorMessage = "Please select a responsibility for this member.";
            return;
        }

        if (!CanAddMember)
        {
            _errorMessage = "Please select an available employee.";
            return;
        }

        var employee = ApprovedEmployees.FirstOrDefault(
            item => item.EmployeeId == SelectedEmployeeId);

        if (employee is null)
        {
            _errorMessage = "The selected employee could not be found.";
            return;
        }

        if (AddedMembers.Any(member =>
            member.EmployeeId == employee.EmployeeId))
        {
            _errorMessage = "This employee has already been added.";
            return;
        }

        IsAddingMember = true;

        try
        {
            var request = new AddProjectMemberApiRequest
            {
                UserId = employee.EmployeeId,
                Role = SelectedRole.ToString(),
                Responsibility = SelectedRole == ProjectRole.MEMBER
                    ? SelectedResponsibility?.ToString()
                    : null
            };

            var result = ServerSetupMode
                ? (await SetupApi.Member(ProjectId,request,SetupETag ?? "")).Result
                : await ProjectApi.AddProjectMemberAsync(ProjectId,request);

            if (!result.IsSuccess)
            {
                _errorMessage = result.ErrorMessage ?? "The employee could not be added to the project.";
                if(ServerSetupMode && (result.StatusCode is null or 412 or 403 or 404 or 409))
                {
                    await OnSetupConflict.InvokeAsync();
                    _errorMessage="Setup was reloaded. Review the saved team before retrying.";
                }

                return;
            }

            if (result.Data is null)
            {
                _errorMessage =
                    "The employee may have been added, but the server returned no member details. Please refresh the project before trying again.";

                return;
            }

            var savedMember = result.Data;

            var addedMember = new ProjectWizardTeamMember
            {
                EmployeeId = savedMember.UserId,
                Name = string.IsNullOrWhiteSpace(savedMember.DisplayName)
                    ? employee.Name
                    : savedMember.DisplayName,
                Role = Enum.TryParse<ProjectRole>(
                    savedMember.Role,
                    out var savedRole)
                    ? savedRole
                    : SelectedRole,
                Responsibility = Enum.TryParse<ProjectResponsibility>(
                    savedMember.Responsibility,
                    out var savedResponsibility)
                    ? savedResponsibility
                    : null
            };

            AddedMembers.Add(addedMember);

            SelectedEmployeeId =
                AvailableEmployees.FirstOrDefault()?.EmployeeId
                ?? string.Empty;

            SelectedRole = ProjectRole.MEMBER;
            SelectedResponsibility = null;

            await OnTeamMembersChanged.InvokeAsync(
                AddedMembers.ToList());
        }
        catch (Exception)
        {
            _errorMessage =
                "Something went wrong while adding the employee. Please try again.";
        }
        finally
        {
            IsAddingMember = false;
        }
    }

    // The backend currently has no member-removal endpoint.
    // Keep this handler only to explain why removal is unavailable.
    protected Task RemoveMemberAsync(ProjectWizardTeamMember member)
    {
        _errorMessage =
            "Removing a saved project member is not available yet.";

        return Task.CompletedTask;
    }
}
