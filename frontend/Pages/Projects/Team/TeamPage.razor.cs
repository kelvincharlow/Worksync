using Worksync.Frontend.Models.Projects;
using Worksync.Frontend.Models.Projects.Api;

namespace Worksync.Frontend.Pages.Projects.Team;

public partial class TeamPage : IDisposable
{
    [Microsoft.AspNetCore.Components.Inject] private Worksync.Frontend.Services.AuthState ActorState {get;set;}=default!;
    private ProjectMemberApiResponse? Editing;
    private string EditRole="MEMBER",EditResponsibility="DEVELOPER";
    private string? EditError;
    private bool Removing,Confirmed,Disposed;
    private Guid? Actor;
    private int Generation;
    protected override void OnInitialized(){Actor=Loader.CurrentUserId;ActorState.OnChange+=AccountChanged;}
    private void AccountChanged(){if(Actor==Loader.CurrentUserId&&ActorState.IsActiveUser)return;Actor=Loader.CurrentUserId;Generation++;Members.Clear();Eligible.Clear();CancelEdit();Error="Your account changed. Reopen this project.";_=InvokeAsync(StateHasChanged);}
    public void Dispose(){Disposed=true;Generation++;ActorState.OnChange-=AccountChanged;}
    private bool CanEdit(ProjectMemberApiResponse member)=>!member.IsOwner&&CanWrite(member.Role=="MANAGER"?ProjectAction.UPDATE_PROJECT_MANAGER:ProjectAction.UPDATE_PROJECT_MEMBER);
    private bool CanRemove(ProjectMemberApiResponse member)=>!member.IsOwner&&CanWrite(member.Role=="MANAGER"?ProjectAction.REMOVE_PROJECT_MANAGER:ProjectAction.REMOVE_PROJECT_MEMBER);
    private void BeginEdit(ProjectMemberApiResponse member,bool remove){Editing=member;Removing=remove;Confirmed=false;EditError=null;EditRole=member.Role;EditResponsibility=member.Responsibility??"DEVELOPER";Notice=null;}
    private void EditorVisibilityChanged(bool visible){if(!visible&&!Saving)CancelEdit();}
    private static string AvatarStyle(string id)
    {
        string[] colors=["#6554f4","#009e91","#d97600","#df2677","#098cbe","#7c36ec"];
        uint hash=2166136261;foreach(var ch in id)hash=unchecked((hash^ch)*16777619);
        return "--member-color:"+colors[hash%(uint)colors.Length];
    }
    private void CancelEdit(){Editing=null;EditError=null;Confirmed=false;}
    private async Task SaveMembershipAsync()
    {
        if(Saving||Editing is null||Removing&&!Confirmed)return;
        var member=Editing;var project=ProjectId;var actor=Loader.CurrentUserId;var generation=Generation;
        bool Current()=>!Disposed&&generation==Generation&&project==ProjectId&&actor==Loader.CurrentUserId;
        Saving=true;EditError=null;
        try
        {
            var manager=member.Role=="MANAGER"||!Removing&&EditRole=="MANAGER";
            var action=Removing?(manager?ProjectAction.REMOVE_PROJECT_MANAGER:ProjectAction.REMOVE_PROJECT_MEMBER):(manager?ProjectAction.UPDATE_PROJECT_MANAGER:ProjectAction.UPDATE_PROJECT_MEMBER);
            if(!await RecheckWriteAsync(action)||!Current())return;
            if(Removing){var result=await Api.RemoveMemberAsync(project,member.UserId.ToString());if(!Current())return;if(!result.IsSuccess){EditError=result.ErrorMessage;return;}}
            else{var result=await Api.UpdateMemberRoleAsync(project,member.UserId.ToString(),EditRole,EditRole=="MEMBER"?EditResponsibility:null);if(!Current())return;if(!result.IsSuccess){EditError=result.ErrorMessage;return;}}
            Notice=Removing?"Participant removed from this project.":"Project role updated.";CancelEdit();
            await ReloadAsync();
        }
        finally{if(Current())Saving=false;}
    }
    private static string Initials(string name)=>string.Concat(name.Split(' ',StringSplitOptions.RemoveEmptyEntries).Take(2).Select(part=>part[0])).ToUpperInvariant();
    private static string TeamLabel(string? value)=>value switch {"QA_TESTER"=>"QA Tester","TECHNICAL_LEAD"=>"Technical Lead",null or ""=>"—",_=>System.Globalization.CultureInfo.InvariantCulture.TextInfo.ToTitleCase(value.Replace("_"," ").ToLowerInvariant())};
    private List<ProjectMemberApiResponse> Members=new();
    private List<ApprovedEmployeeOption> Eligible=new();
    private List<ProjectWizardTeamMember> Recent=new();
    private const int Size=20;
    private int Page,EligiblePage,EligibleRevision,EligibleRequestVersion;
    private bool EligibleLoading;
    private long Total,EligibleTotal;
    private string Search="";
    private string? EligibleError;
    protected override Task OnParametersSetAsync(){Generation++;CancelEdit();Page=EligiblePage=0;Search="";Recent.Clear();return ReloadAsync();}
    private async Task ReloadAsync()
    {
        Loading=true;Error=null;
        try
        {
            if(!await OpenAsync(ProjectAction.VIEW_PROJECT_TEAM))return;
            await LoadMembersAsync();
            if(CanWrite(ProjectAction.SELECT_ELIGIBLE_USERS))await LoadEligibleAsync();
        }
        finally{Loading=false;}
    }
    private async Task LoadMembersAsync()
    {
        var project=ProjectId;var actor=Loader.CurrentUserId;var generation=Generation;
        var result=await Api.GetMembersPageAsync(project,Page,Size);
        if(Disposed||project!=ProjectId||actor!=Loader.CurrentUserId||generation!=Generation)return;
        if(result.IsSuccess&&result.Data is not null&&Page>0&&result.Data.Content.Count==0){Page--;await LoadMembersAsync();return;}
        if(!result.IsSuccess||result.Data is null){Error=result.ErrorMessage??"Unable to load members.";return;}
        Members=result.Data.Content;Total=result.Data.TotalElements;
    }
    private async Task LoadEligibleAsync()
    {
        var request=++EligibleRequestVersion;
        var projectId=ProjectId;
        var actor=Loader.CurrentUserId;var generation=Generation;
        EligibleLoading=true;EligibleError=null;
        try
        {
            var result=await Api.GetEligibleUsersAsync(projectId,EligiblePage,Size,Search);
            if(Disposed||generation!=Generation||actor!=Loader.CurrentUserId||request!=EligibleRequestVersion||projectId!=ProjectId)return;
            if(!result.IsSuccess||result.Data is null){Eligible.Clear();EligibleError=result.ErrorMessage??"Unable to load eligible users.";return;}
            Eligible=result.Data.Content.Select(u=>new ApprovedEmployeeOption{EmployeeId=u.Id,Name=u.DisplayName}).ToList();
            EligibleTotal=result.Data.TotalElements;
            // Recreate the chooser after its option set changes; do not retain a stale selection.
            EligibleRevision++;
        }
        finally{if(request==EligibleRequestVersion)EligibleLoading=false;}
    }
    private async Task AddedAsync(List<ProjectWizardTeamMember> members)
    {
        Notice="Participant added.";Recent=new();EligiblePage=0;
        await LoadMembersAsync();await LoadEligibleAsync();
    }
    private async Task PreviousAsync(){if(Page>0)Page--;await LoadMembersAsync();}
    private async Task NextAsync(){if((long)(Page+1)*Size<Total)Page++;await LoadMembersAsync();}
    private async Task SearchAsync(){EligiblePage=0;await LoadEligibleAsync();}
    private async Task PreviousEligibleAsync(){if(EligiblePage>0)EligiblePage--;await LoadEligibleAsync();}
    private async Task NextEligibleAsync(){if((long)(EligiblePage+1)*Size<EligibleTotal)EligiblePage++;await LoadEligibleAsync();}
}
