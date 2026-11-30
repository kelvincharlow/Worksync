
namespace Worksync.Frontend.Models.Projects.Api;

public class ProjectConfigurationApiResponse
{
    public List<string> EnabledViews { get; set; } = new();

    public List<string> EnabledWorkTypes { get; set; } = new();
}
