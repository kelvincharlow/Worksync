using Worksync.Frontend.Models.Projects;

namespace Worksync.Frontend.Models.Projects.Api;

public class ProjectResponse
{
    public string Id { get; set; } = string.Empty;
    public string Methodology { get; set; } = string.Empty;
    public string Name { get; set; } = string.Empty;
    public string? Description { get; set; }
    public string? Requirements { get; set; }
    public string? Scope { get; set; }
    public string? Deliverables { get; set; }
    public string? SuccessCriteria { get; set; }
    public DateOnly? StartDate { get; set; }
    public DateOnly? DueDate { get; set; }
    public string CreatorUserId { get; set; } = string.Empty;
    public string OwnerUserId { get; set; } = string.Empty;
    public ProjectStatus Status { get; set; }
    public ProjectPermissionsApiResponse Permissions { get; set; } = new();
    public DateTimeOffset CreatedAt { get; set; }
    public DateTimeOffset UpdatedAt { get; set; }
}