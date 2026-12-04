
namespace Worksync.Frontend.Models.Projects.Api;

public class CreateProjectApiRequest
{
    public string Methodology { get; set; } = "SIMPLE_TASKING";

    public string Name { get; set; } = string.Empty;

    public string? Description { get; set; }

    public string? Requirements { get; set; }

    public string? Scope { get; set; }

    public string? Deliverables { get; set; }

    public string? SuccessCriteria { get; set; }

    public DateOnly? StartDate { get; set; }

    public DateOnly? DueDate { get; set; }
}
