using System.Net.Http.Json;
using System.Text.Json;
using System.Text.Json.Serialization;
using Microsoft.Extensions.Logging;
using Worksync.Frontend.Models.Projects.Api;

namespace Worksync.Frontend.Services.Projects;

/// <summary>P4 setup transport. ETags are opaque server values; writes are never automatically retried.</summary>
public sealed class ProjectSetupApiService(HttpClient http,ILogger<ProjectSetupApiService> logger,AuthState auth)
{
    private static readonly JsonSerializerOptions JsonOptions=new(JsonSerializerDefaults.Web){DefaultIgnoreCondition=JsonIgnoreCondition.WhenWritingNull};
    private static string Id(string value)=>Uri.EscapeDataString(value);
    public Task<SetupHttpResult<List<CreationAuthorization>>> Authorizations()=>Send<List<CreationAuthorization>>(HttpMethod.Get,"projects/creation-authorizations/me");
    public Task<SetupHttpResult<SetupAssignmentPage>> Assignments(int page=0)=>Send<SetupAssignmentPage>(HttpMethod.Get,$"projects/setup-assignments?page={page}&size=100");
    public Task<SetupHttpResult<CreationReceipt>> Receipt(string id)=>Send<CreationReceipt>(HttpMethod.Get,$"projects/{Id(id)}/creation-receipt");
    public Task<SetupHttpResult<CreationReceipt>> Create(PendingProjectRequest body,string key)=>Send<CreationReceipt>(HttpMethod.Post,"projects",body,key:key);
    public Task<SetupHttpResult<ProjectSetupResponse>> Get(string id)=>Send<ProjectSetupResponse>(HttpMethod.Get,$"projects/{Id(id)}/setup");
    public Task<SetupHttpResult<ProjectSetupResponse>> Change(string id,string operation,HttpMethod method,object? body,string etag)=>Send<ProjectSetupResponse>(method,$"projects/{Id(id)}/setup/{operation}",body,etag);
    public Task<SetupHttpResult<EligibleUserPageResponse>> Eligible(string id,int page=0)=>Send<EligibleUserPageResponse>(HttpMethod.Get,$"projects/{Id(id)}/setup/eligible-users?page={page}&size=100");
    public Task<SetupHttpResult<ProjectMemberApiResponse>> Member(string id,AddProjectMemberApiRequest body,string etag)=>Send<ProjectMemberApiResponse>(HttpMethod.Post,$"projects/{Id(id)}/setup/members",body,etag);
    public Task<SetupHttpResult<List<CreationAuthorization>>> History(string user)=>Send<List<CreationAuthorization>>(HttpMethod.Get,$"admin/users/{Id(user)}/project-creation-authorizations");
    public Task<SetupHttpResult<CreationAuthorization>> Issue(string user,object body,string key)=>Send<CreationAuthorization>(HttpMethod.Post,$"admin/users/{Id(user)}/project-creation-authorizations",body,key:key);
    public Task<SetupHttpResult<CreationAuthorization>> Revise(string id,object body,string etag)=>Send<CreationAuthorization>(HttpMethod.Patch,$"admin/project-creation-authorizations/{Id(id)}",body,etag);
    public Task<SetupHttpResult<ProjectSetupResponse>> Policy(string id,object body,string etag)=>Send<ProjectSetupResponse>(HttpMethod.Patch,$"admin/projects/{Id(id)}/setup-policy",body,etag);
    public Task<SetupHttpResult<JsonElement>> Owner(string id,string user,bool transfer,string reason)
        =>Send<JsonElement>(transfer?HttpMethod.Post:HttpMethod.Put,$"admin/projects/{Id(id)}/{(transfer?"ownership-transfer":"owner")}",new{newOwnerUserId=user,reason=reason.Trim()});
    public Task<SetupHttpResult<JsonElement>> ArchiveOverride(string id,string reasonCode,string justification,string? reference)
        =>Send<JsonElement>(HttpMethod.Post,$"admin/projects/{Id(id)}/archive-override",
            new{reasonCode,justification=justification.Trim(),reference=string.IsNullOrWhiteSpace(reference)?null:reference.Trim()});
    private async Task<SetupHttpResult<T>> Send<T>(HttpMethod method,string path,object? body=null,string? etag=null,string? key=null)
    {
        var accountId=auth.User?.Id;
        try
        {
            using var request=new HttpRequestMessage(method,path);
            if(body is not null)request.Content=JsonContent.Create(body,options:JsonOptions);
            if(etag is not null)request.Headers.TryAddWithoutValidation("If-Match",etag);
            if(key is not null)request.Headers.Add("Idempotency-Key",key);
            using var response=await http.SendAsync(request);
            if(accountId!=auth.User?.Id)return new(ApiResult<T>.Fail("The account changed. Reopen setup using your current account.",401),null);
            var result=await ApiResponseHelper.ReadResultAsync<T>(response,path,logger,ApiErrorContext.ProtectedResource);
            return new(result,response.Headers.ETag?.ToString(),response.Headers.Contains("Idempotency-Replayed"));
        }
        catch(Exception ex) when(ex is HttpRequestException or TaskCanceledException)
        {return new(ApiResult<T>.Fail("The outcome could not be confirmed. Retry creation with the same request, or reload setup before another change."),null);}
    }
}
