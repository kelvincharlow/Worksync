using Worksync.Frontend.Models.Projects;
using Worksync.Frontend.Models.Projects.Api;
namespace Worksync.Frontend.Pages.Projects.Configuration;
public partial class ProjectConfigurationPage
{
    private ProjectConfigurationApiResponse? Configuration;
    private List<string> Types=new(),Views=new();
    protected override Task OnParametersSetAsync()=>ReloadAsync();
    private async Task ReloadAsync()
    {
        Loading=true;
        try
        {
            if(!await OpenAsync(ProjectAction.VIEW_PROJECT_CONFIGURATION))return;
            var result=await Api.GetConfigurationAsync(ProjectId);
            if(!result.IsSuccess||result.Data is null){Error=result.ErrorMessage??"Unable to load configuration.";return;}
            Configuration=result.Data;Types=Configuration.EnabledWorkTypes.ToList();Views=Configuration.EnabledViews.ToList();
        }
        finally{Loading=false;}
    }
    private async Task ClearAsync()
    {
        if(Saving)return;Saving=true;
        try
        {
            if(!await RecheckWriteAsync(ProjectAction.UPDATE_PROJECT_CONFIGURATION))return;
            var result=await Api.UpdateConfigurationAsync(ProjectId,Views,Types);
            if(!result.IsSuccess||result.Data is null){Error=result.ErrorMessage??"Unable to clear configuration.";return;}
            Configuration=result.Data;Notice="Project configuration saved.";
            await Loader.LoadAsync(ProjectId,forceRefresh:true);
        }
        finally{Saving=false;}
    }
}
