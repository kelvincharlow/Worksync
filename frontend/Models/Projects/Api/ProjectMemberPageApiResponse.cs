namespace Worksync.Frontend.Models.Projects.Api;

public class ProjectMemberPageApiResponse
{
    public List<ProjectMemberApiResponse> Content { get; set; } = new();
    public long TotalElements { get; set; }
}
