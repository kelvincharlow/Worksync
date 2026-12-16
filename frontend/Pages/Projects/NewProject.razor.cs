
using Microsoft.AspNetCore.Components;
using Worksync.Frontend.Models.Projects;
using Worksync.Frontend.Models.Projects.Api;
using Worksync.Frontend.Services.Projects;

namespace Worksync.Frontend.Pages.Projects;

public partial class NewProject : ComponentBase
{
    protected int CurrentStep { get; set; } = 1;
    protected int TotalSteps => 6;

    // Backend project state
    protected string? CreatedProjectId { get; set; }
    protected bool IsBusy { get; set; }
    protected string? ApiErrorMessage { get; set; }

    [Inject] protected ProjectContextState Context { get; set; } = default!;
    [Inject] protected ProjectSetupState Setup { get; set; } = default!;
    protected bool MayChooseAnotherAuthorization {get;set;}
    protected bool RecoveryFailed { get; set; }

    private string? setupAccountId;
    private bool EligibleUsersLoaded { get; set; }

    [Inject] protected ProjectWorkspaceContextLoader WorkspaceLoader { get; set; } = default!;

    [Inject]
    protected ProjectApiService ProjectApi { get; set; } = default!;

    [Inject]
    protected NavigationManager Navigation { get; set; } = default!;

    // Step 1: Project basics
    private string projectName = string.Empty;
    protected string ProjectName
    {
        get => projectName;
        set
        {
            projectName = value;
            if (NameError is not null) NameError = ValidateName(value);
        }
    }
    private static string? ValidateName(string value) => string.IsNullOrWhiteSpace(value)
        ? "Project name is required." : value.Trim().Length > 200
            ? "Project name cannot exceed 200 characters." : null;
    protected string ProjectGoal { get; set; } = string.Empty;
    protected string Requirements { get; set; } = string.Empty;
    protected string Scope { get; set; } = string.Empty;
    protected string Deliverables { get; set; } = string.Empty;
    protected string SuccessCriteria { get; set; } = string.Empty;
    protected DateOnly? StartDate { get; set; }
    protected DateOnly? TargetDate { get; set; }

    protected Task HandleStartDateChanged()
    {
        if (StartDate.HasValue &&
            TargetDate.HasValue &&
            TargetDate.Value < StartDate.Value)
        {
            TargetDate = null;
            DateError = null;
        }

        return Task.CompletedTask;
    }

    protected string? NameError { get; set; }
    protected string? GoalError { get; set; }
    protected string? DateError { get; set; }

    // Step 2: Persisted management methodology
    protected string? SelectedApproachId { get; set; } = "SIMPLE_TASKING";

    protected string SelectedApproachDisplay => SelectedApproachId == "SIMPLE_TASKING" ? "Simple Tasking" : "Unsupported methodology";

    // Step 3: Mandatory core and optional work types
    protected List<string> SelectedPlanningToolIds { get; set; } = new()
    {
        "TASK", "BUG"
    };

    protected List<string> SelectedPlanningToolNames =>
        SelectedPlanningToolIds.Select(id => id switch
        {
            "TASK" => "Tasks", "BUG" => "Bugs",
            "EPIC" => "Epics",
            "STORY" => "User stories",
            "milestones" => "Milestones",
            _ => id
        }).ToList();

    // Step 4: Team
    protected List<ApprovedEmployeeOption> ApprovedEmployees { get; set; } = new();
    protected List<ProjectWizardTeamMember> TeamMembers { get; set; } = new();

    // Step 6: Optional List/Board views
    protected List<string> EnabledModuleIds { get; set; } = new();

    protected List<string> SelectedWorkspaceToolNames =>
        EnabledModuleIds.Select(id => id switch
        {
            "list-view" => "List view",
            "board-view" => "Board view",
            "reports" => "Reports",
            "activity" => "Activity",
            _ => id
        }).ToList();

    protected string DefaultProjectPage { get; set; } = "Overview";

    [Inject] protected ProjectSetupApiService SetupApi {get;set;}=default!;
    [Parameter, SupplyParameterFromQuery(Name="projectId")] public string? ResumeProjectId {get;set;}
    protected List<CreationAuthorization> Authorizations {get;set;}=[];
    protected string AuthorizationId {get;set;}="";
    protected ProjectSetupResponse? ServerSetup {get;set;}
    protected CreationReceipt? Receipt {get;set;}
    protected string? SetupETag {get;set;}
    protected bool ReadOnlyReceipt => Receipt is not null && ServerSetup is null;
    protected bool CanOperate => ServerSetup?.Can("UPDATE_BASICS")==true;
    protected bool CreationLocked => Setup.PendingCreation is not null && CreatedProjectId is null;
    protected bool CanContinue => !RecoveryFailed && !ReadOnlyReceipt && (ServerSetup is null || CanOperate);

    protected override async Task OnInitializedAsync()
    {
        IsBusy=true;
        try
        {
            await Setup.InitializeAsync();
            setupAccountId=Setup.AccountId;
            await Setup.RestoreCreationAsync();
            if(!string.IsNullOrWhiteSpace(ResumeProjectId)) {CreatedProjectId=ResumeProjectId;await RecoverAsync();return;}
            if(Setup.PendingCreation is {} hint)
            {
                ApplyBasics(hint.Request);
                AuthorizationId=hint.Request.CreationAuthorizationId;
                if(hint.ProjectId is {} id){CreatedProjectId=id;await RecoverAsync();return;}
                ApiErrorMessage="An earlier creation request is saved. Continue to retry that exact request safely.";
                return;
            }
            if(Setup.Checkpoint is {} legacy)
            {
                CreatedProjectId=legacy.ProjectId;
                await RecoverAsync(); // Never reinterpret an old checkpoint as a new project.
                return;
            }
            var result=(await SetupApi.Authorizations()).Result;
            if(!result.IsSuccess || result.Data is null){RecoveryFailed=true;ApiErrorMessage=result.ErrorMessage;return;}
            Authorizations=result.Data;
            AuthorizationId=Authorizations.FirstOrDefault()?.Id??"";
            if(Authorizations.Count==0){RecoveryFailed=true;ApiErrorMessage="No available creation authorization. Ask an Administrator for Full Setup or Limited Creation access.";}
        }
        finally{IsBusy=false;}
    }
    private void ApplyBasics(PendingProjectRequest data)
    {
        ProjectName=data.Name;ProjectGoal=data.Description??"";Requirements=data.Requirements??"";Scope=data.Scope??"";
        Deliverables=data.Deliverables??"";SuccessCriteria=data.SuccessCriteria??"";StartDate=data.StartDate;TargetDate=data.DueDate;
    }
    private void ApplyServer(ProjectSetupResponse data,string? etag,bool resume=false)
    {
        ServerSetup=data;SetupETag=etag;
        ProjectName=data.Name;ProjectGoal=data.Description??"";Requirements=data.Requirements??"";Scope=data.Scope??"";
        Deliverables=data.Deliverables??"";SuccessCriteria=data.SuccessCriteria??"";StartDate=data.StartDate;TargetDate=data.DueDate;
        SelectedApproachId=data.Methodology;
        SelectedPlanningToolIds=data.EnabledWorkTypes.ToList();
        EnabledModuleIds=data.EnabledViews.Select(v=>v=="LIST"?"list-view":v=="BOARD"?"board-view":v).ToList();
        TeamMembers=data.Members.Select(m=>new ProjectWizardTeamMember {EmployeeId=m.UserId,Name=m.DisplayName,IsOwner=m.Owner,
            Role=Enum.Parse<ProjectRole>(m.Role),Responsibility=Enum.TryParse<ProjectResponsibility>(m.Responsibility,out var responsibility)?responsibility:null}).ToList();
        Context.SetSetupProject(data.Status=="PENDING_SETUP"?data.ProjectId:null);
        if(resume)CurrentStep=data.ResumeStep;
    }
    private void ClearLocalSetupDetails()
    {
        ServerSetup=null;SetupETag=null;TeamMembers=[];ApprovedEmployees=[];EligibleUsersLoaded=false;
        ProjectName=ProjectGoal=Requirements=Scope=Deliverables=SuccessCriteria="";
        StartDate=TargetDate=null;SelectedApproachId=null;SelectedPlanningToolIds=["TASK","BUG"];
        EnabledModuleIds=[];
    }
    private async Task RecoverAsync()
    {
        if(CreatedProjectId is null)return;
        ClearLocalSetupDetails();
        var response=await SetupApi.Get(CreatedProjectId);
        if(setupAccountId!=Setup.AccountId)
        {
            RecoveryFailed=true;ApiErrorMessage="The account changed. Reopen setup using your current account.";
            return;
        }
        if(response.Result.IsSuccess && response.Result.Data is {} data)
        {
            ApplyServer(data,response.ETag,true);
            if(data.Status!="PENDING_SETUP"){ApiErrorMessage=$"This project is {data.Status}. Setup is no longer writable.";RecoveryFailed=true;return;}
            if(CanOperate)await LoadEligibleUsersAsync();
            return;
        }
        if(response.Result.StatusCode is 403 or 404 or 409)
        {
            await Setup.ClearDeniedSetupAsync(CreatedProjectId,setupAccountId);
            if(Setup.PendingCreation?.ProjectId==CreatedProjectId)await Setup.ClearCreationAsync();
        }
        var receipt=(await SetupApi.Receipt(CreatedProjectId)).Result;
        if(setupAccountId!=Setup.AccountId)
        {
            RecoveryFailed=true;ApiErrorMessage="The account changed. Reopen setup using your current account.";
            return;
        }
        if(receipt.IsSuccess && receipt.Data is {} saved){Receipt=saved;ApiErrorMessage="Your creation receipt is saved. Setup requires a current operator assignment.";return;}
        RecoveryFailed=true;ApiErrorMessage=response.Result.ErrorMessage??"Setup access has ended or changed. Reload your assignments; the project has not been recreated.";
    }
    protected async Task StartAnotherAsync()
    {
        if(IsBusy || (CreatedProjectId is null && !MayChooseAnotherAuthorization))return;
        await Setup.CompleteAsync(expectedAccountId:setupAccountId);await Setup.ClearCreationAsync();
        CreatedProjectId=null;ResumeProjectId=null;ServerSetup=null;Receipt=null;SetupETag=null;TeamMembers=[];
        RecoveryFailed=false;MayChooseAnotherAuthorization=false;CurrentStep=1;
        await OnInitializedAsync();
    }
    protected async Task RetryRecoveryAsync(){RecoveryFailed=false;ApiErrorMessage=null;IsBusy=true;try{if(CreatedProjectId is not null)await RecoverAsync();else await OnInitializedAsync();}finally{IsBusy=false;}}
    private static string? Optional(string value)=>string.IsNullOrWhiteSpace(value)?null:value.Trim();
    private bool ValidateProjectBasics()
    {
        NameError=ValidateName(ProjectName);GoalError=null;
        DateError=StartDate.HasValue&&TargetDate.HasValue&&TargetDate<StartDate?"Target date cannot be earlier than the start date.":null;
        return NameError is null&&DateError is null;
    }
    private PendingProjectRequest Basics()=>new(){CreationAuthorizationId=AuthorizationId,Name=ProjectName.Trim(),Description=Optional(ProjectGoal),
        Requirements=Optional(Requirements),Scope=Optional(Scope),Deliverables=Optional(Deliverables),SuccessCriteria=Optional(SuccessCriteria),StartDate=StartDate,DueDate=TargetDate};
    private Task SaveSetupAsync()=>CreatedProjectId is null?Task.CompletedTask:Setup.SaveAsync(CreatedProjectId,CurrentStep,Array.Empty<ProjectWizardTeamMember>(),setupAccountId,SelectedApproachId,SelectedPlanningToolIds,EnabledModuleIds);
    private async Task<bool> ChangeAsync(string operation,HttpMethod method,object? body)
    {
        if(CreatedProjectId is null || SetupETag is null || !CanOperate){ApiErrorMessage="Reload the current setup before making changes.";return false;}
        var response=await SetupApi.Change(CreatedProjectId,operation,method,body,SetupETag);
        if(setupAccountId!=Setup.AccountId){RecoveryFailed=true;return false;}
        if(!response.Result.IsSuccess || response.Result.Data is null)
        {
            ApiErrorMessage=response.Result.StatusCode==412?"Setup changed in another session. Reload setup to review the current state; your changes were not applied.":response.Result.ErrorMessage;
            if(response.Result.StatusCode is 403 or 404 or 409 or 412 or 428 || response.Result.StatusCode is null)RecoveryFailed=true;
            return false;
        }
        ApplyServer(response.Result.Data,response.ETag);return true;
    }
    protected async Task HandleContinue()
    {
        if(IsBusy||!CanContinue)return;
        IsBusy=true;ApiErrorMessage=null;
        try
        {
            if(CurrentStep==1)
            {
                if(!ValidateProjectBasics())return;
                if(CreatedProjectId is null)
                {
                    if(Setup.PendingCreation is null && !await Setup.RememberCreationAsync(Basics())){ApiErrorMessage="Recovery storage is unavailable. Creation was not sent; enable local browser storage and retry.";return;}
                    var hint=Setup.PendingCreation!;
                    var response=await SetupApi.Create(hint.Request,hint.IdempotencyKey);
                    if(setupAccountId!=Setup.AccountId)return;
                    if(!response.Result.IsSuccess || response.Result.Data is null){
                        ApiErrorMessage=response.Result.ErrorMessage;
                        MayChooseAnotherAuthorization=response.Result.StatusCode is 400 or 403 or 404 || response.Result.ErrorCode=="CREATION_AUTHORIZATION_UNAVAILABLE";
                        return;
                    }
                    Receipt=response.Result.Data;CreatedProjectId=Receipt.ProjectId;
                    await Setup.ConfirmCreationAsync(CreatedProjectId);
                    if(Receipt.Mode=="LIMITED_CREATION")return;
                    await RecoverAsync();if(RecoveryFailed)return;
                }
                else
                {
                    var data=Basics();
                    if(!await ChangeAsync("basics",HttpMethod.Patch,new{data.Name,data.Description,data.Requirements,data.Scope,data.Deliverables,data.SuccessCriteria,data.StartDate,data.DueDate}))return;
                }
                CurrentStep=2;
            }
            else if(CurrentStep==2)
            {
                if(!await ChangeAsync("methodology",HttpMethod.Put,new{methodology=SelectedApproachId}))return;
                CurrentStep=3;
            }
            else if(CurrentStep==3)
            {
                if(!await ChangeAsync("configuration",HttpMethod.Put,new{workTypes=SelectedPlanningToolIds}))return;
                CurrentStep=4;EligibleUsersLoaded=false;await LoadEligibleUsersAsync();
            }
            else if(CurrentStep==4){await RecoverTeamAsync();if(RecoveryFailed)return;CurrentStep=5;}
            else if(CurrentStep==5)CurrentStep=6;
            else
            {
                var views=EnabledModuleIds.Select(v=>v=="list-view"?"LIST":v=="board-view"?"BOARD":v).ToArray();
                if(!await ChangeAsync("configuration",HttpMethod.Put,new{workTypes=SelectedPlanningToolIds,views}))return;
                if(ServerSetup?.Can("ACTIVATE")!=true){ApiErrorMessage="Setup is saved. An Administrator must appoint an eligible Owner before activation.";return;}
                if(!await ChangeAsync("activation",HttpMethod.Post,null))return;
                await Setup.CompleteAsync(CreatedProjectId,setupAccountId);await Setup.ClearCreationAsync();
                await WorkspaceLoader.RefreshProjectsAsync();
                var load=await WorkspaceLoader.LoadAsync(CreatedProjectId!,forceRefresh:true,activateCompletedSetup:true);
                // Setup authority is not permanent membership. Never assume the operator is Owner.
                var entry=load.IsSuccess?await WorkspaceLoader.EntryRouteAsync(CreatedProjectId!):null;
                Navigation.NavigateTo(entry?.IsSuccess==true && entry.Data is not null?entry.Data:"/projects?setupCompleted=true");
                return;
            }
            await SaveSetupAsync();
        }
        catch(Exception){ApiErrorMessage="The operation could not be confirmed. Reload setup before retrying a change; creation retries retain the same key.";RecoveryFailed=CreatedProjectId is not null;}
        finally{IsBusy=false;}
    }
    private async Task RecoverTeamAsync()
    {
        if(CreatedProjectId is null)return;
        var response=await SetupApi.Get(CreatedProjectId);
        if(!response.Result.IsSuccess || response.Result.Data is null){RecoveryFailed=true;ApiErrorMessage=response.Result.ErrorMessage;return;}
        ApplyServer(response.Result.Data,response.ETag);
        if(!CanOperate){RecoveryFailed=true;ApiErrorMessage="Your setup assignment has changed. Reload assignments.";}
    }
    private async Task LoadEligibleUsersAsync()
    {
        if(EligibleUsersLoaded||CreatedProjectId is null||!CanOperate)return;
        var available=new List<ApprovedEmployeeOption>();
        for(var page=0;;page++)
        {
            var response=(await SetupApi.Eligible(CreatedProjectId,page)).Result;
            if(!response.IsSuccess||response.Data is null){ApiErrorMessage=response.ErrorMessage;return;}
            available.AddRange(response.Data.Content.Select(u=>new ApprovedEmployeeOption{EmployeeId=u.Id,Name=u.DisplayName}));
            if(available.Count>=response.Data.TotalElements||response.Data.Content.Count==0)break;
        }
        ApprovedEmployees=available;EligibleUsersLoaded=true;
    }
    protected async Task HandleBack(){if(IsBusy)return;ApiErrorMessage=null;if(CurrentStep>1)CurrentStep--;await SaveSetupAsync();}
    protected async Task RetryEligibleUsersAsync(){EligibleUsersLoaded=false;await LoadEligibleUsersAsync();}
    protected Task HandleApproachChanged(string? id){SelectedApproachId=id;return Task.CompletedTask;}
    protected Task HandlePlanningToolsChanged(List<string> ids){SelectedPlanningToolIds=ids.ToList();return Task.CompletedTask;}
    protected async Task HandleTeamMembersChanged(List<ProjectWizardTeamMember> members){await RecoverTeamAsync();await SaveSetupAsync();}
    protected Task HandleModulesChanged(List<string> ids){EnabledModuleIds=ids.ToList();return Task.CompletedTask;}
    protected Task HandleDefaultPageChanged(string page){DefaultProjectPage=page;return Task.CompletedTask;}
    protected Task HandleCancel(){Navigation.NavigateTo("/projects");return Task.CompletedTask;}
    protected Task HandleSaveDraft(){Navigation.NavigateTo("/projects/setup");return Task.CompletedTask;}
}
