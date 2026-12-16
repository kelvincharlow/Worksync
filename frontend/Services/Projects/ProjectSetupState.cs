using System.Text.Json;
using Microsoft.JSInterop;
using Worksync.Frontend.Models.Projects;

namespace Worksync.Frontend.Services.Projects;

/// <summary>Account-bound recovery hints only. Server setup state authorizes and determines progress.</summary>
public sealed class ProjectSetupState(IJSRuntime js, AuthState auth, ProjectContextState context)
{
    private readonly SemaphoreSlim gate = new(1, 1);
    public ProjectSetupCheckpoint? Checkpoint { get; private set; }
    public string? AccountId => auth.User?.Id;
    public bool StorageUnavailable { get; private set; }
    private string? Key => auth.User is null ? null : "worksync.project.setup." + auth.User.Id;

    public PendingCreationHint? PendingCreation {get;private set;}
    private string? CreationKey => auth.User is null ? null : "worksync.pending-creation."+auth.User.Id;
    public async Task RestoreCreationAsync()
    {
        await auth.InitializeAsync();
        PendingCreation=null;
        if(CreationKey is not {} key)return;
        try
        {
            var json=await js.InvokeAsync<string?>("localStorage.getItem",key);
            var hint=json is null?null:JsonSerializer.Deserialize<PendingCreationHint>(json);
            if(hint?.AccountId==auth.User?.Id)PendingCreation=hint;
        }
        catch(Exception ex) when(ex is JSException or JsonException){StorageUnavailable=true;}
    }
    public async Task<bool> RememberCreationAsync(Worksync.Frontend.Models.Projects.Api.PendingProjectRequest request)
    {
        if(auth.User is null)return false;
        PendingCreation ??=new(auth.User.Id,Guid.NewGuid().ToString(),request);
        if(PendingCreation.AccountId!=auth.User.Id)return false;
        try {await js.InvokeVoidAsync("localStorage.setItem",CreationKey!,JsonSerializer.Serialize(PendingCreation));return true;}
        catch(JSException){StorageUnavailable=true;return false;}
    }
    public async Task ConfirmCreationAsync(string projectId)
    {
        if(PendingCreation is null || PendingCreation.AccountId!=auth.User?.Id)return;
        PendingCreation=PendingCreation with {ProjectId=projectId};
        try{await js.InvokeVoidAsync("localStorage.setItem",CreationKey!,JsonSerializer.Serialize(PendingCreation));}
        catch(JSException){StorageUnavailable=true;}
    }
    public async Task ClearCreationAsync()
    {
        if(CreationKey is {} key)try{await js.InvokeVoidAsync("localStorage.removeItem",key);}catch(JSException){StorageUnavailable=true;}
        PendingCreation=null;
    }

    public async Task InitializeAsync()
    {
        await auth.InitializeAsync();
        await gate.WaitAsync();
        try
        {
            var accountId = auth.User?.Id;
            if (Checkpoint?.AccountId == accountId) return;
            Checkpoint = null;
            context.SetSetupProject(null);
            if (Key is not { } key) return;
            var json = await js.InvokeAsync<string?>("sessionStorage.getItem", key);
            var saved = string.IsNullOrWhiteSpace(json) ? null : JsonSerializer.Deserialize<ProjectSetupCheckpoint>(json);
            if (saved is not null && accountId is not null && saved.AccountId == accountId && auth.User?.Id == accountId && Guid.TryParse(saved.ProjectId, out _))
            {
                Checkpoint = saved with { Step = saved.Version < 2 && saved.Step >= 5 ? 5 : Math.Clamp(saved.Step, 1, 6) };
                context.SetSetupProject(saved.ProjectId);
            }
        }
        catch (Exception ex) when (ex is JSException or JsonException)
        { StorageUnavailable = true; }
        finally { gate.Release(); }
    }

    public async Task SaveAsync(string projectId, int step, IEnumerable<ProjectWizardTeamMember> members, string? expectedAccountId = null, string? approachId = null,List<string>? types = null,List<string>? views = null)
    {
        await gate.WaitAsync();
        try
        {
            if (auth.User is null || expectedAccountId is not null && auth.User.Id != expectedAccountId) return;
            Checkpoint = new(auth.User.Id, projectId, Math.Clamp(step, 1, 6), members.ToList(), approachId, types, views, 2);
            context.SetSetupProject(projectId);
            try { await js.InvokeVoidAsync("sessionStorage.setItem", Key!, JsonSerializer.Serialize(Checkpoint)); }
            catch (JSException) { StorageUnavailable = true; }
        }
        finally { gate.Release(); }
    }

    public async Task CompleteAsync(string? expectedProjectId = null, string? expectedAccountId = null)
    {
        await gate.WaitAsync();
        try
        {
            if (expectedAccountId is not null && auth.User?.Id != expectedAccountId
                || expectedProjectId is not null && Checkpoint?.ProjectId != expectedProjectId) return;
            if (Key is { } key)
                try { await js.InvokeVoidAsync("sessionStorage.removeItem", key); }
                catch (JSException) { StorageUnavailable = true; }
            Checkpoint = null;
            context.SetSetupProject(null);
        }
        finally { gate.Release(); }
    }

    public async Task ClearDeniedSetupAsync(string projectId, string? expectedAccountId)
    {
        await gate.WaitAsync();
        try
        {
            if (expectedAccountId is null || auth.User?.Id != expectedAccountId) return;
            if (Checkpoint is { } checkpoint && checkpoint.ProjectId != projectId)
            {
                if (context.IsSetupProject(projectId)) context.SetSetupProject(null);
                return;
            }

            if (Key is { } key)
                try { await js.InvokeVoidAsync("sessionStorage.removeItem", key); }
                catch (JSException) { StorageUnavailable = true; }
            Checkpoint = null;
            if (context.IsSetupProject(projectId)) context.SetSetupProject(null);
        }
        finally { gate.Release(); }
    }
}

public sealed record ProjectSetupCheckpoint(string AccountId, string ProjectId, int Step, List<ProjectWizardTeamMember> Members, string? ApproachId = null,List<string>? Types = null,List<string>? Views = null, int Version = 1);

public sealed record PendingCreationHint(string AccountId,string IdempotencyKey,Worksync.Frontend.Models.Projects.Api.PendingProjectRequest Request,string? ProjectId=null);
