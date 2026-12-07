using Microsoft.AspNetCore.Components;
using Worksync.Frontend.Models.Projects;
using TaskProgressControls = Worksync.Frontend.Models.WorkItems.TaskProgressControls;
using Worksync.Frontend.Models.WorkItems.Api;
using Worksync.Frontend.Services.Projects;
using Worksync.Frontend.Services;

namespace Worksync.Frontend.Pages.Projects.WorkItems;

public partial class MyAssignedTasksPage
{
    [Inject] private WorkItemApiService Work { get; set; } = default!;
    [Inject] private AuthState ActorState { get; set; } = default!;
    [Inject] private NavigationManager Navigation { get; set; } = default!;
    [SupplyParameterFromQuery(Name = "status")] public string? StatusQuery { get; set; }
    [SupplyParameterFromQuery(Name = "page")] public int? PageQuery { get; set; }

    private const int PageSize = 20;
    private static readonly (string Status, string Label)[] StatusOptions =
        [("ALL", "All tasks"), ("TODO", "To do"), ("IN_PROGRESS", "In progress"), ("IN_REVIEW", "In review"), ("DONE", "Done")];
    private List<WorkItemResponse> _items = [];
    private WorkItemStatus? _status;
    private int _page, _request;
    private long _total;
    private string? _loadedProject;
    private Guid? _moving, _actor;
    private bool _authorized, _refreshing, _disposed;
    private bool Busy => Loading || _refreshing || _moving.HasValue;
    private string SelectedStatus => _status?.ToString() ?? "ALL";
    private long PageCount => Math.Max(1, (_total + PageSize - 1) / PageSize);
    private bool Current(int request, string project, Guid? actor) => !_disposed && request == _request
        && ProjectId == project && actor == Loader.CurrentUserId;

    protected override void OnInitialized() { _actor = Loader.CurrentUserId; ActorState.OnChange += AccountChanged; }

    private void AccountChanged()
    {
        if (_actor == Loader.CurrentUserId && ActorState.IsActiveUser) return;
        _actor = Loader.CurrentUserId;
        _request++;
        _items.Clear();
        _total = 0;
        _authorized = Loading = _refreshing = false;
        Error = "Your account changed. Reopen your project to load your assigned tasks.";
        _ = InvokeAsync(StateHasChanged);
    }

    protected override Task OnParametersSetAsync() => LoadTasksAsync();

    private async Task LoadTasksAsync()
    {
        var request = ++_request;
        var project = ProjectId;
        var actor = Loader.CurrentUserId;
        Loading = !_authorized || _loadedProject != project;
        _refreshing = !Loading;
        Error = Notice = null;
        if (Loading) { _items.Clear(); _total = 0; _authorized = false; }
        try
        {
            _page = PageQuery ?? 0;
            if (_page < 0 || (long)_page * PageSize > int.MaxValue) { Error = "Unsupported page offset."; return; }
            _status = null;
            if (!string.IsNullOrEmpty(StatusQuery) && StatusQuery != "ALL")
            {
                if (!Enum.TryParse<WorkItemStatus>(StatusQuery, out var status)
                    || StatusQuery != status.ToString() || !WorkItemStatusGroups.OrdinaryStatuses.Contains(status))
                { Error = "Choose a valid task status."; return; }
                _status = status;
            }
            var load = await Loader.LoadAsync(project, forceRefresh: true);
            if (!Current(request, project, actor)) return;
            if (!load.IsSuccess) { Error = load.ErrorMessage ?? "Unable to open this project."; _authorized = false; return; }
            if (!actor.HasValue || !Context.Can(ProjectAction.VIEW_INTERNAL_WORK)
                || !(Loader.IsManagerOrLead || Loader.IsDeveloper))
            { Error = "My Assigned Tasks is not available for your current project role."; _authorized = false; return; }
            _authorized = true;
            var result = await Work.GetWorkItemsAsync(project, status: _status, type: WorkItemType.TASK,
                page: _page, size: PageSize, assignedToMe: true);
            if (!Current(request, project, actor)) return;
            if (!result.IsSuccess || result.Data is null) { Error = result.ErrorMessage ?? "Unable to load your assigned tasks."; return; }
            // Do not publish a mismatched response or fabricate totals by filtering its loaded page.
            if (!Guid.TryParse(project, out var projectId) || result.Data.TotalElements < 0
                || result.Data.Content.Any(item => item.ProjectId != projectId || item.Type != WorkItemType.TASK
                    || item.AssigneeId != actor || (_status.HasValue && item.Status != _status)))
            { Error = "The server returned an unexpected task selection. Refresh your tasks."; return; }
            _items = result.Data.Content;
            _total = result.Data.TotalElements;
            _loadedProject = project;
            if (_page > 0 && _items.Count == 0)
                await ChangePageAsync((int)Math.Min(_page - 1L, Math.Max(0, PageCount - 1)));
        }
        catch (Exception) { if (Current(request, project, actor)) Error = "We couldn’t load your tasks. Please try again."; }
        finally
        {
            if (request == _request && !_disposed)
            {
                Loading = _refreshing = false;
                if (Error is not null) _items.Clear();
            }
        }
    }

    private string QueueRoute(int page, string? status = null) =>
        $"/projects/{ProjectId}/my-work?status={status ?? SelectedStatus}&page={page}";
    private Task ChangePageAsync(int page) { Navigation.NavigateTo(QueueRoute(page)); return Task.CompletedTask; }
    private Task ChangeStatusAsync(string status)
    {
        if (_moving.HasValue || (status == SelectedStatus && Error is null)) return Task.CompletedTask;
        Navigation.NavigateTo(QueueRoute(0, status));
        return Task.CompletedTask;
    }
    private string DetailLink(WorkItemResponse item) => ProjectWorkNavigation.DetailLink(ProjectId, item.Id, QueueRoute(_page));
    private bool CanProgress(WorkItemResponse item) => TaskProgressControls.CanProgress(item,
        Loader.CurrentUserId, true, _authorized && CanWrite(ProjectAction.UPDATE_ASSIGNED_WORK));
    private static WorkItemStatus? Forward(WorkItemResponse item) => TaskProgressControls.Forward(item.Status);
    private static WorkItemStatus? Backward(WorkItemResponse item) => TaskProgressControls.Backward(item.Status);
    private static string StatusLabel(WorkItemStatus status) => status switch
    { WorkItemStatus.TODO => "To do", WorkItemStatus.IN_PROGRESS => "In progress", WorkItemStatus.IN_REVIEW => "In review", WorkItemStatus.DONE => "Done", _ => "Unavailable" };
    private static string ForwardLabel(WorkItemStatus status) => status switch
    { WorkItemStatus.TODO => "Start work", WorkItemStatus.IN_PROGRESS => "Submit for review", WorkItemStatus.IN_REVIEW => "Complete", _ => "" };
    private static string PriorityLabel(WorkItemPriority? priority) => priority switch
    { WorkItemPriority.LOW => "Low", WorkItemPriority.MEDIUM => "Medium", WorkItemPriority.HIGH => "High", WorkItemPriority.URGENT => "Urgent", _ => "Not set" };

    private async Task MoveAsync(WorkItemResponse item, WorkItemStatus status)
    {
        if (Busy || !CanProgress(item) || (Forward(item) != status && Backward(item) != status)) return;
        var project = ProjectId;
        var actor = Loader.CurrentUserId;
        var request = _request;
        _moving = item.Id;
        Error = Notice = null;
        try
        {
            var load = await Loader.LoadAsync(project, forceRefresh: true);
            if (!Current(request, project, actor)) return;
            if (!load.IsSuccess || !(Loader.IsManagerOrLead || Loader.IsDeveloper) || !CanProgress(item))
            { Error = "Your project permissions or status changed. Refresh your tasks before continuing."; _items.Clear(); return; }
            var result = await Work.UpdateWorkItemAsync(project, item.Id, new UpdateWorkItemRequest { Status = status });
            if (!Current(request, project, actor)) return;
            if (!result.IsSuccess) { Error = result.ErrorMessage ?? "The task could not be updated. Refresh and try again."; _items.Clear(); return; }
            if (result.Data is null || result.Data.Id != item.Id || !string.Equals(result.Data.ProjectId.ToString(), project, StringComparison.OrdinalIgnoreCase)
                || result.Data.AssigneeId != actor || result.Data.Type != WorkItemType.TASK || result.Data.Status != status)
            { Error = "We couldn’t confirm the task update. Refresh to check its current status."; _items.Clear(); return; }
            await LoadTasksAsync();
            if (!_disposed && ProjectId == project && actor == Loader.CurrentUserId && Error is null)
                Notice = $"Task moved to {StatusLabel(status).ToLowerInvariant()}.";
        }
        catch (Exception) { if (Current(request, project, actor)) { Error = "The task could not be updated. Refresh before trying again."; _items.Clear(); } }
        finally { _moving = null; }
    }

    public void Dispose() { _disposed = true; _request++; ActorState.OnChange -= AccountChanged; }
}
