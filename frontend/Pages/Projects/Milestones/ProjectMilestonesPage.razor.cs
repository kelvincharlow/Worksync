using Worksync.Frontend.Models.Projects;
using Worksync.Frontend.Models.Projects.Api;
namespace Worksync.Frontend.Pages.Projects.Milestones;
public partial class ProjectMilestonesPage
{
    private List<MilestoneApiResponse> Items=new();
    private MilestoneInput Input=new();
    private string? EditingId;
    private MilestoneApiResponse? PendingAchievement;
    private async Task ConfirmAchievementAsync(MilestoneApiResponse item) { PendingAchievement = null; await AchieveAsync(item); }
    private int Page;
    private const int Size=20;
    private long Total;
    protected override Task OnParametersSetAsync(){Page=0;Items.Clear();Total=0;CancelEdit();return ReloadAsync();}
    private async Task ReloadAsync()
    {
        Loading=true;
        try
        {
            if(!await OpenAsync(ProjectAction.VIEW_PROJECT_MILESTONES,allowViewer:true))return;
            var result=await Api.GetMilestonesAsync(ProjectId,Page,Size);
            if(!result.IsSuccess||result.Data is null){Error=result.ErrorMessage??"Unable to load milestones.";return;}
            // Viewer schema is safe and currently empty; never publish internal model fields in its UI branch.
            Items=Loader.IsViewer?new():result.Data.Content;Total=Loader.IsViewer?0:result.Data.TotalElements;
            if(EditingId is not null && !Items.Any(m=>m.Id==EditingId&&m.Status=="PLANNED"))CancelEdit();
        }
        finally{Loading=false;}
    }
    private void BeginEdit(MilestoneApiResponse item){EditingId=item.Id;Input=new(){Title=item.Title,DueDate=item.DueDate};Error=null;}
    private void CancelEdit(){EditingId=null;PendingAchievement=null;Input=new();}
    private async Task SaveAsync()
    {
        if(Saving||!Input.DueDate.HasValue||string.IsNullOrWhiteSpace(Input.Title))return;Saving=true;Error=Notice=null;
        try
        {
            var action=EditingId is null?ProjectAction.CREATE_PROJECT_MILESTONE:ProjectAction.UPDATE_PROJECT_MILESTONE;
            if(!await RecheckWriteAsync(action))return;
            var result=EditingId is null?await Api.CreateMilestoneAsync(ProjectId,Input):await Api.UpdateMilestoneAsync(ProjectId,EditingId,new(){["title"]=Input.Title.Trim(),["dueDate"]=Input.DueDate});
            if(!result.IsSuccess||result.Data is null){Error=result.ErrorMessage??"Unable to save milestone.";return;}
            CancelEdit();await ReloadAsync();Notice="Milestone saved.";
        }
        finally{Saving=false;}
    }
    private async Task AchieveAsync(MilestoneApiResponse item)
    {
        if(Saving)return;Saving=true;Error=Notice=null;
        try
        {
            if(!await RecheckWriteAsync(ProjectAction.UPDATE_PROJECT_MILESTONE))return;
            var result=await Api.UpdateMilestoneAsync(ProjectId,item.Id,new(){["status"]="ACHIEVED"});
            if(!result.IsSuccess||result.Data is null){Error=result.ErrorMessage??"Unable to update milestone.";return;}
            CancelEdit();await ReloadAsync();Notice="Milestone achieved.";
        }
        finally{Saving=false;}
    }
    private async Task PreviousAsync(){if(Page>0)Page--;CancelEdit();await ReloadAsync();}
    private async Task NextAsync(){if((long)(Page+1)*Size<Total)Page++;CancelEdit();await ReloadAsync();}
}
