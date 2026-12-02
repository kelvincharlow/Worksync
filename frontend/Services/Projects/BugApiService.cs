using System.Net.Http.Json;
using Microsoft.Extensions.Logging;
using Worksync.Frontend.Models.WorkItems.Api;

namespace Worksync.Frontend.Services.Projects;

public class BugApiService
{
    private readonly HttpClient _http;
    private readonly ILogger<BugApiService> _logger;

    public BugApiService(HttpClient http, ILogger<BugApiService> logger)
    {
        _http = http;
        _logger = logger;
    }

    // 12. POST /api/v1/projects/{projectId}/bugs
    public Task<ApiResult<BugResponse>> ReportBugAsync(string projectId, ReportBugRequest request)
        => SendJsonAsync<BugResponse>(
            HttpMethod.Post,
            $"projects/{Uri.EscapeDataString(projectId)}/bugs",
            request);

    // 13. GET /api/v1/projects/{projectId}/bugs
    public Task<ApiResult<BugPageResponse>> GetBugsAsync(
        string projectId,
        WorkItemStatus? status = null,
        int page = 0,
        int size = 20,
        string sort = "createdAt,desc",bool assignedToMe=false,bool reportedByMe=false,bool verificationAssignedToMe=false,bool triageQueue=false)
    {
        var query = new List<string>
        {
            $"page={Math.Max(0, page)}",
            $"size={Math.Clamp(size, 1, 100)}",
            $"sort={Uri.EscapeDataString(string.IsNullOrWhiteSpace(sort) ? "createdAt,desc" : sort)}"
        };

        if (status.HasValue)
            query.Add($"status={Uri.EscapeDataString(status.Value.ToString())}");

        if(assignedToMe)query.Add("assignedToMe=true");if(reportedByMe)query.Add("reportedByMe=true");
        if(verificationAssignedToMe)query.Add("verificationAssignedToMe=true");if(triageQueue)query.Add("triageQueue=true");
        var path = $"projects/{Uri.EscapeDataString(projectId)}/bugs?{string.Join("&", query)}";
        return SendAsync<BugPageResponse>(HttpMethod.Get, path);
    }

    // 14. GET /api/v1/projects/{projectId}/bugs/{bugId}
    public Task<ApiResult<BugResponse>> GetBugAsync(string projectId, Guid bugId)
        => SendAsync<BugResponse>(
            HttpMethod.Get,
            $"projects/{Uri.EscapeDataString(projectId)}/bugs/{bugId}");

    // 15. POST /api/v1/projects/{projectId}/bugs/{bugId}/triage
    public Task<ApiResult<BugResponse>> TriageBugAsync(string projectId, Guid bugId, TriageBugRequest request)
        => SendJsonAsync<BugResponse>(
            HttpMethod.Post,
            $"projects/{Uri.EscapeDataString(projectId)}/bugs/{bugId}/triage",
            request);

    // 16. PATCH /api/v1/projects/{projectId}/bugs/{bugId}/assignee
    public Task<ApiResult<BugResponse>> AssignFixerAsync(string projectId, Guid bugId, AssignWorkItemRequest request)
        => SendJsonAsync<BugResponse>(
            HttpMethod.Patch,
            $"projects/{Uri.EscapeDataString(projectId)}/bugs/{bugId}/assignee",
            request);

    // 17. PATCH /api/v1/projects/{projectId}/bugs/{bugId}/verifier
    public Task<ApiResult<BugResponse>> DesignateVerifierAsync(
        string projectId,
        Guid bugId,
        AssignBugVerifierRequest request)
        => SendJsonAsync<BugResponse>(
            HttpMethod.Patch,
            $"projects/{Uri.EscapeDataString(projectId)}/bugs/{bugId}/verifier",
            request);

    // 18. POST /api/v1/projects/{projectId}/bugs/{bugId}/start
    public Task<ApiResult<BugResponse>> StartBugWorkAsync(string projectId, Guid bugId)
        => SendAsync<BugResponse>(
            HttpMethod.Post,
            $"projects/{Uri.EscapeDataString(projectId)}/bugs/{bugId}/start");

    // 19. POST /api/v1/projects/{projectId}/bugs/{bugId}/submit-fix
    public Task<ApiResult<BugResponse>> SubmitBugFixAsync(string projectId, Guid bugId, SubmitBugFixRequest request)
        => SendJsonAsync<BugResponse>(
            HttpMethod.Post,
            $"projects/{Uri.EscapeDataString(projectId)}/bugs/{bugId}/submit-fix",
            request);

    // 20. POST /api/v1/projects/{projectId}/bugs/{bugId}/verification
    public Task<ApiResult<BugResponse>> VerifyBugAsync(string projectId, Guid bugId, VerifyBugRequest request)
        => SendJsonAsync<BugResponse>(
            HttpMethod.Post,
            $"projects/{Uri.EscapeDataString(projectId)}/bugs/{bugId}/verification",
            request);

    // 21. GET /api/v1/projects/{projectId}/bugs/{bugId}/verifications
    public Task<ApiResult<List<BugVerificationResponse>>> GetBugVerificationsAsync(string projectId, Guid bugId)
        => SendAsync<List<BugVerificationResponse>>(
            HttpMethod.Get,
            $"projects/{Uri.EscapeDataString(projectId)}/bugs/{bugId}/verifications");

    // 22. GET /api/v1/projects/{projectId}/bugs/{bugId}/history
    public Task<ApiResult<List<BugHistoryResponse>>> GetBugHistoryAsync(string projectId, Guid bugId)
        => SendAsync<List<BugHistoryResponse>>(
            HttpMethod.Get,
            $"projects/{Uri.EscapeDataString(projectId)}/bugs/{bugId}/history");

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
}