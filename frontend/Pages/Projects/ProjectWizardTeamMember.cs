namespace Worksync.Frontend.Models.Projects;

public class ProjectWizardTeamMember
{
    public bool IsOwner {get;set;}
    public string EmployeeId { get; set; } = string.Empty;

    public string Name { get; set; } = string.Empty;

    public ProjectRole Role { get; set; } = ProjectRole.MEMBER;

    public ProjectResponsibility? Responsibility { get; set; }
}