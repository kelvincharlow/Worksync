using System.Net.Http.Json;
using Microsoft.Extensions.Logging;
using Worksync.Frontend.Models.WorkItems.Api;

namespace Worksync.Frontend.Services.Projects;

public class WorkItemApiService
{
    private readonly HttpClient _http;
    private readonly ILogger<WorkItemApiService> _logger;

    public WorkItemApiService(HttpClient http, ILogger<WorkItemApiService> logger)
    {
        _http = http;
        _logger = logger;
    }

    public Task<ApiResult<TaskProgressResponse>> GetTaskProgressAsync(string projectId)
        => SendAsync<TaskProgressResponse>(HttpMethod.Get,
            $"projects/{Uri.EscapeDataString(projectId)}/task-progress");

    // 1. POST /api/v1/projects/{projectId}/work-items
    public Task<ApiResult<WorkItemResponse>> CreateWorkItemAsync(
        string projectId,
        CreateWorkItemRequest request)
        => SendJsonAsync<WorkItemResponse>(
            HttpMethod.Post,
            $"projects/{Uri.EscapeDataString(projectId)}/work-items",
            request);

    // 2. GET /api/v1/projects/{projectId}/work-items
    public Task<ApiResult<WorkItemPageResponse>> GetWorkItemsAsync(
        string projectId,
        WorkItemStatus? status = null,
        WorkItemType? type = null,
        WorkItemPriority? priority = null,
        Guid? assigneeId = null,
        int page = 0,
        int size = 20,
        string sort = "createdAt,desc",bool assignedToMe=false,bool unassigned=false,bool includeSubtasks=false)
    {
        if (priority.HasValue || assigneeId.HasValue)
            return Task.FromResult(ApiResult<WorkItemPageResponse>.Fail("The backend currently supports only status and type filters.", 400));
        var query = new List<string>
        {
            $"includeSubtasks={includeSubtasks.ToString().ToLowerInvariant()}",
            $"page={Math.Max(0, page)}",
            $"size={Math.Clamp(size, 1, 100)}",
            $"sort={Uri.EscapeDataString(string.IsNullOrWhiteSpace(sort) ? "createdAt,desc" : sort)}"
        };

        if (status.HasValue)
            query.Add($"status={Uri.EscapeDataString(status.Value.ToString())}");
        if (type.HasValue)
            query.Add($"type={Uri.EscapeDataString(type.Value.ToString())}");
        if (priority.HasValue)
            query.Add($"priority={Uri.EscapeDataString(priority.Value.ToString())}");
        if (assigneeId.HasValue)
            query.Add($"assigneeId={assigneeId.Value}");

        if(assignedToMe)query.Add("assignedToMe=true");if(unassigned)query.Add("unassigned=true");
        var path = $"projects/{Uri.EscapeDataString(projectId)}/work-items?{string.Join("&", query)}";
        return SendAsync<WorkItemPageResponse>(HttpMethod.Get, path);
    }

    // 3. GET /api/v1/projects/{projectId}/work-items/{workItemId}
    public Task<ApiResult<WorkItemResponse>> GetWorkItemAsync(string projectId, Guid workItemId)
        => SendAsync<WorkItemResponse>(
            HttpMethod.Get,
            $"projects/{Uri.EscapeDataString(projectId)}/work-items/{workItemId}");

    // 4. PATCH /api/v1/projects/{projectId}/work-items/{workItemId}
    public Task<ApiResult<WorkItemResponse>> UpdateWorkItemAsync(
        string projectId,
        Guid workItemId,
        UpdateWorkItemRequest request)
        => SendJsonAsync<WorkItemResponse>(
            HttpMethod.Patch,
            $"projects/{Uri.EscapeDataString(projectId)}/work-items/{workItemId}",
            request);

    public Task<ApiResult<WorkItemResponse>> UpdateParentAsync(string projectId, Guid workItemId, Guid? parentId)
        => SendJsonAsync<WorkItemResponse>(HttpMethod.Patch,
            $"projects/{Uri.EscapeDataString(projectId)}/work-items/{workItemId}/parent", new { parentId });

    // 5. PATCH /api/v1/projects/{projectId}/work-items/{workItemId}/assignee
    public Task<ApiResult<WorkItemResponse>> AssignWorkItemAsync(
        string projectId,
        Guid workItemId,
        AssignWorkItemRequest request)
        => SendJsonAsync<WorkItemResponse>(
            HttpMethod.Patch,
            $"projects/{Uri.EscapeDataString(projectId)}/work-items/{workItemId}/assignee",
            request);

    // 6. POST /api/v1/projects/{projectId}/work-items/{workItemId}/subtasks (implemented)
    public Task<ApiResult<WorkItemResponse>> CreateSubtaskAsync(
        string projectId,
        Guid workItemId,
        CreateSubtaskRequest request)
        => SendJsonAsync<WorkItemResponse>(
            HttpMethod.Post,
            $"projects/{Uri.EscapeDataString(projectId)}/work-items/{workItemId}/subtasks",
            request);

    // 7. POST /api/v1/projects/{projectId}/work-items/{workItemId}/links
    public Task<ApiResult<WorkItemLinkResponse>> CreateLinkAsync(
        string projectId,
        Guid workItemId,
        CreateWorkItemLinkRequest request)
        => SendJsonAsync<WorkItemLinkResponse>(
            HttpMethod.Post,
            $"projects/{Uri.EscapeDataString(projectId)}/work-items/{workItemId}/links",
            request);

    // 8. GET /api/v1/projects/{projectId}/work-items/{workItemId}/links
    public Task<ApiResult<List<WorkItemLinkResponse>>> GetLinksAsync(string projectId, Guid workItemId)
        => SendAsync<List<WorkItemLinkResponse>>(
            HttpMethod.Get,
            $"projects/{Uri.EscapeDataString(projectId)}/work-items/{workItemId}/links");

    // 9. DELETE /api/v1/projects/{projectId}/work-items/{workItemId}/links/{linkId}
    public Task<ApiResult> DeleteLinkAsync(string projectId, Guid workItemId, Guid linkId)
        => SendEmptyAsync(
            HttpMethod.Delete,
            $"projects/{Uri.EscapeDataString(projectId)}/work-items/{workItemId}/links/{linkId}");

    // 10. GET /api/v1/projects/{projectId}/work-summary (implemented internal aggregates)
    public Task<ApiResult<WorkItemSummaryResponse>> GetWorkSummaryAsync(string projectId)
        => SendAsync<WorkItemSummaryResponse>(
            HttpMethod.Get,
            $"projects/{Uri.EscapeDataString(projectId)}/work-summary");

    public Task<ApiResult<PersonalWorkSummary>> GetPersonalSummaryAsync(string projectId)
        => SendAsync<PersonalWorkSummary>(HttpMethod.Get,$"projects/{Uri.EscapeDataString(projectId)}/work-summary/me");
    // 11. GET /api/v1/projects/{projectId}/delivery-progress
    public Task<ApiResult<ClientWorkProgressSummary>> GetDeliveryProgressAsync(string projectId)
        => SendAsync<ClientWorkProgressSummary>(
            HttpMethod.Get,
            $"projects/{Uri.EscapeDataString(projectId)}/delivery-progress");

    private async Task<ApiResult<T>> SendAsync<T>(HttpMethod method, string path)
    {
        try
        {
            using var request = new HttpRequestMessage(method, path);
            using var response = await _http.SendAsync(request);
            return await ApiResponseHelper.ReadResultAsync<T>(response, path, _logger, ApiErrorContext.ProtectedResource);
        }
        catch (HttpRequestException ex)
        {
            _logger.LogWarning(ex, "Network error calling {Method} {Path}", method, path);
            return ApiResult<T>.Fail("Cannot reach the server. Check your connection and try again.");
        }
        catch (TaskCanceledException ex)
        {
            _logger.LogWarning(ex, "Timeout calling {Method} {Path}", method, path);
            return ApiResult<T>.Fail("The request timed out. Please try again.");
        }
        catch (Exception ex)
        {
            _logger.LogError(ex, "Unexpected error calling {Method} {Path}", method, path);
            return ApiResult<T>.Fail("An unexpected error occurred. Please try again.");
        }
    }

    private async Task<ApiResult<T>> SendJsonAsync<T>(HttpMethod method, string path, object payload)
    {
        try
        {
            using var request = new HttpRequestMessage(method, path)
            {
                Content = JsonContent.Create(payload)
            };
            using var response = await _http.SendAsync(request);
            return await ApiResponseHelper.ReadResultAsync<T>(response, path, _logger, ApiErrorContext.ProtectedResource);
        }
        catch (HttpRequestException ex)
        {
            _logger.LogWarning(ex, "Network error calling {Method} {Path}", method, path);
            return ApiResult<T>.Fail("Cannot reach the server. Check your connection and try again.");
        }
        catch (TaskCanceledException ex)
        {
            _logger.LogWarning(ex, "Timeout calling {Method} {Path}", method, path);
            return ApiResult<T>.Fail("The request timed out. Please try again.");
        }
        catch (Exception ex)
        {
            _logger.LogError(ex, "Unexpected error calling {Method} {Path}", method, path);
            return ApiResult<T>.Fail("An unexpected error occurred. Please try again.");
        }
    }

    private async Task<ApiResult> SendEmptyAsync(HttpMethod method, string path)
    {
        try
        {
            using var request = new HttpRequestMessage(method, path);
            using var response = await _http.SendAsync(request);
            return await ApiResponseHelper.ReadEmptyResultAsync(response, _logger, ApiErrorContext.ProtectedResource);
        }
        catch (HttpRequestException ex)
        {
            _logger.LogWarning(ex, "Network error calling {Method} {Path}", method, path);
            return ApiResult.Fail("Cannot reach the server. Check your connection and try again.");
        }
        catch (TaskCanceledException ex)
        {
            _logger.LogWarning(ex, "Timeout calling {Method} {Path}", method, path);
            return ApiResult.Fail("The request timed out. Please try again.");
        }
        catch (Exception ex)
        {
            _logger.LogError(ex, "Unexpected error calling {Method} {Path}", method, path);
            return ApiResult.Fail("An unexpected error occurred. Please try again.");
        }
    }
}