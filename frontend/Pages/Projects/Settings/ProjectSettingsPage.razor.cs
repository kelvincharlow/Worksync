using Worksync.Frontend.Models.Projects;
using Worksync.Frontend.Models.Projects.Api;
namespace Worksync.Frontend.Pages.Projects.Settings;
public partial class ProjectSettingsPage
{
    private ProjectResponse? Project;
    private ProjectDetailsInput Edit=new();
    private List<ProjectMemberApiResponse> Managers=new();
    private List<ProjectMemberApiResponse> Team=new();
    private string? ManagerError;
    private string TargetOwner="";
    private bool ConfirmTransfer,ConfirmArchive;
    private string OwnerName=>Team.FirstOrDefault(m=>m.UserId==Project?.OwnerUserId)?.DisplayName??Project?.OwnerUserId??"";
    protected override Task OnParametersSetAsync(){Project=null;Notice=null;return ReloadAsync();}
    private async Task ReloadAsync()
    {
        Loading=true;
        try
        {
            if(!await OpenAsync(ProjectAction.VIEW_PROJECT))return;
            if(Context.ActivePermissions?.Role!=ProjectRole.MANAGER){Error="Project settings are available to the Owner and Managers only.";return;}
            var result=await Api.GetProjectAsync(ProjectId);
            if(!result.IsSuccess||result.Data is null){Error=result.ErrorMessage??"Unable to load project details.";return;}
            Project=result.Data;Edit=ProjectDetailsInput.From(Project);ConfirmTransfer=ConfirmArchive=false;TargetOwner="";
            await LoadManagersAsync();
        }
        finally{Loading=false;}
    }
    private async Task LoadManagersAsync()
    {
        ManagerError=null;var result=await Api.GetProjectMembersAsync(ProjectId);
        if(!result.IsSuccess||result.Data is null){ManagerError=result.ErrorMessage??"Unable to load Managers.";return;}
        Team=result.Data;Managers=Team.Where(m=>m.Role=="MANAGER"&&!m.IsOwner&&m.UserId!=Project?.OwnerUserId).ToList();
    }
    private async Task SaveAsync()
    {
        if(Saving||Project is null)return;
        Error=null;Notice=null;
        if(!Edit.DatesValid){Error="Start date must not be after the target completion date.";return;}
        var changes=Edit.ChangesFrom(Project);
        if(changes.Count==0){Error="No project details have changed.";return;}
        Saving=true;
        try
        {
            if(!await RecheckWriteAsync(ProjectAction.UPDATE_PROJECT_DETAILS))return;
            var result=await Api.UpdateProjectAsync(ProjectId,changes);
            if(!result.IsSuccess||result.Data is null){Error=result.ErrorMessage??"Unable to save project details.";return;}
            await ReloadAsync();await Loader.RefreshProjectsAsync();Notice="Project details saved.";
        }
        finally{Saving=false;}
    }
    private async Task TransferAsync()
    {
        if(Saving||!ConfirmTransfer||!Guid.TryParse(TargetOwner,out var target))return;Saving=true;Error=Notice=null;
        try
        {
            if(!await RecheckWriteAsync(ProjectAction.TRANSFER_PROJECT_OWNERSHIP))return;
            var result=await Api.TransferOwnershipAsync(ProjectId,target);
            if(!result.IsSuccess||result.Data is null){Error=result.ErrorMessage??"Ownership transfer failed.";return;}
            await ReloadAsync();await Loader.RefreshProjectsAsync();Notice="Ownership transferred. Both accounts remain Managers.";
        }
        finally{Saving=false;}
    }
    private async Task ArchiveAsync()
    {
        if(Saving||!ConfirmArchive)return;Saving=true;Error=Notice=null;
        try
        {
            if(!await RecheckWriteAsync(ProjectAction.ARCHIVE_PROJECT))return;
            var result=await Api.ArchiveProjectAsync(ProjectId);
            if(!result.IsSuccess||result.Data is null){Error=result.ErrorMessage??"Archive failed.";return;}
            await ReloadAsync();await Loader.RefreshProjectsAsync();Notice="Project archived.";
        }
        finally{Saving=false;}
    }
}
