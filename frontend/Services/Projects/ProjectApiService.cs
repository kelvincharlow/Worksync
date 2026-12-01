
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

    // Create a project
public async Task<ApiResult<ProjectResponse>> CreateProjectAsync(
    CreateProjectApiRequest request)
{
    const string path = "projects";

    try
    {
        using var httpRequest = new HttpRequestMessage(
            HttpMethod.Post,
            path)
        {
            Content = JsonContent.Create(new
            {
                name = request.Name
            })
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

    // Get employees eligible to join a project

    // Get project details
    public async Task<ApiResult<ProjectResponse>> GetProjectAsync(
        string projectId)
    {
        var path =
            $"projects/{Uri.EscapeDataString(projectId)}";

        try
        {
            using var response = await _http.GetAsync(path);

            return await ApiResponseHelper.ReadResultAsync<ProjectResponse>(
                response,
                path,
                _logger,
                ApiErrorContext.ProtectedResource);
        }
        catch (HttpRequestException ex)
        {
            _logger.LogWarning(ex, "Network error loading project details");

            return ApiResult<ProjectResponse>.Fail(
                "Cannot reach the server. Check your connection and try again.");
        }
        catch (TaskCanceledException ex)
        {
            _logger.LogWarning(ex, "Timeout loading project details");

            return ApiResult<ProjectResponse>.Fail(
                "The request timed out. Please try again.");
        }
        catch (Exception ex)
        {
            _logger.LogError(ex, "Unexpected error loading project details");

            return ApiResult<ProjectResponse>.Fail(
                "An unexpected error occurred while loading the project.");
        }
    }

    
    public async Task<ApiResult<EligibleUserPageResponse>> GetEligibleUsersAsync(
        string projectId,
        int page = 0,
        int size = 100,
        string? search = null)
    {
        var path =
            $"projects/{Uri.EscapeDataString(projectId)}/eligible-users" +
            $"?page={page}&size={size}";

        if (!string.IsNullOrWhiteSpace(search))
        {
            path += $"&search={Uri.EscapeDataString(search.Trim())}";
        }

        try
        {
            using var response = await _http.GetAsync(path);

            return await ApiResponseHelper.ReadResultAsync<EligibleUserPageResponse>(
                response,
                path,
                _logger,
                ApiErrorContext.ProtectedResource);
        }
        catch (HttpRequestException ex)
        {
            _logger.LogWarning(ex, "Network error loading eligible project users");

            return ApiResult<EligibleUserPageResponse>.Fail(
                "Cannot reach the server. Check your connection and try again.");
        }
        catch (TaskCanceledException ex)
        {
            _logger.LogWarning(ex, "Timeout loading eligible project users");

            return ApiResult<EligibleUserPageResponse>.Fail(
                "The request timed out. Please try again.");
        }
        catch (Exception ex)
        {
            _logger.LogError(ex, "Unexpected error loading eligible project users");

            return ApiResult<EligibleUserPageResponse>.Fail(
                "An unexpected error occurred while loading employees.");
        }
    }

    // Add an employee to a project
    public async Task<ApiResult<ProjectMemberApiResponse>> AddProjectMemberAsync(
        string projectId,
        AddProjectMemberApiRequest request)
    {
        var path =
            $"projects/{Uri.EscapeDataString(projectId)}/members";

        try
        {
            using var httpRequest = new HttpRequestMessage(
                HttpMethod.Post,
                path)
            {
                Content = JsonContent.Create(request)
            };

            using var response = await _http.SendAsync(httpRequest);

            return await ApiResponseHelper.ReadResultAsync<ProjectMemberApiResponse>(
                response,
                path,
                _logger,
                ApiErrorContext.ProtectedResource);
        }
        catch (HttpRequestException ex)
        {
            _logger.LogWarning(ex, "Network error adding project member");

            return ApiResult<ProjectMemberApiResponse>.Fail(
                "Cannot reach the server. Check your connection and try again.");
        }
        catch (TaskCanceledException ex)
        {
            _logger.LogWarning(ex, "Timeout adding project member");

            return ApiResult<ProjectMemberApiResponse>.Fail(
                "The request timed out. Please try again.");
        }
        catch (Exception ex)
        {
            _logger.LogError(ex, "Unexpected error adding project member");

            return ApiResult<ProjectMemberApiResponse>.Fail(
                "An unexpected error occurred while adding the employee.");
        }
    }
    // GET /api/v1/projects/{projectId}/permissions/me
    public async Task<ApiResult<ProjectPermissionsApiResponse>> GetMyPermissionsAsync(string projectId)
    {
        var path = $"projects/{Uri.EscapeDataString(projectId)}/permissions/me";
        try
        {
            using var response = await _http.GetAsync(path);
            return await ApiResponseHelper.ReadResultAsync<ProjectPermissionsApiResponse>(
                response, path, _logger, ApiErrorContext.ProtectedResource);
        }
        catch (Exception ex)
        {
            _logger.LogError(ex, "Error loading permissions for project {ProjectId}", projectId);
            return ApiResult<ProjectPermissionsApiResponse>.Fail("Unable to load project permissions.");
        }
    }

    // GET /api/v1/projects/{projectId}/members
    public async Task<ApiResult<List<ProjectMemberApiResponse>>> GetProjectMembersAsync(string projectId)
    {
        var path = $"projects/{Uri.EscapeDataString(projectId)}/members";
        try
        {
            using var response = await _http.GetAsync(path);
            return await ApiResponseHelper.ReadResultAsync<List<ProjectMemberApiResponse>>(
                response, path, _logger, ApiErrorContext.ProtectedResource);
        }
        catch (Exception ex)
        {
            _logger.LogError(ex, "Error loading members for project {ProjectId}", projectId);
            return ApiResult<List<ProjectMemberApiResponse>>.Fail("Unable to load project members.");
        }
    }
}
