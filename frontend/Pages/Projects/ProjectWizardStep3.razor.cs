
using Microsoft.AspNetCore.Components;

namespace Worksync.Frontend.Components.Projects;

public partial class ProjectWizardStep3 : ComponentBase
{
    [Parameter]
    public int CurrentStep { get; set; } = 3;

    [Parameter]
    public int TotalSteps { get; set; } = 6;

    // The parent wizard supplies the selected tool IDs.
    [Parameter]
    public List<string> SelectedPlanningToolIds { get; set; } = new()
    {
        "TASK", "BUG"
    };

    // Tasks and bugs are always included.
    // The other planning tools are optional.
    protected List<PlanningToolOption> PlanningTools {get;set;}=new(){
        new("TASK","Tasks","Standalone tasks and one subtask level.",false,true),
        new("BUG","Bugs","Specialized reporting, fixing and independent verification.",false,true),
        new("EPIC","Epics","Optional high-level work grouping.",false,false),
        new("STORY","Stories","Optional user stories; an Epic is not required.",false,false)};

    // Synchronise the tools whenever the parent supplies updated selections.
    protected override void OnParametersSet()
    {
        foreach (var tool in PlanningTools)
        {
            tool.Enabled = tool.Locked ||
                SelectedPlanningToolIds.Contains(tool.Id);
        }
    }

    // Sends the selected planning tools to the parent wizard.
    [Parameter]
    public EventCallback<List<string>> OnPlanningToolsChanged { get; set; }

    protected async Task SetToolEnabledAsync(
        PlanningToolOption tool,
        ChangeEventArgs args)
    {
        if (tool.Locked)
        {
            return;
        }

        if (bool.TryParse(args.Value?.ToString(), out var enabled))
        {
            tool.Enabled = enabled;
            await NotifyPlanningToolsChangedAsync();
        }
    }

    private async Task NotifyPlanningToolsChangedAsync()
    {
        var selectedIds = PlanningTools
            .Where(tool => tool.Enabled)
            .Select(tool => tool.Id)
            .ToList();

        await OnPlanningToolsChanged.InvokeAsync(selectedIds);
    }

    // Represents an individual planning tool.
    protected class PlanningToolOption
    {
        public PlanningToolOption(
            string id,
            string title,
            string description,
            bool locked,
            bool enabled)
        {
            Id = id;
            Title = title;
            Description = description;
            Locked = locked;
            Enabled = enabled;
        }

        public string Id { get; }

        public string Title { get; }

        public string Description { get; }

        public bool Locked { get; }

        public bool Enabled { get; set; }
    }
}
