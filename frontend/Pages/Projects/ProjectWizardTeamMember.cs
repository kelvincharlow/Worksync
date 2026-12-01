
using Worksync.Frontend.Models.Projects;

namespace Worksync.Frontend.Pages.Projects;

public class ProjectWizardTeamMember
{
    public string UserId { get; set; } = string.Empty;

    public string Name { get; set; } = string.Empty;

    public ProjectRole Role { get; set; } = ProjectRole.MEMBER;

    public ProjectResponsibility? Responsibility { get; set; }
}
