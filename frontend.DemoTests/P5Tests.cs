using System.Net;
using System.Text.Json;
using Microsoft.Extensions.Logging.Abstractions;
using Worksync.Frontend.Models.Projects;
using Worksync.Frontend.Models.Projects.Api;
using Worksync.Frontend.Models.Shared;
using Worksync.Frontend.Services;
using Worksync.Frontend.Services.Projects;

static class P5Tests
{
    public static async Task Run(Action<bool,string> check)
    {
        using var wire=new SetupWire();using var http=new HttpClient(wire){BaseAddress=new("http://isolated/api/v1/")};
        var projects=new ProjectApiService(http,NullLogger<ProjectApiService>.Instance);
        var storage=new MemoryJs();var auth=new AuthState(storage);
        await auth.SetSessionAsync("synthetic","synthetic",900,new UserRecord{Id="actor",Status="ACTIVE"});
        var api=new ProjectSetupApiService(http,NullLogger<ProjectSetupApiService>.Instance,auth);
        using var context=new ProjectContextState(auth);var setup=new ProjectSetupState(storage,auth,context);
        var loader=new ProjectWorkspaceContextLoader(projects,context,auth);
        Wizard New(ProjectSetupState state)=>new(){Api=projects,SetupApiClient=api,Loader=loader,Nav=new TestNav(),SetupService=state,ProjectContext=context};
        var wizard=New(setup);await wizard.Initialize();wizard.BeginBasics();
        check(wizard.Step==1,"P5 available structured authorization opens Basics without legacy permission");
        wire.LoseCreationResponse=true;await wizard.Next();
        check(wizard.ProjectId is null&&setup.PendingCreation is not null,"P5 uncertain creation retains request and key");
        var firstKey=wire.Keys.Single();var firstBody=wire.CreationBodies.Single();
        var restored=new ProjectSetupState(storage,auth,context);var retry=New(restored);await retry.Initialize();retry.BeginBasics();await retry.Next();
        check(wire.CreationBodies.Count==2&&wire.Keys.All(k=>k==firstKey)&&wire.CreationBodies.All(b=>b==firstBody),"P5 reload retries identical payload and key");
        check(wire.Projects==1&&retry.ProjectId==SetupWire.Project&&retry.Step==2,"P5 replay recovers one pending project at methodology");
        using(var body=JsonDocument.Parse(firstBody))check(!body.RootElement.TryGetProperty("dueDate",out _)&&!body.RootElement.TryGetProperty("requirements",out _)&&!body.RootElement.TryGetProperty("methodology",out _)&&body.RootElement.TryGetProperty("creationAuthorizationId",out _),"P5 Step 1 excludes methodology and uses structured authorization");
        await retry.Next();check(retry.Step==3&&wire.State.MethodologyConfirmed,"P5 Step 2 persists explicit methodology confirmation");
        await retry.Next();check(retry.Step==4&&wire.State.ConfigurationConfirmed,"P5 Step 3 saves mandatory core configuration");
        check(wire.MutationMatch=="\"2\"","P5 sends returned opaque ETag on the next setup write");
        var crossDevice=New(new ProjectSetupState(new MemoryJs(),auth,context));crossDevice.ResumeProjectId=SetupWire.Project;await crossDevice.Initialize();
        check(crossDevice.Step==4&&crossDevice.MembersCount==1,"P5 another device reloads saved setup and team without checkpoint");
        await retry.Next();check(retry.Step==5,"P5 team progresses to saved Review");await retry.Next();check(retry.Step==6,"P5 Review retains six-step Views and Launch");
        await retry.Next();check(wire.State.Status=="ACTIVE"&&restored.Checkpoint is null,"P5 activation expires setup and clears hints");
        check(!context.HasActiveProject,"P5 non-member operator never enters private workspace");
        check(!wire.Paths.Any(p=>p.EndsWith("/configuration")&&!p.Contains("/setup/")),"P5 wizard never writes ordinary active-project configuration");
        // Limited Creation never requests setup details and never assumes ownership.
        wire.Reset();wire.Limited=true;var limitedState=new ProjectSetupState(new MemoryJs(),auth,context);var limited=New(limitedState);await limited.Initialize();limited.BeginBasics();await limited.Next();
        check(limited.ProjectId==SetupWire.Project&&wire.SetupReads==0,"P5 Limited Creation stops at safe receipt");
        check(!wire.State.Members.Any(m=>m.UserId=="actor"),"P5 creation does not fabricate creator membership");
        // Stale response pauses, not a blind retry with the new revision.
        wire.Reset();var stale=New(new ProjectSetupState(new MemoryJs(),auth,context));stale.ResumeProjectId=SetupWire.Project;await stale.Initialize();wire.Conflict=true;await stale.Next();
        check(stale.RecoveryDenied&&wire.Writes==1,"P5 stale revision blocks further changes pending reload");await stale.Next();check(wire.Writes==1,"P5 no automatic replay of stale mutation");
        wire.Conflict=false;wire.DenySetup=true;
        var deniedStorage=new MemoryJs();var deniedState=new ProjectSetupState(deniedStorage,auth,context);
        await deniedState.SaveAsync(SetupWire.Project,4,
            [new ProjectWizardTeamMember{EmployeeId="cached-member",Name="Cached member",Role=ProjectRole.MEMBER}],
            expectedAccountId:"actor",approachId:"SIMPLE_TASKING",types:["TASK","BUG"],views:["LIST"]);
        var denied=New(deniedState);denied.ResumeProjectId=SetupWire.Project;await denied.Initialize();
        check(denied.RecoveryDenied&&denied.MembersCount==0&&denied.SavedMembersCount==0
            &&context.SetupProjectId is null&&!deniedStorage.Data.ContainsKey("worksync.project.setup.actor"),
            "P5 denied recovery clears cached member data, server-state checkpoint and setup context");
        await auth.SetSessionAsync("different","different",900,new UserRecord{Id="other",Status="ACTIVE"});await restored.RestoreCreationAsync();check(restored.PendingCreation is null,"P5 creation recovery is account isolated");
        wire.Reset();var grant=await api.Issue("recipient",new{mode="ONE_TIME",extent="FULL_SETUP",expiresAt=DateTimeOffset.UtcNow.AddDays(1),reason="Test"},Guid.NewGuid().ToString());
        check(grant.ETag=="\"1\""&&wire.LastKey is not null,"P5 Admin issuance carries idempotency key and reads ETag");
        await api.Revise("grant",new{revoked=true,reason="Test"},grant.ETag!);check(wire.LastMatch==grant.ETag,"P5 authorization revocation uses revision precondition");
        await api.Change(SetupWire.Project,"cancellation",HttpMethod.Post,new{reason="Test"},"\"9\"");check(wire.LastMatch=="\"9\"","P5 cancellation sends explicit current revision");
        await api.Owner(SetupWire.Project,"manager",false,"Approved Administrator Owner appointment");check(wire.Paths.Last().Contains("/admin/projects/")&&wire.Paths.Last().EndsWith("/owner"),"P5 protected appointment uses Admin route");
        await api.Owner(SetupWire.Project,"manager",true,"Approved Administrator ownership transfer");check(wire.Paths.Last().Contains("/admin/projects/")&&wire.Paths.Last().EndsWith("/ownership-transfer"),"P5 transfer uses Admin route");
    }
}
sealed class SetupWire:HttpMessageHandler
{
    public const string Project="88888888-8888-4888-8888-888888888888";
    public ProjectSetupResponse State=new();public int Projects,SetupReads,Writes;public bool LoseCreationResponse,Limited,Conflict,DenySetup;
    public List<string> Keys=[],CreationBodies=[],Paths=[];public string? LastMatch,LastKey,MutationMatch;
    public SetupWire()=>Reset();
    public void Reset(){State=new(){ProjectId=Project,Status="PENDING_SETUP",SetupRevision=1,Name="Project",Methodology="SIMPLE_TASKING",EnabledWorkTypes=["TASK","BUG"],Members=[new("manager","Manager","MANAGER",null,false)],CompletedSteps=["BASICS"],AllowedActions=["UPDATE_BASICS","CONFIRM_METHODOLOGY","UPDATE_CONFIGURATION","ASSIGN_MEMBER","ACTIVATE"]};SetupReads=Writes=0;Limited=Conflict=DenySetup=false;}
    protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request,CancellationToken token)
    {
        var path=request.RequestUri!.AbsolutePath;Paths.Add(path);LastMatch=request.Headers.TryGetValues("If-Match",out var matches)?matches.Single():null;LastKey=request.Headers.TryGetValues("Idempotency-Key",out var keys)?keys.Single():null;
        HttpResponseMessage Ok(object data,HttpStatusCode status=HttpStatusCode.OK){var response=new HttpResponseMessage(status){Content=new StringContent(JsonSerializer.Serialize(data,new JsonSerializerOptions(JsonSerializerDefaults.Web)))};response.Headers.ETag=new($"\"{State.SetupRevision}\"");return response;}
        var grant=new CreationAuthorization("authorization","ONE_TIME",Limited?"LIMITED_CREATION":"FULL_SETUP","ACTIVE",DateTimeOffset.UtcNow.AddDays(1),1);
        if(path.EndsWith("creation-authorizations/me"))return Ok(new[]{grant});
        if(path.EndsWith("/projects")&&request.Method==HttpMethod.Post)
        {
            var body=await request.Content!.ReadAsStringAsync(token);CreationBodies.Add(body);Keys.Add(LastKey!);if(CreationBodies.Count==1)Projects++;
            if(LoseCreationResponse){LoseCreationResponse=false;throw new HttpRequestException("simulated lost response");}
            var receipt=new CreationReceipt("receipt",Project,"PENDING_SETUP",grant.Extent,"AWAITING_ADMIN",Limited?"AWAITING_ADMIN":"ASSIGNED_TO_CREATOR",1,Limited?"WAIT_FOR_OPERATOR":"CONTINUE_SETUP");return Ok(receipt,HttpStatusCode.Created);
        }
        if(path.EndsWith("/setup")){SetupReads++;return DenySetup?new(HttpStatusCode.NotFound){Content=new StringContent("{}")}:Ok(State);}
        if(path.Contains("/setup/"))
        {
            if(path.EndsWith("eligible-users"))return Ok(new{content=new[]{new{id="member",displayName="Member"}},totalElements=1});
            MutationMatch=LastMatch;Writes++;if(Conflict)return new(HttpStatusCode.PreconditionFailed){Content=new StringContent("{}")};
            State.SetupRevision++;
            if(path.EndsWith("methodology")){State.MethodologyConfirmed=true;State.CompletedSteps.Add("METHODOLOGY");}
            if(path.EndsWith("configuration")){State.ConfigurationConfirmed=true;State.CompletedSteps.Add("CONFIGURATION");}
            if(path.EndsWith("activation"))State.Status="ACTIVE";
            return Ok(State);
        }
        if(path.EndsWith("/projects"))return Ok(new{content=Array.Empty<object>(),totalElements=0});
        if(path.Contains("/admin/"))return Ok(grant);
        return new(HttpStatusCode.NotFound){Content=new StringContent("{}")};
    }
}
