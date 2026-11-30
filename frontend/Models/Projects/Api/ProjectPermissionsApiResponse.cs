
namespace Worksync.Frontend.Models.Projects.Api;

using Worksync.Frontend.Models.Projects;

public class ProjectPermissionsApiResponse
{
    public ProjectRole Role { get; set; }

    public ProjectResponsibility? Responsibility { get; set; }

    public bool IsOwner { get; set; }

    public List<ProjectAction> Actions { get; set; } = new();

    public ProjectConfigurationApiResponse Configuration { get; set; } = new();
}
