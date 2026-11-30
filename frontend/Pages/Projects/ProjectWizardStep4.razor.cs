
using Microsoft.AspNetCore.Components;
using Worksync.Frontend.Models.Projects;

namespace Worksync.Frontend.Components.Projects;

public partial class ProjectWizardStep4 : ComponentBase
{
    [Parameter]
    public int CurrentStep { get; set; } = 4;

    [Parameter]
    public int TotalSteps { get; set; } = 6;

    [Parameter]
    public string OwnerName { get; set; } = "You";

    // The parent wizard supplies the approved employees.
    [Parameter]
    public List<ApprovedEmployeeOption> ApprovedEmployees { get; set; } = new();

    // The parent wizard owns this list so members survive navigation.
    [Parameter]
    public List<ProjectWizardTeamMember> AddedMembers { get; set; } = new();

    protected string SelectedEmployeeId { get; set; } = string.Empty;

    protected ProjectRole SelectedRole { get; set; } = ProjectRole.MEMBER;

    protected ProjectResponsibility? SelectedResponsibility { get; set; }

    protected string? _errorMessage;

    protected List<ProjectRole> ProjectRoles { get; } = new()
    {
        ProjectRole.MEMBER,
        ProjectRole.MANAGER,
        ProjectRole.VIEWER
    };

    protected List<ProjectResponsibility> ResponsibilityOptions { get; } = new()
    {
        ProjectResponsibility.TECHNICAL_LEAD,
        ProjectResponsibility.DEVELOPER,
        ProjectResponsibility.QA_TESTER
    };

    // Notify the parent whenever team members change.
    [Parameter]
    public EventCallback<List<ProjectWizardTeamMember>> OnTeamMembersChanged { get; set; }

    protected IEnumerable<ApprovedEmployeeOption> AvailableEmployees =>
        ApprovedEmployees.Where(employee =>
            !AddedMembers.Any(member =>
                member.EmployeeId == employee.EmployeeId));

    protected bool ShowResponsibilityField =>
        SelectedRole == ProjectRole.MEMBER;

    protected bool CanAddMember =>
        !string.IsNullOrWhiteSpace(SelectedEmployeeId)
        && AvailableEmployees.Any(employee =>
            employee.EmployeeId == SelectedEmployeeId);

    protected override void OnParametersSet()
    {
        if (!CanAddMember)
        {
            SelectedEmployeeId =
                AvailableEmployees.FirstOrDefault()?.EmployeeId
                ?? string.Empty;
        }
    }

    protected async Task AddToProjectAsync()
    {
        _errorMessage = null;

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

        AddedMembers.Add(new ProjectWizardTeamMember
        {
            EmployeeId = employee.EmployeeId,
            Name = employee.Name,
            Role = SelectedRole,
            Responsibility = ShowResponsibilityField
                ? SelectedResponsibility
                : null
        });

        SelectedRole = ProjectRole.MEMBER;
        SelectedResponsibility = null;

        SelectedEmployeeId =
            AvailableEmployees.FirstOrDefault()?.EmployeeId
            ?? string.Empty;

        await NotifyTeamMembersChangedAsync();
    }

    protected async Task RemoveMemberAsync(ProjectWizardTeamMember member)
    {
        AddedMembers.Remove(member);
        _errorMessage = null;

        await NotifyTeamMembersChangedAsync();
    }

    private async Task NotifyTeamMembersChangedAsync()
    {
        await OnTeamMembersChanged.InvokeAsync(AddedMembers.ToList());
    }
}
