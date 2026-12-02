using Microsoft.AspNetCore.Components;
using Worksync.Frontend.Models.Projects;
using Worksync.Frontend.Services.Projects;

namespace Worksync.Frontend.Pages.Projects;

public abstract class ProjectPageBase : ComponentBase
{
    [Parameter] public string ProjectId {get;set;}="";
    [Inject] protected ProjectApiService Api {get;set;}=default!;
    [Inject] protected ProjectWorkspaceContextLoader Loader {get;set;}=default!;
    [Inject] protected ProjectContextState Context {get;set;}=default!;
    protected bool Loading=true,Saving;
    protected string? Error,Notice;
    protected bool CanRead(ProjectAction action)=>Context.Can(action);
    protected bool CanWrite(ProjectAction action)=>Context.CanMutate(action);
    protected async Task<bool> OpenAsync(ProjectAction action,bool allowViewer=false)
    {
        Error=null;
        var requestedId=ProjectId;
        var load=await Loader.LoadAsync(requestedId,forceRefresh:true);
        if(requestedId!=ProjectId){Error="Project changed. Reload this page before continuing.";return false;}
        if(!load.IsSuccess){Error=load.ErrorMessage;return false;}
        if(!Context.Can(action)&&!(allowViewer&&Loader.IsViewer)) {Error="You do not have access to this project page.";return false;}
        return true;
    }
    protected async Task<bool> RecheckWriteAsync(ProjectAction action)
    {
        var requestedId=ProjectId;
        var load=await Loader.LoadAsync(requestedId,forceRefresh:true);
        if(requestedId!=ProjectId){Error="Project changed. Reload this page before continuing.";return false;}
        if(!load.IsSuccess){Error=load.ErrorMessage;return false;}
        if(!CanWrite(action)){Error="This action is not available with your current permissions or project status.";return false;}
        return true;
    }
}
