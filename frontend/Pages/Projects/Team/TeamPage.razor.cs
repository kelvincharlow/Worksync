using Worksync.Frontend.Models.Projects;
using Worksync.Frontend.Models.Projects.Api;

namespace Worksync.Frontend.Pages.Projects.Team;

public partial class TeamPage
{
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
    protected override Task OnParametersSetAsync(){Page=EligiblePage=0;Search="";Recent.Clear();return ReloadAsync();}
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
        var result=await Api.GetMembersPageAsync(ProjectId,Page,Size);
        if(!result.IsSuccess||result.Data is null){Error=result.ErrorMessage??"Unable to load members.";return;}
        Members=result.Data.Content;Total=result.Data.TotalElements;
    }
    private async Task LoadEligibleAsync()
    {
        var request=++EligibleRequestVersion;
        var projectId=ProjectId;
        EligibleLoading=true;EligibleError=null;
        try
        {
            var result=await Api.GetEligibleUsersAsync(projectId,EligiblePage,Size,Search);
            if(request!=EligibleRequestVersion||projectId!=ProjectId)return;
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
