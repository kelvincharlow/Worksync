
using System.Net.Http.Json;
using System.Text.Json;
using System.Text.Json.Serialization;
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

    public Task<ApiResult<List<CreationAuthorization>>> GetCreationAuthorizationsAsync()=>GetAsync<List<CreationAuthorization>>("projects/creation-authorizations/me");

    public Task<ApiResult<ProjectOverviewApiResponse>> GetOverviewAsync(string projectId)
        => GetAsync<ProjectOverviewApiResponse>($"projects/{Uri.EscapeDataString(projectId)}/overview");

    public Task<ApiResult<AdminProjectPageResponse>> GetAdminProjectsAsync(int page=0,int size=20,string? status=null)
        => GetAsync<AdminProjectPageResponse>($"admin/projects?page={page}&size={size}" + (string.IsNullOrEmpty(status)?"":"&status="+Uri.EscapeDataString(status)));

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
            Content = JsonContent.Create(request, options: new JsonSerializerOptions(JsonSerializerDefaults.Web) { DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull })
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

    // Spring returns a page, not a bare array. Read all pages for selectors.
    public async Task<ApiResult<List<ProjectMemberApiResponse>>> GetProjectMembersAsync(string projectId)
    {
        var members = new List<ProjectMemberApiResponse>();
        for (var page = 0; ; page++)
        {
            var result = await GetAsync<ProjectMemberPageApiResponse>(
                $"projects/{Uri.EscapeDataString(projectId)}/members?page={page}&size=100");
            if (!result.IsSuccess || result.Data is null)
                return ApiResult<List<ProjectMemberApiResponse>>.Fail(result.ErrorMessage ?? "Unable to load project members.", result.StatusCode);
            members.AddRange(result.Data.Content);
            if (members.Count >= result.Data.TotalElements || result.Data.Content.Count == 0) break;
        }
        return ApiResult<List<ProjectMemberApiResponse>>.Ok(members);
    }

    public async Task<ApiResult<List<ProjectSummaryResponse>>> GetMyProjectsAsync()
    {
        var projects = new List<ProjectSummaryResponse>();
        for (var page = 0; ; page++)
        {
            var result = await GetAsync<ProjectPageResponse>($"projects?page={page}&size=100");
            if (!result.IsSuccess || result.Data is null)
                return ApiResult<List<ProjectSummaryResponse>>.Fail(result.ErrorMessage ?? "Unable to load projects.", result.StatusCode);
            projects.AddRange(result.Data.Content);
            if (projects.Count >= result.Data.TotalElements || result.Data.Content.Count == 0) break;
        }
        return ApiResult<List<ProjectSummaryResponse>>.Ok(projects);
    }

    public Task<ApiResult<ProjectMemberPageApiResponse>> GetMembersPageAsync(string projectId,int page=0,int size=20)
        => GetAsync<ProjectMemberPageApiResponse>($"projects/{Uri.EscapeDataString(projectId)}/members?page={page}&size={size}");
    public Task<ApiResult<ProjectConfigurationApiResponse>> GetConfigurationAsync(string projectId)
        => GetAsync<ProjectConfigurationApiResponse>($"projects/{Uri.EscapeDataString(projectId)}/configuration");
    public Task<ApiResult<ProjectConfigurationApiResponse>> UpdateConfigurationAsync(string projectId,IEnumerable<string> views,IEnumerable<string> types)
        => SendAsync<ProjectConfigurationApiResponse>(HttpMethod.Patch,$"projects/{Uri.EscapeDataString(projectId)}/configuration",new {enabledViews=views,enabledWorkTypes=types});
    public Task<ApiResult<ProjectConfigurationApiResponse>> UpdateWorkTypesAsync(string projectId,IEnumerable<string> types)
        => SendAsync<ProjectConfigurationApiResponse>(HttpMethod.Patch,$"projects/{Uri.EscapeDataString(projectId)}/configuration",new {enabledWorkTypes=types});
    public Task<ApiResult<ProjectConfigurationApiResponse>> UpdateViewsAsync(string projectId,IEnumerable<string> views)
        => SendAsync<ProjectConfigurationApiResponse>(HttpMethod.Patch,$"projects/{Uri.EscapeDataString(projectId)}/configuration",new {enabledViews=views});
    public Task<ApiResult<ProjectPreferenceApiResponse>> GetPreferencesAsync(string projectId)
        => SendAsync<ProjectPreferenceApiResponse>(HttpMethod.Get,$"projects/{Uri.EscapeDataString(projectId)}/preferences/me");
    public Task<ApiResult<ProjectPreferenceApiResponse>> UpdatePreferencesAsync(string projectId,object patch)
        => SendAsync<ProjectPreferenceApiResponse>(HttpMethod.Patch,$"projects/{Uri.EscapeDataString(projectId)}/preferences/me",patch);
    public Task<ApiResult<ProjectConfigurationApiResponse>> ClearConfigurationAsync(string projectId)
        => SendAsync<ProjectConfigurationApiResponse>(HttpMethod.Patch,$"projects/{Uri.EscapeDataString(projectId)}/configuration",
            new {enabledViews=Array.Empty<string>(),enabledWorkTypes=Array.Empty<string>()});
    public Task<ApiResult<ProjectResponse>> UpdateProjectAsync(string projectId,Dictionary<string,object?> changes)
        => SendAsync<ProjectResponse>(HttpMethod.Patch,$"projects/{Uri.EscapeDataString(projectId)}",changes);
    public Task<ApiResult<ProjectResponse>> TransferOwnershipAsync(string projectId,Guid targetId)
        => SendAsync<ProjectResponse>(HttpMethod.Post,$"projects/{Uri.EscapeDataString(projectId)}/ownership-transfer",new{newOwnerUserId=targetId});
    public Task<ApiResult<ProjectResponse>> ArchiveProjectAsync(string projectId)
        => SendAsync<ProjectResponse>(HttpMethod.Patch,$"projects/{Uri.EscapeDataString(projectId)}/archive");
    public Task<ApiResult<MilestonePageApiResponse>> GetMilestonesAsync(string projectId,int page=0,int size=20)
        => GetAsync<MilestonePageApiResponse>($"projects/{Uri.EscapeDataString(projectId)}/milestones?page={page}&size={size}");
    public Task<ApiResult<MilestoneApiResponse>> CreateMilestoneAsync(string projectId,MilestoneInput input)
        => SendAsync<MilestoneApiResponse>(HttpMethod.Post,$"projects/{Uri.EscapeDataString(projectId)}/milestones",new{title=input.Title.Trim(),dueDate=input.DueDate});
    public Task<ApiResult<MilestoneApiResponse>> UpdateMilestoneAsync(string projectId,string milestoneId,Dictionary<string,object?> changes)
        => SendAsync<MilestoneApiResponse>(HttpMethod.Patch,$"projects/{Uri.EscapeDataString(projectId)}/milestones/{Uri.EscapeDataString(milestoneId)}",changes);

    public Task<ApiResult<ProjectMemberApiResponse>> UpdateMemberRoleAsync(string projectId,string userId,string role,string? responsibility)
        => SendAsync<ProjectMemberApiResponse>(HttpMethod.Patch,$"projects/{Uri.EscapeDataString(projectId)}/members/{Uri.EscapeDataString(userId)}",new{role,responsibility});
    public Task<ApiResult<object>> RemoveMemberAsync(string projectId,string userId)
        => SendAsync<object>(HttpMethod.Delete,$"projects/{Uri.EscapeDataString(projectId)}/members/{Uri.EscapeDataString(userId)}");

    private async Task<ApiResult<T>> SendAsync<T>(HttpMethod method,string path,object? payload=null)
    {
        try
        {
            using var request=new HttpRequestMessage(method,path);
            // Archive is strictly bodyless. Preserve explicit null dates in PATCH dictionaries.
            if(payload is not null)request.Content=JsonContent.Create(payload);
            using var response=await _http.SendAsync(request);
            return await ApiResponseHelper.ReadResultAsync<T>(response,path,_logger,ApiErrorContext.ProtectedResource);
        }
        catch(Exception ex) when(ex is HttpRequestException or TaskCanceledException)
        {return ApiResult<T>.Fail("Cannot reach the server. Please retry.");}
    }

    private async Task<ApiResult<T>> GetAsync<T>(string path)
    {
        try
        {
            using var response = await _http.GetAsync(path);
            return await ApiResponseHelper.ReadResultAsync<T>(response, path, _logger, ApiErrorContext.ProtectedResource);
        }
        catch (Exception ex) when (ex is HttpRequestException or TaskCanceledException)
        {
            return ApiResult<T>.Fail("Cannot reach the server. Please retry.");
        }
    }
}
