using Worksync.Frontend.Models.Projects;
using Worksync.Frontend.Models.Projects.Api;

namespace Worksync.Frontend.Pages.Projects.Configuration;

public partial class ProjectConfigurationPage
{
    private ProjectConfigurationApiResponse? Configuration;
    private ProjectConfigurationInput Input = new();
    private string? SaveError;
    private int requestVersion;
    private bool IsDirty => Configuration is not null && (!Input.Types.Order().SequenceEqual(Configuration.EnabledWorkTypes.Order()) || !Input.Views.Order().SequenceEqual(Configuration.EnabledViews.Order()));
    private void DiscardChanges() { if (Saving || Configuration is null) return; Input = ProjectConfigurationInput.From(Configuration); SaveError = Notice = null; }
    private bool CanEdit => Loader.IsManager && CanWrite(ProjectAction.UPDATE_PROJECT_CONFIGURATION);

    protected override Task OnParametersSetAsync() => ReloadAsync();

    private void ToggleOption(List<string> values,string option,Microsoft.AspNetCore.Components.ChangeEventArgs args)
    {
        if(!CanEdit||Saving)return;
        if(args.Value is true){if(!values.Contains(option))values.Add(option);}
        else values.Remove(option);
        SelectionChanged();
    }
    private void SelectionChanged() { Notice = null; SaveError = null; }

    private async Task ReloadAsync()
    {
        var version = ++requestVersion;
        var projectId = ProjectId;
        Loading = true;
        Configuration = null;
        Notice = SaveError = Error = null;
        try
        {
            if (!await OpenAsync(ProjectAction.VIEW_PROJECT_CONFIGURATION) || version != requestVersion) return;
            var result = await Api.GetConfigurationAsync(projectId);
            if (version != requestVersion || projectId != ProjectId) return;
            if (!result.IsSuccess || result.Data is null) { Error = result.ErrorMessage ?? "Unable to load configuration."; return; }
            if (Context.ActiveProject?.Methodology != "SIMPLE_TASKING")
            {
                Error = "This project does not report the supported V2 methodology. Check the backend version before editing configuration.";
                return;
            }
            Input = ProjectConfigurationInput.From(result.Data);
            if (Input.ValidationError is { } error) { Error = error; return; }
            Configuration = result.Data;
        }
        catch (Exception) { if (version == requestVersion) Error = "Configuration could not be loaded. Retry without changing your project."; }
        finally { if (version == requestVersion) Loading = false; }
    }

    private async Task SaveAsync()
    {
        if (Saving || Loading || !CanEdit || Configuration is null) return;
        if (Input.ValidationError is { } error) { SaveError = error; return; }
        var version = requestVersion;
        var projectId = ProjectId;
        Saving = true;
        Notice = SaveError = null;
        // Snapshot the explicit selections; TASK and BUG have already been validated and cannot be toggled.
        var types = Input.Types.ToArray();
        var views = Input.Views.ToArray();
        try
        {
            if (!await RecheckWriteAsync(ProjectAction.UPDATE_PROJECT_CONFIGURATION) || version != requestVersion) return;
            var result = await Api.UpdateConfigurationAsync(projectId, views, types);
            if (version != requestVersion || projectId != ProjectId) return;
            if (!result.IsSuccess || result.Data is null)
            {
                if (result.StatusCode is 401 or 403 or 404)
                {
                    Configuration = null;
                    Error = result.ErrorMessage ?? "Configuration access is no longer available. Reload to recheck your membership.";
                }
                else SaveError = result.ErrorMessage ?? "Unable to save configuration. Your selections are retained; retry saving.";
                return;
            }
            Configuration = result.Data;
            Input = ProjectConfigurationInput.From(result.Data);
            if (Input.ValidationError is { } invalid) { Error = invalid; Configuration = null; return; }
            var refreshed = await Loader.LoadAsync(projectId, forceRefresh: true);
            if (version != requestVersion || projectId != ProjectId) return;
            if (!refreshed.IsSuccess || !CanRead(ProjectAction.VIEW_PROJECT_CONFIGURATION)) { Error = "Configuration was saved, but current permissions could not be refreshed. Retry loading configuration."; return; }
            Notice = "Project configuration saved.";
        }
        catch (Exception) { if (version == requestVersion) SaveError = "The save could not be confirmed. Reload configuration to check the saved values before retrying."; }
        finally { Saving = false; }
    }
}
