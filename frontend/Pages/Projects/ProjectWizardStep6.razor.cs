
using Microsoft.AspNetCore.Components;
using Worksync.Frontend.Models.Projects;

namespace Worksync.Frontend.Components.Projects;

public partial class ProjectWizardStep6 : ComponentBase
{
    [Parameter]
    public int CurrentStep { get; set; } = 5;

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

    [Parameter] public string? Description {get;set;}
    [Parameter] public string? Requirements {get;set;}
    [Parameter] public string? Scope {get;set;}
    [Parameter] public string? Deliverables {get;set;}
    [Parameter] public string? SuccessCriteria {get;set;}
    [Parameter] public DateOnly? StartDate {get;set;}
    [Parameter] public DateOnly? DueDate {get;set;}

    [Parameter] public List<ProjectWizardTeamMember> Members { get; set; } = new();

    // Build the review cards from the supplied project details.

    protected List<ReviewItem> ReviewItems => new()
    {
        new ReviewItem(
            "Project",
            DisplayValue(ProjectName, "Not provided")),

        new("Description / Goal", DisplayValue(Description,"Not provided")),
        new("Requirements", DisplayValue(Requirements,"Not provided")),
        new("Project Scope", DisplayValue(Scope,"Not provided")),
        new("Expected Deliverables", DisplayValue(Deliverables,"Not provided")),
        new("Success Criteria", DisplayValue(SuccessCriteria,"Not provided")),
        new("Start Date", StartDate?.ToString("yyyy-MM-dd") ?? "Not set"),
        new("Target Completion Date", DueDate?.ToString("yyyy-MM-dd") ?? "Not set"),
        new ReviewItem(
            "Management Methodology",
            DisplayValue(WorkApproach, "Not selected")),

        new ReviewItem(
            "Visibility",
            DisplayValue(Visibility, "Private")),

        new ReviewItem(
            "Team",
            FormatMemberCount(TeamMemberCount)),

        new ReviewItem(
            "Enabled work types",
            FormatToolList(PlanningTools)),

        new ReviewItem(
            "Views configured next",
            WorkspaceTools is { Count: > 0 } ? string.Join(", ", WorkspaceTools) : "Choose List and Board in Step 6"),

        new ReviewItem(
            "Open after setup",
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
