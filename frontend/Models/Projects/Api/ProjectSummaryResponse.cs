
namespace Worksync.Frontend.Models.Projects.Api;

using Worksync.Frontend.Models.Projects;

public class ProjectSummaryResponse
{
    public string Id { get; set; } = string.Empty;

    public string Name { get; set; } = string.Empty;

    public ProjectStatus Status { get; set; }

    public ProjectRole Role { get; set; }

    public ProjectResponsibility? Responsibility { get; set; }

    public bool IsOwner { get; set; }
}
