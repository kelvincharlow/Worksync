
using Microsoft.AspNetCore.Components;

namespace Worksync.Frontend.Components.Projects;

public partial class ProjectWizardStep5 : ComponentBase
{
    [Parameter]
    public int CurrentStep { get; set; } = 5;

    [Parameter]
    public int TotalSteps { get; set; } = 6;

    // The parent wizard owns the selected module IDs.
    [Parameter]
    public List<string> EnabledModuleIds { get; set; } = new();

    // The parent wizard owns the default project page.
    [Parameter]
    public string DefaultProjectPage { get; set; } = "Overview";

    [Parameter]
    public EventCallback<List<string>> OnModulesChanged { get; set; }

    [Parameter]
    public EventCallback<string> OnDefaultPageChanged { get; set; }

    protected List<WorkspaceModule> Modules { get; } = new()
    {
        new WorkspaceModule(
            "list-view",
            "List view",
            "A focused view for reviewing and updating tasks",
            "icon-list"),

        new WorkspaceModule(
            "board-view",
            "Board view",
            "Move tasks visually through workflow columns",
            "icon-board"),

        new WorkspaceModule(
            "reports",
            "Reports",
            "Track progress, workload and trends",
            "icon-chart"),

        new WorkspaceModule(
            "activity",
            "Activity",
            "Follow important project updates",
            "icon-clock"),
    };

    protected List<string> AlwaysAvailablePages { get; } = new()
    {
        "Overview"
    };

    protected List<string> DefaultPageOptions =>
        AlwaysAvailablePages
            .Concat(Modules
                .Where(module => module.Enabled)
                .Select(module => module.Title))
            .ToList();

    protected override void OnParametersSet()
    {
        foreach (var module in Modules)
        {
            module.Enabled = EnabledModuleIds.Contains(module.Id);
        }

        if (!DefaultPageOptions.Contains(DefaultProjectPage))
        {
            DefaultProjectPage = "Overview";
        }
    }

    protected async Task ToggleModuleAsync(WorkspaceModule module)
    {
        module.Enabled = !module.Enabled;

        await ValidateDefaultPageAsync();
        await NotifyModulesChangedAsync();
    }

    protected async Task SetModuleEnabledAsync(
        WorkspaceModule module,
        ChangeEventArgs args)
    {
        if (bool.TryParse(args.Value?.ToString(), out var enabled))
        {
            module.Enabled = enabled;

            await ValidateDefaultPageAsync();
            await NotifyModulesChangedAsync();
        }
    }

    protected async Task HandleDefaultPageChanged(ChangeEventArgs args)
    {
        DefaultProjectPage = args.Value?.ToString() ?? "Overview";

        await ValidateDefaultPageAsync();

        await OnDefaultPageChanged.InvokeAsync(DefaultProjectPage);
    }

    private async Task ValidateDefaultPageAsync()
    {
        if (!DefaultPageOptions.Contains(DefaultProjectPage))
        {
            DefaultProjectPage = "Overview";

            await OnDefaultPageChanged.InvokeAsync(DefaultProjectPage);
        }
    }

    private async Task NotifyModulesChangedAsync()
    {
        var selectedModuleIds = Modules
            .Where(module => module.Enabled)
            .Select(module => module.Id)
            .ToList();

        await OnModulesChanged.InvokeAsync(selectedModuleIds);
    }

    private async Task NotifyParentAsync()
    {
        await NotifyModulesChangedAsync();
        await OnDefaultPageChanged.InvokeAsync(DefaultProjectPage);
    }

    protected class WorkspaceModule
    {
        public WorkspaceModule(
            string id,
            string title,
            string description,
            string icon)
        {
            Id = id;
            Title = title;
            Description = description;
            Icon = icon;
        }

        public string Id { get; }

        public string Title { get; }

        public string Description { get; }

        public string Icon { get; }

        public bool Enabled { get; set; }
    }
}
