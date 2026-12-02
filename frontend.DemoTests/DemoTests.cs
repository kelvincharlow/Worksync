using System.Net;
using System.Text.Json;
using Microsoft.AspNetCore.Components;
using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.JSInterop;
using Worksync.Frontend.Services;
using Worksync.Frontend.Services.Projects;
using Worksync.Frontend.Models.Projects;
using Worksync.Frontend.Models.Projects.Api;
using Worksync.Frontend.Models.Shared;
using Worksync.Frontend.Pages.Projects;

var passed=0;
void Check(bool ok,string name){if(!ok)throw new Exception(name);passed++;Console.WriteLine("PASS "+name);}
var backend=File.ReadAllText(Path.Combine(Environment.GetEnvironmentVariable("WORKSYNC_BACKEND_ROOT")??"backend","src/main/java/com/eclectics/worksync/projects/entity/ProjectAction.java"));
var names=backend[(backend.IndexOf('{')+1)..backend.LastIndexOf('}')].Split(',',StringSplitOptions.TrimEntries|StringSplitOptions.RemoveEmptyEntries);
Check(names.Order().SequenceEqual(Enum.GetNames<ProjectAction>().Order()),"ProjectAction backend parity");
using var transport=new FakeHttp();using var http=new HttpClient(transport){BaseAddress=new("http://localhost/api/v1/")};
var api=new ProjectApiService(http,NullLogger<ProjectApiService>.Instance);
var create=await api.CreateProjectAsync(new(){Name="Project",Description="Complete brief",StartDate=new(2026,12,1)});
Check(create.IsSuccess&&create.Data!.Permissions.Actions.Contains(ProjectAction.VIEW_PROJECT),"Creation deserializes actual action names");
using(var payload=JsonDocument.Parse(transport.Bodies.Single()))Check(payload.RootElement.GetProperty("description").GetString()=="Complete brief"&&!payload.RootElement.TryGetProperty("ownerUserId",out _)&&!payload.RootElement.TryGetProperty("requirements",out _),"Full creation payload excludes owner manipulation");
Check((await api.GetProjectMembersAsync(FakeHttp.Id)).Data?.Count==1,"Paginated member response");
Check((await api.GetMyProjectsAsync()).Data?.Count==2,"Project selector reads all pages");
var storage=new MemoryJs();var auth=new AuthState(storage);await auth.SetSessionAsync("test-access","test-refresh",900,new UserRecord{Id="actor",Role="USER",Status="ACTIVE"});
using var context=new ProjectContextState(auth);var loader=new ProjectWorkspaceContextLoader(api,context,auth);var setup=new ProjectSetupState(storage,auth,context);
Check((await loader.LoadAsync(FakeHttp.Id)).IsSuccess&&!context.ActiveConfiguration!.ListViewEnabled&&!context.ActiveConfiguration.BoardViewEnabled,"Empty configuration does not enable views");
transport.FailPermissions=true;context.ClearActiveProject();Check(!(await loader.LoadAsync(FakeHttp.Id,true)).IsSuccess&&!context.HasActiveProject,"Permissions failure stays closed");transport.FailPermissions=false;
Check(!context.CanCreateProjects,"Membership without PROJECT_CREATE does not authorize creation");
await auth.SetSessionAsync("test-access","test-refresh",900,new UserRecord{Id="actor",Role="ADMIN",Status="ACTIVE",Permissions=new(){"PROJECT_CREATE"}});Check(context.CanCreateProjects,"Explicit ADMIN grant follows backend contract");
transport.Creates=0;var wizard=new Wizard{Api=api,Loader=loader,Nav=new TestNav(),SetupService=setup,ProjectContext=context};transport.FailEligible=true;await wizard.Next();Check(wizard.Step==4&&wizard.ProjectId==FakeHttp.Id&&transport.Creates==1,"Directory failure retains created project");transport.FailEligible=false;await wizard.Retry();Check(wizard.Available==1&&transport.Creates==1,"Directory retry never repeats creation");await wizard.Back();await wizard.Next();Check(transport.Creates==1,"Back/Forward never repeats creation");
foreach(var status in new[]{400,401,403,404,409}){transport.Failure=status;var error=await api.GetMyProjectsAsync();Check(!error.IsSuccess&&error.StatusCode==status,"HTTP "+status+" preserved");}transport.Failure=0;
transport.Creates=0;transport.InvalidCreation=true;wizard=new(){Api=api,Loader=loader,Nav=new TestNav(),SetupService=setup,ProjectContext=context};await wizard.Next();await wizard.Next();Check(transport.Creates==1,"Ambiguous success does not cause duplicate POST");
// New lifecycle/navigation regressions supplement, rather than replace, the original checks.
transport.InvalidCreation=false;
context.ClearActiveProject();await setup.SaveAsync(FakeHttp.Id,4,Array.Empty<ProjectWizardTeamMember>());
Check(!context.HasActiveProject && context.IsSetupProject(FakeHttp.Id), "Saved setup is not an active workspace");
Check(!(await loader.LoadAsync(FakeHttp.Id,true)).IsSuccess, "Generic loading cannot activate unfinished setup");
var restoredSetup=new ProjectSetupState(storage,auth,context);await restoredSetup.InitializeAsync();
Check(restoredSetup.Checkpoint?.ProjectId==FakeHttp.Id&&restoredSetup.Checkpoint.Step==4,"Refresh restores setup checkpoint");
Check((await loader.LoadAsync(FakeHttp.Id,true,true)).IsSuccess,"Explicit Step 6 activation loads real permissions");
await setup.CompleteAsync();Check(context.HasActiveProject&&!context.IsSetupProject(FakeHttp.Id),"Completion activates and removes checkpoint");
await setup.SaveAsync("22222222-2222-4222-8222-222222222222",5,Array.Empty<ProjectWizardTeamMember>());
Check(context.ActiveProject!.Id==FakeHttp.Id,"Setting up another project preserves previous workspace");
var previousActions=context.ActivePermissions!.AllowedActions;
context.SetActiveProject(new(){Id=FakeHttp.Id},new(){Role=ProjectRole.MEMBER,Responsibility=ProjectResponsibility.QA_TESTER,AllowedActions=new(){ProjectAction.VIEW_PROJECT,ProjectAction.VIEW_INTERNAL_WORK}},new());
Check(ProjectNavigation.HasCoreInternalNavigation(context),"Internal navigation uses the implemented Work Items capability");
Check(ProjectNavigation.Groups(context).SelectMany(g=>g.Items).Any(i=>i.Label=="Testing Overview"),"QA navigation has its own workspace identity");
context.SetActiveProject(new(){Id=FakeHttp.Id},new(){Role=ProjectRole.VIEWER,AllowedActions=new(){ProjectAction.VIEW_PROJECT}},new());
Check(!ProjectNavigation.HasCoreInternalNavigation(context)&&ProjectNavigation.Groups(context).SelectMany(g=>g.Items).All(i=>i.Label=="Delivery Summary"),"Viewer never receives internal navigation");
context.SetActiveProject(new(){Id=FakeHttp.Id,Status=ProjectStatus.ARCHIVED},new(){Role=ProjectRole.MANAGER,IsOwner=true,AllowedActions=new(){ProjectAction.VIEW_PROJECT,ProjectAction.ARCHIVE_PROJECT}},new());
Check(ProjectNavigation.Groups(context).SelectMany(g=>g.Items).All(i=>i.Label!="Archive project"),"Archived workspace never advertises archive action");
await auth.SetSessionAsync("other-test-access","other-test-refresh",900,new UserRecord{Id="other",Status="ACTIVE"});await restoredSetup.InitializeAsync();
Check(restoredSetup.Checkpoint is null&&!context.HasActiveProject,"Setup and project context are isolated by account");
await restoredSetup.SaveAsync(FakeHttp.Id,4,Array.Empty<ProjectWizardTeamMember>(),"actor");
Check(restoredSetup.Checkpoint is null,"A stale callback cannot save setup under another account");
await restoredSetup.SaveAsync(FakeHttp.Id,4,new[]{new ProjectWizardTeamMember{EmployeeId="member",Name="Private cached member"}});
await restoredSetup.CompleteAsync("wrong-project","other");
Check(restoredSetup.Checkpoint?.ProjectId==FakeHttp.Id,"Stale completion cannot remove another setup");
transport.Owner=false;var deniedWizard=new Wizard{Api=api,Loader=loader,Nav=new TestNav(),SetupService=restoredSetup,ProjectContext=context};var beforeRecovery=transport.Creates;await deniedWizard.Initialize();
Check(deniedWizard.RecoveryDenied&&deniedWizard.MembersCount==0&&transport.Creates==beforeRecovery,"Recovery rechecks Owner before publishing cached team data");
// Management clients and presence-aware project editing.
var original=new ProjectResponse{Id=FakeHttp.Id,Name="Original",Description="Brief",Requirements="Req",Scope="Scope",Deliverables="Deliver",SuccessCriteria="Success",StartDate=new(2026,12,1),DueDate=new(2026,12,15)};
var edit=ProjectDetailsInput.From(original);Check(edit.ChangesFrom(original).Count==0,"Unchanged Settings omit every property");
edit.Description="Updated";var delta=edit.ChangesFrom(original);Check(delta.Count==1&&delta.ContainsKey("description"),"Settings PATCH preserves omitted fields");
edit=ProjectDetailsInput.From(original);edit.DueDate=null;delta=edit.ChangesFrom(original);Check(delta.Count==1&&delta.ContainsKey("dueDate")&&delta["dueDate"] is null,"Settings PATCH null explicitly clears dates only");
edit.DueDate=new(2026,11,30);Check(!edit.DatesValid,"Settings rejects invalid date range locally");
Check(!delta.ContainsKey("ownerUserId")&&!delta.ContainsKey("creatorUserId"),"Settings never patches protected ownership fields");
transport.Override=r=>new(HttpStatusCode.OK){Content=new StringContent("{\"id\":\""+FakeHttp.Id+"\",\"name\":\"Project\",\"status\":\"ACTIVE\"}")};
await api.UpdateProjectAsync(FakeHttp.Id,new(){["dueDate"]=null});Check(transport.LastMethod==HttpMethod.Patch&&JsonDocument.Parse(transport.Bodies.Last()).RootElement.GetProperty("dueDate").ValueKind==JsonValueKind.Null,"Management client preserves null dates");
await api.ArchiveProjectAsync(FakeHttp.Id);Check(transport.LastMethod==HttpMethod.Patch&&!transport.LastHasContent&&transport.LastPath.EndsWith("/archive"),"Archive uses PATCH with no request body");
await api.TransferOwnershipAsync(FakeHttp.Id,Guid.Parse(FakeHttp.Id));Check(transport.LastMethod==HttpMethod.Post&&JsonDocument.Parse(transport.Bodies.Last()).RootElement.GetProperty("newOwnerUserId").GetString()==FakeHttp.Id,"Transfer sends canonical newOwnerUserId");
transport.Override=r=>new(HttpStatusCode.OK){Content=new StringContent("{\"enabledViews\":[],\"enabledWorkTypes\":[]}")};
Check((await api.GetConfigurationAsync(FakeHttp.Id)).Data?.EnabledViews.Count==0,"Configuration reads real response shape");
await api.ClearConfigurationAsync(FakeHttp.Id);using(var body=JsonDocument.Parse(transport.Bodies.Last()))Check(transport.LastMethod==HttpMethod.Patch&&body.RootElement.GetProperty("enabledViews").GetArrayLength()==0&&body.RootElement.GetProperty("enabledWorkTypes").GetArrayLength()==0,"Configuration never sends unavailable feature activations");
transport.Override=r=>new(HttpStatusCode.OK){Content=new StringContent("{\"content\":[{\"id\":\""+FakeHttp.Id+"\",\"title\":\"Release\",\"dueDate\":\"2026-12-15\",\"status\":\"PLANNED\"}],\"totalElements\":1,\"page\":2,\"size\":20}")};
var milestonePage=await api.GetMilestonesAsync(FakeHttp.Id,2,20);Check(milestonePage.Data?.Content[0].DueDate==new DateOnly(2026,12,15)&&transport.LastPath.Contains("page=2&size=20"),"Milestones page maps strict dates and pagination");
transport.Override=r=>new(HttpStatusCode.Created){Content=new StringContent("{\"id\":\""+FakeHttp.Id+"\",\"title\":\"Release\",\"dueDate\":\"2026-12-15\",\"status\":\"PLANNED\"}")};
await api.CreateMilestoneAsync(FakeHttp.Id,new(){Title="Release",DueDate=new(2026,12,15)});using(var body=JsonDocument.Parse(transport.Bodies.Last()))Check(body.RootElement.GetProperty("dueDate").GetString()=="2026-12-15"&&!body.RootElement.TryGetProperty("status",out _),"Milestone creation does not choose initial status");
await api.UpdateMilestoneAsync(FakeHttp.Id,FakeHttp.Id,new(){["status"]="ACHIEVED"});Check(transport.LastMethod==HttpMethod.Patch&&JsonDocument.Parse(transport.Bodies.Last()).RootElement.EnumerateObject().Count()==1,"Milestone status PATCH preserves omitted title/date");
context.SetActiveProject(new(){Id=FakeHttp.Id},new(){Role=ProjectRole.MANAGER,IsOwner=true,AllowedActions=Enum.GetValues<ProjectAction>().ToHashSet()},new());
var menu=ProjectNavigation.Groups(context).SelectMany(g=>g.Items).ToList();
Check(menu.Count>=6&&menu.All(i=>i.Route is not null&&i.Gap is null),"Active sidebar has real destinations, not generic placeholders");
var routes=Directory.GetFiles("frontend/Pages","*.razor",SearchOption.AllDirectories).SelectMany(f=>System.Text.RegularExpressions.Regex.Matches(File.ReadAllText(f),"@page \"([^\"]+)\"").Select(m=>m.Groups[1].Value)).ToHashSet();
Check(menu.All(i=>routes.Contains(i.Route!.Replace(FakeHttp.Id,"{ProjectId}"))),"Every project sidebar link resolves to an actual Razor route");
// Match M3 enums to implementation, not the broader draft OpenAPI vocabulary.
foreach(var pair in new (string File,Type Type)[]{
 ("WorkItemType",typeof(Worksync.Frontend.Models.WorkItems.Api.WorkItemType)),
 ("WorkItemPriority",typeof(Worksync.Frontend.Models.WorkItems.Api.WorkItemPriority)),
 ("BugSeverity",typeof(Worksync.Frontend.Models.WorkItems.Api.BugSeverity)),
 ("WorkItemLinkType",typeof(Worksync.Frontend.Models.WorkItems.Api.WorkItemLinkType))})
{
 var source=File.ReadAllText("backend/src/main/java/com/eclectics/worksync/workitems/entity/"+pair.File+".java");
 var values=source[(source.IndexOf('{')+1)..source.LastIndexOf('}')].Split(',',StringSplitOptions.TrimEntries|StringSplitOptions.RemoveEmptyEntries);
 Check(values.Order().SequenceEqual(Enum.GetNames(pair.Type).Order()),"Actual M3 "+pair.File+" enum parity");
}
var bugRequest=new Worksync.Frontend.Models.WorkItems.Api.ReportBugRequest();
Check(!System.ComponentModel.DataAnnotations.Validator.TryValidateProperty(new string('a',101),new(bugRequest){MemberName="AffectedArea"},new List<System.ComponentModel.DataAnnotations.ValidationResult>()),"Bug affected area follows actual 100-character limit");
var verificationInput=new Worksync.Frontend.Models.WorkItems.Api.VerifyBugRequest();
Check(System.ComponentModel.DataAnnotations.Validator.TryValidateObject(verificationInput,new(verificationInput),new List<System.ComponentModel.DataAnnotations.ValidationResult>(),true),"Verification notes stay optional like the backend DTO");

await api.UpdateConfigurationAsync(FakeHttp.Id,new[]{"LIST","BOARD"},new[]{"TASK","BUG","STORY"});
using(var configPayload=JsonDocument.Parse(transport.Bodies.Last())){
 Check(configPayload.RootElement.GetProperty("enabledViews").GetArrayLength()==2&&configPayload.RootElement.GetProperty("enabledWorkTypes").GetArrayLength()==3,"Configuration writes only actual supported arrays");
}
var workClient=new WorkItemApiService(http,NullLogger<WorkItemApiService>.Instance);
await workClient.GetWorkItemsAsync(FakeHttp.Id,assignedToMe:true);
Check(transport.LastPath.Contains("assignedToMe=true")&&!transport.LastPath.Contains("userId="),"Personal work query never accepts a different actor ID");
var bugClient=new BugApiService(http,NullLogger<BugApiService>.Instance);
await bugClient.GetBugsAsync(FakeHttp.Id,verificationAssignedToMe:true);
Check(transport.LastPath.Contains("verificationAssignedToMe=true"),"QA queue uses the backend designated-verifier selector");
foreach(var responsibility in Enum.GetValues<ProjectResponsibility>()){
 context.SetActiveProject(new(){Id=FakeHttp.Id},new(){Role=ProjectRole.MEMBER,Responsibility=responsibility,AllowedActions=new(){ProjectAction.VIEW_PROJECT,ProjectAction.VIEW_INTERNAL_WORK,ProjectAction.VIEW_PROJECT_PREFERENCES}},new());
 var labels=ProjectNavigation.Groups(context).SelectMany(g=>g.Items).Select(i=>i.Label).ToList();
 Check(labels.Contains(responsibility switch{ProjectResponsibility.TECHNICAL_LEAD=>"Technical Overview",ProjectResponsibility.DEVELOPER=>"Development Overview",_=>"Testing Overview"})&&labels.Contains("My Preferences"),responsibility+" has its actual workspace and MEMBER preferences");
}
// Navigation contains one destination per purpose; view controls live within Planning.
foreach(var role in new[]{ProjectRole.MANAGER,ProjectRole.MEMBER,ProjectRole.VIEWER}){
 foreach(var archived in new[]{false,true}){
  var granted=new HashSet<ProjectAction>{ProjectAction.VIEW_PROJECT};
  if(role!=ProjectRole.VIEWER){granted.Add(ProjectAction.VIEW_INTERNAL_WORK);granted.Add(ProjectAction.VIEW_PROJECT_TEAM);granted.Add(ProjectAction.VIEW_PROJECT_CONFIGURATION);}
  if(role==ProjectRole.MEMBER)granted.Add(ProjectAction.VIEW_PROJECT_PREFERENCES);
  context.SetActiveProject(new(){Id=FakeHttp.Id,Status=archived?ProjectStatus.ARCHIVED:ProjectStatus.ACTIVE},new(){Role=role,IsOwner=role==ProjectRole.MANAGER,Responsibility=role==ProjectRole.MEMBER?ProjectResponsibility.DEVELOPER:null,AllowedActions=granted},new(){ListViewEnabled=true,BoardViewEnabled=true});
  var items=ProjectNavigation.Groups(context).SelectMany(g=>g.Items).ToList();
  Check(items.Select(i=>i.Route).Distinct().Count()==items.Count,role+" navigation has no repeated destinations (archived="+archived+")");
  Check(items.All(i=>!i.Route!.EndsWith("/list")&&!i.Route.EndsWith("/board")),role+" uses Planning-local view tabs instead of duplicate sidebar views");
  Check(role==ProjectRole.VIEWER ? items.Count==1&&items[0].Label=="Delivery Summary" : items.Count(i=>i.Label=="Planning")==1,role+" keeps one authorized work entry without exposing Viewer internals");
 }
}
context.SetSetupProject(null);
foreach(var landing in new[]{"DEVELOPMENT_OVERVIEW","PLANNING","BOARD"}){
 transport.Override=req=>{
  var perm=new{role="MEMBER",responsibility="DEVELOPER",isOwner=false,actions=new[]{"VIEW_PROJECT","VIEW_INTERNAL_WORK","VIEW_PROJECT_PREFERENCES"},configuration=new{enabledViews=new[]{"BOARD"},enabledWorkTypes=new[]{"TASK","BUG"}}};
  object response=req.RequestUri!.AbsolutePath.EndsWith("permissions/me")?perm:req.RequestUri.AbsolutePath.EndsWith("preferences/me")?new{effectiveView="PLANNING",effectiveLandingPage=landing}:new{id=FakeHttp.Id,name="Real contract fixture",status="ACTIVE",permissions=perm};
  return new HttpResponseMessage(HttpStatusCode.OK){Content=new StringContent(JsonSerializer.Serialize(response))};
 };
 var entry=await loader.EntryRouteAsync(FakeHttp.Id);
 Check(entry.IsSuccess&&entry.Data!.EndsWith(landing switch{"DEVELOPMENT_OVERVIEW"=>"development-overview","BOARD"=>"board",_=>"planning"}),"Project entry honors backend effective "+landing);
}
transport.Override=null;
// A chooser must retain distinct projects beyond the backend's maximum page size.
var chooserPages=new List<int>();
transport.Override=request=>{
 var pageNumber=int.Parse(request.RequestUri!.Query.TrimStart('?').Split('&').Single(q=>q.StartsWith("page=")).Split('=')[1]);chooserPages.Add(pageNumber);
 var rows=Enumerable.Range(pageNumber*100,Math.Max(0,Math.Min(100,101-pageNumber*100))).Select(i=>new{id=$"{i+1:00000000}-0000-4000-8000-000000000000",name=$"Paged project {i}",role="MANAGER",isOwner=true,status="ACTIVE"});
 return new HttpResponseMessage(HttpStatusCode.OK){Content=new StringContent(JsonSerializer.Serialize(new{content=rows,totalElements=101}))};
};
var chooserProjects=await api.GetMyProjectsAsync();
Check(chooserProjects.IsSuccess&&chooserProjects.Data?.Count==101&&chooserProjects.Data.Select(p=>p.Id).Distinct().Count()==101,"Chooser retains 101 distinct projects across API pages");
Check(chooserPages.SequenceEqual(new[]{0,1}),"Chooser requests subsequent pages until the advertised total is collected");
Check(chooserProjects.Data!.Any(p=>p.Name=="Paged project 100"),"A project beyond the first 100 remains selectable");
transport.Override=null;
var allRoutes=Directory.GetFiles("frontend","*.razor",SearchOption.AllDirectories)
 .SelectMany(file=>System.Text.RegularExpressions.Regex.Matches(File.ReadAllText(file),"@page\\s+\"([^\"]+)\"")
 .Select(match=>System.Text.RegularExpressions.Regex.Replace(match.Groups[1].Value.ToLowerInvariant(),"\\{[^}]+\\}","{param}"))).ToList();
Check(allRoutes.Distinct().Count()==allRoutes.Count,"Blazor routes are unique across all pages and aliases");

var epicParent=new Worksync.Frontend.Models.WorkItems.Api.WorkItemResponse{Id=Guid.NewGuid(),Type=Worksync.Frontend.Models.WorkItems.Api.WorkItemType.EPIC};
var storyParent=new Worksync.Frontend.Models.WorkItems.Api.WorkItemResponse{Id=Guid.NewGuid(),Type=Worksync.Frontend.Models.WorkItems.Api.WorkItemType.STORY};
var rootTask=new Worksync.Frontend.Models.WorkItems.Api.WorkItemResponse{Id=Guid.NewGuid(),Type=Worksync.Frontend.Models.WorkItems.Api.WorkItemType.TASK};
var underStory=new Worksync.Frontend.Models.WorkItems.Api.WorkItemResponse{Id=Guid.NewGuid(),Type=Worksync.Frontend.Models.WorkItems.Api.WorkItemType.TASK,ParentId=storyParent.Id};
var subtaskParent=new Worksync.Frontend.Models.WorkItems.Api.WorkItemResponse{Id=Guid.NewGuid(),Type=Worksync.Frontend.Models.WorkItems.Api.WorkItemType.TASK,ParentId=rootTask.Id};
var types=new Dictionary<Guid,Worksync.Frontend.Models.WorkItems.Api.WorkItemType>{{storyParent.Id,storyParent.Type},{rootTask.Id,rootTask.Type}};
Check(PlanningParentPolicy.IsEligible(Worksync.Frontend.Models.WorkItems.Api.WorkItemType.STORY,epicParent,types),"Story may optionally select an Epic");
Check(!PlanningParentPolicy.IsEligible(Worksync.Frontend.Models.WorkItems.Api.WorkItemType.STORY,rootTask,types),"Story picker excludes Task parents");
Check(!PlanningParentPolicy.IsEligible(Worksync.Frontend.Models.WorkItems.Api.WorkItemType.TASK,epicParent,types),"Task picker excludes direct Epic parents");
Check(PlanningParentPolicy.IsEligible(Worksync.Frontend.Models.WorkItems.Api.WorkItemType.TASK,storyParent,types),"Task picker includes Story parents");
Check(PlanningParentPolicy.IsEligible(Worksync.Frontend.Models.WorkItems.Api.WorkItemType.TASK,rootTask,types),"Root Task can own a subtask");
Check(PlanningParentPolicy.IsEligible(Worksync.Frontend.Models.WorkItems.Api.WorkItemType.TASK,underStory,types),"Task under a Story can own a subtask");
Check(!PlanningParentPolicy.IsEligible(Worksync.Frontend.Models.WorkItems.Api.WorkItemType.TASK,subtaskParent,types),"A subtask cannot own another subtask");
Check(!PlanningParentPolicy.IsEligible(Worksync.Frontend.Models.WorkItems.Api.WorkItemType.EPIC,epicParent,types),"Epic creation has no parent");
Check(!PlanningParentPolicy.IsEligible(Worksync.Frontend.Models.WorkItems.Api.WorkItemType.TASK,underStory,new Dictionary<Guid,Worksync.Frontend.Models.WorkItems.Api.WorkItemType>()),"Unknown ancestor fails closed until checked");
Console.WriteLine($"RESULT: {passed} passed, 0 failed");

sealed class Wizard:NewProject{
 public ProjectApiService Api{set=>ProjectApi=value;}public ProjectWorkspaceContextLoader Loader{set=>WorkspaceLoader=value;}public NavigationManager Nav{set=>Navigation=value;}
 public ProjectSetupState SetupService{set=>Setup=value;} public ProjectContextState ProjectContext{set=>Context=value;}
 public Task Initialize()=>OnInitializedAsync();public bool RecoveryDenied=>RecoveryFailed;public int MembersCount=>TeamMembers.Count;
 public int Step=>CurrentStep;public string? ProjectId=>CreatedProjectId;public int Available=>ApprovedEmployees.Count;
 public Wizard(){CurrentStep=3;ProjectName="Project";ProjectGoal="Brief";}public Task Next()=>HandleContinue();public Task Retry()=>RetryEligibleUsersAsync();public Task Back()=>HandleBack();
}
sealed class FakeHttp:HttpMessageHandler{
 public const string Id="11111111-1111-4111-8111-111111111111";
 public HttpMethod? LastMethod;public string LastPath="";public bool LastHasContent;public Func<HttpRequestMessage,HttpResponseMessage>? Override;
 public List<string> Bodies=new();public int Creates,Failure;public bool Owner=true;public bool FailEligible,FailPermissions,InvalidCreation;
 protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage r,CancellationToken ct){
  LastMethod=r.Method;LastPath=r.RequestUri!.PathAndQuery;LastHasContent=r.Content is not null;
  var path=r.RequestUri!.PathAndQuery;if(r.Content is not null)Bodies.Add(await r.Content.ReadAsStringAsync(ct));
  var creating=r.Method==HttpMethod.Post&&r.RequestUri.AbsolutePath.EndsWith("/projects");if(creating)Creates++;
  if(Override is not null)return Override(r);
  if(Failure>0)return new((HttpStatusCode)Failure){Content=new StringContent("{}")};
  if(FailEligible&&path.Contains("eligible-users")||FailPermissions&&path.Contains("permissions/me"))return new(HttpStatusCode.ServiceUnavailable);
  if(creating&&InvalidCreation)return new(HttpStatusCode.Created){Content=new StringContent("invalid-json")};
  var perm=new{role="MANAGER",isOwner=Owner,actions=Enum.GetNames<ProjectAction>(),configuration=new{enabledViews=Array.Empty<string>(),enabledWorkTypes=Array.Empty<string>()}};
  object data;
  if(path.Contains("permissions/me"))data=perm;
  else if(path.Contains("eligible-users"))data=new{content=new[]{new{id="member",displayName="Member"}},totalElements=1};
  else if(path.Contains("members"))data=new{content=new[]{new{userId="member",displayName="Member",role="MEMBER"}},totalElements=1};
  else if(r.Method==HttpMethod.Get&&r.RequestUri.AbsolutePath.EndsWith("/projects"))data=new{content=new[]{new{id=Id,name="Project",role="MANAGER",status="ACTIVE"}},totalElements=path.Contains("page=0")?2:1};
  else data=new{id=Id,name="Project",status="ACTIVE",permissions=perm};
  return new(creating?HttpStatusCode.Created:HttpStatusCode.OK){Content=new StringContent(JsonSerializer.Serialize(data))};
 }
}
sealed class MemoryJs:IJSRuntime {
 public Dictionary<string,string> Data=new();
 public ValueTask<T> InvokeAsync<T>(string id,object?[]? args) {
  object? result=null;var key=(string)args![0]!;
  if(id=="sessionStorage.getItem")result=Data.GetValueOrDefault(key);
  if(id=="sessionStorage.setItem")Data[key]=(string)args[1]!;
  if(id=="sessionStorage.removeItem")Data.Remove(key);
  return ValueTask.FromResult(result is null?default(T)!:(T)result);
 }
 public ValueTask<T> InvokeAsync<T>(string id,CancellationToken ct,object?[]? args)=>InvokeAsync<T>(id,args);
}
sealed class TestNav:NavigationManager{public TestNav(){Initialize("http://localhost/","http://localhost/");}protected override void NavigateToCore(string uri,bool forceLoad)=>Uri=ToAbsoluteUri(uri).ToString();}
