using System.Net.Http.Json;
using Microsoft.Extensions.Logging;
using Worksync.Frontend.Models.Projects.Api;
using Worksync.Frontend.Services;

namespace Worksync.Frontend.Services.Projects;

public class ProjectApiService
{
    private readonly HttpClient _http;
    private readonly ILogger<ProjectApiService> _logger;

    public ProjectApiService(
        HttpClient http,
        ILogger<ProjectApiService> logger)
    {
        _http = http;
        _logger = logger;
    }
    public async Task<ApiResult<ProjectResponse>> CreateProjectAsync(
    CreateProjectApiRequest request)
{
    const string path = "projects";

    try
    {
        using var httpRequest = new HttpRequestMessage(HttpMethod.Post, path)
        {
            Content = JsonContent.Create(request)
        };

        using var response = await _http.SendAsync(httpRequest);

        return await ApiResponseHelper.ReadResultAsync<ProjectResponse>(
            response,
            path,
            _logger,
            ApiErrorContext.ProtectedResource);
    }
    catch (HttpRequestException ex)
    {
        _logger.LogWarning(ex, "Network error creating project");

        return ApiResult<ProjectResponse>.Fail(
            "Cannot reach the server. Check your connection and try again.");
    }
    catch (TaskCanceledException ex)
    {
        _logger.LogWarning(ex, "Timeout creating project");

        return ApiResult<ProjectResponse>.Fail(
            "The request timed out. Please try again.");
    }
    catch (Exception ex)
    {
        _logger.LogError(ex, "Unexpected error creating project");

        return ApiResult<ProjectResponse>.Fail(
            "An unexpected error occurred. Please try again.");
    }
}
}
