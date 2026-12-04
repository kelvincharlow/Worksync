using Worksync.Frontend.Models.Projects.Api;

namespace Worksync.Frontend.Models.Projects;

/// <summary>Editable selections from the server, never a substitute for backend authorization.</summary>
public sealed class ProjectConfigurationInput
{
    public List<string> Types { get; private set; } = new();
    public List<string> Views { get; private set; } = new();

    public static ProjectConfigurationInput From(ProjectConfigurationApiResponse response) => new()
    {
        Types = response.EnabledWorkTypes.ToList(),
        Views = response.EnabledViews.ToList()
    };

    public string? ValidationError =>
        !Types.Contains("TASK") || !Types.Contains("BUG")
            ? "Tasks and Bugs must remain enabled. Reload the authoritative configuration before saving."
            : Types.Distinct().Count() != Types.Count || Views.Distinct().Count() != Views.Count
                || Types.Any(t => t is not ("TASK" or "BUG" or "EPIC" or "STORY"))
                || Views.Any(v => v is not ("LIST" or "BOARD"))
                    ? "This configuration contains unsupported selections. Reload before saving."
                    : null;
}
