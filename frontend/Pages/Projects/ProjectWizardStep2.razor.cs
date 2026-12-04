
using Microsoft.AspNetCore.Components;

namespace Worksync.Frontend.Pages.Projects;

public partial class ProjectWizardStep2 : ComponentBase
{
    // The six steps displayed in the progress tracker.
    protected List<WizardStep> Steps { get; } = new()
    {
        new WizardStep(1, "Project Basics"),
        new WizardStep(2, "Management Methodology"),
        new WizardStep(3, "Work Structure"),
        new WizardStep(4, "Team Members"),
        new WizardStep(5, "Review"),
        new WizardStep(6, "Views and Launch")
    };

    [Parameter]
    public int CurrentStep { get; set; } = 2;

    [Parameter]
    public int TotalSteps { get; set; } = 6;

    // Available project approaches.
    protected List<ApproachOption> Approaches { get; } = new()
    {
        new("SIMPLE_TASKING", "Simple Tasking", "Organize independent tasks and bugs, with optional Epics and Stories.", "icon-list", false, "Available"),
        new("AGILE_PLANNING", "Agile Planning", "Sprint-based planning will be available in a future release.", "icon-calendar", true, "Coming later")
    };

    [Parameter] public bool ReadOnly { get; set; }

    // Selected approach supplied by the parent wizard.
    [Parameter]
    public string? SelectedApproachId { get; set; } = "SIMPLE_TASKING";

    [Parameter]
    public EventCallback<string?> SelectedApproachIdChanged { get; set; }

    // Navigation and draft callbacks.
    [Parameter]
    public EventCallback OnBack { get; set; }

    [Parameter]
    public EventCallback OnContinue { get; set; }

    [Parameter]
    public EventCallback OnSaveDraft { get; set; }

    // Local selection state.
    private string? _selectedApproachId;

    protected override void OnParametersSet()
    {
        _selectedApproachId = SelectedApproachId;
    }

    protected bool IsSelected(ApproachOption option)
    {
        return option.Id == _selectedApproachId;
    }

    protected async Task SelectApproachAsync(ApproachOption option)
    {
        if (option.Disabled || ReadOnly)
        {
            return;
        }

        _selectedApproachId = option.Id;

        await SelectedApproachIdChanged.InvokeAsync(
            _selectedApproachId);
    }

    protected async Task HandleContinue()
    {
        if (!string.IsNullOrWhiteSpace(_selectedApproachId))
        {
            await OnContinue.InvokeAsync();
        }
    }

    protected async Task HandleBack()
    {
        await OnBack.InvokeAsync();
    }

    protected async Task HandleSaveDraft()
    {
        await OnSaveDraft.InvokeAsync();
    }

    protected record WizardStep(
        int Number,
        string Label);

    protected record ApproachOption(
        string Id,
        string Title,
        string Description,
        string IconSvgPath,
        bool Disabled,
        string? Badge);
}
