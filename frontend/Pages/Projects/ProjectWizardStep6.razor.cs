
using Microsoft.AspNetCore.Components;

namespace Worksync.Frontend.Components.Projects;

public partial class ProjectWizardStep6 : ComponentBase
{
    [Parameter]
    public int CurrentStep { get; set; } = 6;

    [Parameter]
    public int TotalSteps { get; set; } = 6;

    // Project details supplied by the parent wizard.

    [Parameter]
    public string ProjectName { get; set; } = string.Empty;

    [Parameter]
    public string WorkApproach { get; set; } = string.Empty;

    [Parameter]
    public string Visibility { get; set; } = "Private";

    [Parameter]
    public int TeamMemberCount { get; set; } = 1;

    [Parameter]
    public List<string> PlanningTools { get; set; } = new();

    [Parameter]
    public List<string> WorkspaceTools { get; set; } = new();

    [Parameter]
    public string DefaultPage { get; set; } = "Overview";

    // Build the review cards from the supplied project details.

    protected List<ReviewItem> ReviewItems => new()
    {
        new ReviewItem(
            "Project",
            DisplayValue(ProjectName, "Not provided")),

        new ReviewItem(
            "Work approach",
            DisplayValue(WorkApproach, "Not selected")),

        new ReviewItem(
            "Visibility",
            DisplayValue(Visibility, "Private")),

        new ReviewItem(
            "Team",
            FormatMemberCount(TeamMemberCount)),

        new ReviewItem(
            "Planning tools",
            FormatToolList(PlanningTools)),

        new ReviewItem(
            "Workspace tools",
            FormatToolList(WorkspaceTools)),

        new ReviewItem(
            "Default page",
            DisplayValue(DefaultPage, "Overview")),
    };

    private static string FormatMemberCount(int count)
    {
        return count == 1 ? "1 member" : $"{count} members";
    }

    private static string DisplayValue(string? value, string fallback)
    {
        return string.IsNullOrWhiteSpace(value) ? fallback : value;
    }

    private static string FormatToolList(List<string>? tools)
    {
        return tools is { Count: > 0 }
            ? string.Join(", ", tools)
            : "None selected";
    }

    protected record ReviewItem(string Label, string Value);
}
