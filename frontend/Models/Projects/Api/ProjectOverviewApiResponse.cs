using Worksync.Frontend.Models.WorkItems.Api;

namespace Worksync.Frontend.Models.Projects.Api;

public class ProjectOverviewApiResponse
{
    public ProjectResponse Project { get; set; } = new();
    public List<MilestoneApiResponse> Milestones { get; set; } = new();
    public WorkItemSummaryResponse WorkSummary { get; set; } = new();
}
