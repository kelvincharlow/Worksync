using Microsoft.AspNetCore.Components;
using Worksync.Frontend.Models.Projects;
using Worksync.Frontend.Pages.Projects;
namespace Worksync.Frontend.Components.Projects;

public partial class ProjectWizardStep4 : ComponentBase
{
    [Parameter]
    public int CurrentStep { get; set; } = 4;

    [Parameter]
    public int TotalSteps { get; set; } = 6;

    [Parameter]
    public string OwnerName { get; set; } = "You";

    // The parent wizard supplies the approved Users.
    [Parameter]
    public List<ApprovedUserOption> ApprovedUsers { get; set; } = new();

    // The parent wizard owns this list so members survive navigation.
    [Parameter]
    public List<ProjectWizardTeamMember> AddedMembers { get; set; } = new();

    protected string SelectedUserId { get; set; } = string.Empty;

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

    protected IEnumerable<ApprovedUserOption> AvailableUsers =>
        ApprovedUsers.Where(user =>
            !AddedMembers.Any(member =>
                member.UserId == user.UserId));

    protected bool ShowResponsibilityField =>
        SelectedRole == ProjectRole.MEMBER;

    protected bool CanAddMember =>
        !string.IsNullOrWhiteSpace(SelectedUserId)
        && AvailableUsers.Any(user =>
            user.UserId == SelectedUserId);

    protected override void OnParametersSet()
    {
        if (!CanAddMember)
        {
            SelectedUserId =
                AvailableUsers.FirstOrDefault()?.UserId
                ?? string.Empty;
        }
    }

    protected async Task AddToProjectAsync()
    {
        _errorMessage = null;

        if (!CanAddMember)
        {
            _errorMessage = "Please select an available user.";
            return;
        }

        var user = ApprovedUsers.FirstOrDefault(
            item => item.UserId == SelectedUserId);

        if (user is null)
        {
            _errorMessage = "The selected user could not be found.";
            return;
        }

        if (AddedMembers.Any(member =>
            member.UserId == user.UserId))
        {
            _errorMessage = "This user has already been added.";
            return;
        }

        AddedMembers.Add(new ProjectWizardTeamMember
        {
            UserId = user.UserId,
            Name = user.Name,
            Role = SelectedRole,
            Responsibility = ShowResponsibilityField
                ? SelectedResponsibility
                : null
        });

        SelectedRole = ProjectRole.MEMBER;
        SelectedResponsibility = null;

        SelectedUserId =
            AvailableUsers.FirstOrDefault()?.UserId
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
