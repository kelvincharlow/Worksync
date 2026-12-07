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
Check(ProjectNavigation.Groups(context).SelectMany(g=>g.Items).Any(i=>i.Label=="Testing"),"QA has completed Task Testing navigation");
Check(!ProjectNavigation.Groups(context).SelectMany(g=>g.Items).Any(i=>i.Label=="Planning"),"QA Testing does not grant Planning navigation");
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
// A stale creation hint cannot re-enable Developer planning controls.
foreach(var responsibility in new[]{ProjectResponsibility.DEVELOPER,ProjectResponsibility.QA_TESTER,ProjectResponsibility.TECHNICAL_LEAD}) {
 context.SetActiveProject(new(){Id=FakeHttp.Id,Status=ProjectStatus.ACTIVE},new(){Role=ProjectRole.MEMBER,Responsibility=responsibility,AllowedActions=new(){ProjectAction.CREATE_TASK}},new());
 Check(loader.CanCreateWorkItem==(responsibility==ProjectResponsibility.TECHNICAL_LEAD),responsibility+" creation controls require the approved planning role as well as capability");
}
// Navigation keeps Planning and Views distinct without duplicate presentation links.
foreach(var role in new[]{ProjectRole.MANAGER,ProjectRole.MEMBER,ProjectRole.VIEWER}){
 foreach(var archived in new[]{false,true}){
  var granted=new HashSet<ProjectAction>{ProjectAction.VIEW_PROJECT};
  if(role!=ProjectRole.VIEWER){granted.Add(ProjectAction.VIEW_INTERNAL_WORK);granted.Add(ProjectAction.VIEW_PROJECT_TEAM);granted.Add(ProjectAction.VIEW_PROJECT_CONFIGURATION);}
  if(role==ProjectRole.MEMBER)granted.Add(ProjectAction.VIEW_PROJECT_PREFERENCES);
  context.SetActiveProject(new(){Id=FakeHttp.Id,Status=archived?ProjectStatus.ARCHIVED:ProjectStatus.ACTIVE},new(){Role=role,IsOwner=role==ProjectRole.MANAGER,Responsibility=role==ProjectRole.MEMBER?ProjectResponsibility.DEVELOPER:null,AllowedActions=granted},new(){ListViewEnabled=true,BoardViewEnabled=true});
  var items=ProjectNavigation.Groups(context).SelectMany(g=>g.Items).ToList();
  Check(items.Select(i=>i.Route).Distinct().Count()==items.Count,role+" navigation has no repeated destinations (archived="+archived+")");
  Check(items.All(i=>!i.Route!.EndsWith("/list")&&!i.Route.EndsWith("/board")),role+" uses one Views entry instead of duplicate List/Board sidebar links");
  Check(role==ProjectRole.VIEWER ? items.Count==1&&items[0].Label=="Delivery Summary" : items.Any(i=>i.Label=="Planning")== (role==ProjectRole.MANAGER),role+" keeps one authorized work entry without exposing Viewer internals");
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
// V2 groundwork: role destinations and configuration navigation match existing authority.
foreach (var role in new[]{ProjectRole.MANAGER,ProjectRole.MEMBER,ProjectRole.VIEWER})
foreach (var responsibility in new ProjectResponsibility?[]{null,ProjectResponsibility.TECHNICAL_LEAD,ProjectResponsibility.DEVELOPER,ProjectResponsibility.QA_TESTER})
{
 if(role==ProjectRole.MEMBER&&responsibility is null||role!=ProjectRole.MEMBER&&responsibility is not null)continue;
 context.SetActiveProject(new(){Id=FakeHttp.Id},new(){Role=role,Responsibility=responsibility,AllowedActions=new(){ProjectAction.VIEW_PROJECT,ProjectAction.VIEW_INTERNAL_WORK,ProjectAction.VIEW_PROJECT_CONFIGURATION}},new(){ListViewEnabled=true});
 var entries=ProjectNavigation.Groups(context).SelectMany(g=>g.Items).ToList();
 Check(entries.Any(x=>x.Label=="Project Configuration")== (role==ProjectRole.MANAGER),$"{role}/{responsibility}: configuration navigation is Manager-only");
 Check(entries.Any(x=>x.Label=="Views")== (role!=ProjectRole.VIEWER && responsibility!=ProjectResponsibility.QA_TESTER),$"{role}/{responsibility}: Task Views exclude Viewer and QA");
 Check(entries.Any(x=>x.Label=="Planning")== (role==ProjectRole.MANAGER||responsibility==ProjectResponsibility.TECHNICAL_LEAD),$"{role}/{responsibility}: Planning is limited to project planners");
 Check(entries.Any(x=>x.Label=="My Assigned Tasks")== (role==ProjectRole.MANAGER||responsibility is ProjectResponsibility.TECHNICAL_LEAD or ProjectResponsibility.DEVELOPER),$"{role}/{responsibility}: executable task queues are discoverable");
}
context.SetActiveProject(new(){Id=FakeHttp.Id},new(){Role=ProjectRole.MANAGER,IsOwner=true,AllowedActions=new(){ProjectAction.VIEW_PROJECT,ProjectAction.VIEW_INTERNAL_WORK}},new());
Check(!ProjectNavigation.Groups(context).SelectMany(g=>g.Items).Any(x=>x.Label=="Views"),"Disabled presentations do not appear as usable Views");
Check(ProjectNavigation.Groups(context).SelectMany(g=>g.Items).Any(x=>x.Label=="My Assigned Tasks"),"Owner has personal task access without optional Views");
await workClient.GetWorkItemsAsync(FakeHttp.Id,type:Worksync.Frontend.Models.WorkItems.Api.WorkItemType.TASK,assignedToMe:true);
Check(transport.LastPath.Contains("type=TASK")&&transport.LastPath.Contains("assignedToMe=true")&&!transport.LastPath.Contains("creator"),"My Assigned Tasks query uses type and authenticated assignee, never creator");
await auth.SetSessionAsync("test-access","test-refresh",900,new UserRecord{Id="actor",Role="ADMIN",Status="ACTIVE",Permissions=new(){"PROJECT_CREATE"}});
Check(context.CanCreateProjects,"Explicit PROJECT_CREATE remains usable for an ACTIVE ADMIN");
await auth.SetSessionAsync("test-access","test-refresh",900,new UserRecord{Id="actor",Role="ADMIN",Status="ACTIVE"});
Check(!context.CanCreateProjects,"ADMIN alone still grants no project creation permission");
// V2 six-step wizard contract and checkpoint regressions.
transport.Owner=true;
transport.Bodies.Clear();
await api.CreateProjectAsync(new(){Name="V2"});
using(var payload=JsonDocument.Parse(transport.Bodies.Single()))Check(payload.RootElement.GetProperty("methodology").GetString()=="SIMPLE_TASKING","Wizard creation explicitly persists SIMPLE_TASKING");
transport.Bodies.Clear();await api.UpdateWorkTypesAsync(FakeHttp.Id,new[]{"TASK","BUG","EPIC"});
using(var payload=JsonDocument.Parse(transport.Bodies.Single()))Check(payload.RootElement.TryGetProperty("enabledWorkTypes",out _)&&!payload.RootElement.TryGetProperty("enabledViews",out _),"Work structure PATCH preserves omitted views");
transport.Bodies.Clear();await api.UpdateViewsAsync(FakeHttp.Id,new[]{"LIST","BOARD"});
using(var payload=JsonDocument.Parse(transport.Bodies.Single()))Check(payload.RootElement.TryGetProperty("enabledViews",out _)&&!payload.RootElement.TryGetProperty("enabledWorkTypes",out _),"Views PATCH preserves omitted work types");
await auth.SetSessionAsync("test-access","test-refresh",900,new UserRecord{Id="actor",Status="ACTIVE",Permissions=new(){"PROJECT_CREATE"}});
transport.ServerViews=new[]{"BOARD"};transport.ServerTypes=new[]{"TASK","BUG","EPIC"};
foreach(var oldStep in new[]{5,6}) {
 storage.Data["worksync.project.setup.actor"]=JsonSerializer.Serialize(new ProjectSetupCheckpoint("actor",FakeHttp.Id,oldStep,new(),"visual-board",new(){"BUG"},new(){"list-view"}));
 var legacy=new ProjectSetupState(storage,auth,context);transport.Bodies.Clear();var count=transport.Creates;
 var recovering=new Wizard{Api=api,Loader=loader,Nav=new TestNav(),SetupService=legacy,ProjectContext=context};await recovering.Initialize();
 Check(recovering.Step==5&&!recovering.RecoveryDenied,$"Legacy step {oldStep} resumes at Review");
 Check(recovering.MembersCount==1,$"Legacy step {oldStep} refreshes the saved team from the API, not cached members");
 Check(recovering.Methodology=="SIMPLE_TASKING"&&recovering.Types.SequenceEqual(transport.ServerTypes)&&recovering.Views.SequenceEqual(new[]{"board-view"}),$"Legacy step {oldStep} uses authoritative methodology/types/views");
 Check(transport.Bodies.Count==0&&transport.Creates==count,$"Legacy step {oldStep} recovery never writes configuration or creates a project");
}
var versioned=new ProjectSetupState(storage,auth,context);await versioned.SaveAsync(FakeHttp.Id,6,new List<ProjectWizardTeamMember>());
var versionedRestored=new ProjectSetupState(storage,auth,context);await versionedRestored.InitializeAsync();
Check(versionedRestored.Checkpoint?.Step==6&&versionedRestored.Checkpoint.Version==2,"V2 checkpoint preserves Views and Launch step");
transport.ServerViews=Array.Empty<string>();transport.ServerTypes=new[]{"TASK","BUG"};
transport.Bodies.Clear();transport.Creates=0;
var fullWizard=new Wizard{Api=api,Loader=loader,Nav=new TestNav(),SetupService=versionedRestored,ProjectContext=context};
await fullWizard.Next();await fullWizard.Next();Check(fullWizard.Step==5,"Team continues to Review");
var writes=transport.Bodies.Count;await fullWizard.Next();Check(fullWizard.Step==6&&transport.Bodies.Count==writes,"Review advances to Views without configuration writes");
await fullWizard.Next();Check(transport.Creates==1&&versionedRestored.Checkpoint is null,"Launch completes the same saved project exactly once");
// V2 configuration keeps authoritative selections and never fabricates core backfills.
var configSource=new ProjectConfigurationApiResponse{EnabledWorkTypes=new(){"TASK","BUG","EPIC"},EnabledViews=new(){"BOARD"}};
var configInput=ProjectConfigurationInput.From(configSource);
Check(configInput.ValidationError is null&&configInput.Views.SequenceEqual(new[]{"BOARD"}),"Configuration reads persisted optional selections and views");
configInput.Types.Remove("EPIC");Check(configInput.Types.SequenceEqual(new[]{"TASK","BUG"})&&configSource.EnabledWorkTypes.Contains("EPIC"),"Optional edits preserve core types and do not mutate the loaded response");
foreach(var invalid in new[]{new[]{"BUG"},new[]{"TASK"},Array.Empty<string>(),new[]{"TASK","BUG","BUG"},new[]{"TASK","BUG","UNKNOWN"}}){
 var bad=ProjectConfigurationInput.From(new(){EnabledWorkTypes=invalid.ToList()});
 Check(bad.ValidationError is not null&&bad.Types.SequenceEqual(invalid),"Invalid server selections rejected without silent core repair: "+string.Join(",",invalid));
}
foreach(var invalid in new[]{new[]{"CALENDAR"},new[]{"TIMELINE"},new[]{"LIST","LIST"}})
 Check(ProjectConfigurationInput.From(new(){EnabledWorkTypes=new(){"TASK","BUG"},EnabledViews=invalid.ToList()}).ValidationError is not null,"Unavailable or duplicate views rejected: "+string.Join(",",invalid));
transport.Owner=true;transport.ServerViews=new[]{"LIST"};transport.ServerTypes=new[]{"TASK","BUG"};await setup.CompleteAsync();
await loader.LoadAsync(FakeHttp.Id,true,true);Check(context.ActiveProject?.Methodology=="SIMPLE_TASKING","Workspace context carries authoritative methodology for configuration");
// Usability regression: navigation hints cannot escape their current project or carry arbitrary queries.
var navProject=FakeHttp.Id;var navItem=Guid.NewGuid();
foreach(var screen in new[]{"planning","views","list","board","my-work"}){
 var origin=$"/projects/{navProject}/{screen}?page=2";
 Check(ProjectWorkNavigation.Normalize(navProject,origin)==origin,"Same-project return preserves "+screen+" page");
 Check(ProjectWorkNavigation.DetailLink(navProject,navItem,origin).Contains("returnTo="),"Detail links carry a safe "+screen+" origin");
}
var scopedOrigin=$"/projects/{navProject}/board?scope=mine&type=TASK&status=IN_PROGRESS&page=1";
Check(ProjectWorkNavigation.Normalize(navProject,scopedOrigin)==scopedOrigin,"Return preserves presentation, My Work scope, filters and page");
foreach(var bad in new[]{"https://example.invalid/","//example.invalid/","javascript:alert(1)",$"/projects/22222222-2222-4222-8222-222222222222/planning",$"/projects/{navProject}/settings",$"/projects/{navProject}/../planning",$"/projects/{navProject}/board?scope=mine&scope=all",$"/projects/{navProject}/list?redirect=https://example.invalid",$"/projects/{navProject}/board?type=1",$"/projects/{navProject}/board?page=2147483647",$"/projects/{navProject}/list?status=UNKNOWN",$"/projects/{navProject}/list#private",$"/projects/{navProject}/list?scope=mine%0d%0a"})
 Check(ProjectWorkNavigation.Normalize(navProject,bad) is null&&ProjectWorkNavigation.ReturnPath(navProject,bad)==$"/projects/{navProject}/planning","Unsafe or unsupported return context rejected: "+bad);
Check(ProjectWorkNavigation.ReturnLabel(navProject,null)=="Back to Planning","Direct task links retain a safe fallback");
var prefSaved=new ProjectPreferenceApiResponse{Preferences=new(){PreferredView="BOARD",LandingPage="DEVELOPMENT_OVERVIEW",Filters=new(){Type="TASK",Priority="HIGH"},Sort="DUE_DATE_ASC",GroupBy="TYPE"}};
var prefEdit=ProjectPreferenceInput.From(prefSaved);
using(var p=JsonDocument.Parse(JsonSerializer.Serialize(prefEdit.ToPatch(),new JsonSerializerOptions(JsonSerializerDefaults.Web))))
 Check(p.RootElement.GetProperty("filters").GetProperty("priority").GetString()=="HIGH"&&p.RootElement.GetProperty("sort").GetString()=="DUE_DATE_ASC"&&p.RootElement.GetProperty("groupBy").GetString()=="TYPE","Read-only inactive preference values are preserved in PATCH");
foreach(var invalid in new[]{new ProjectPreferenceInput{Type="BUG",Status="TODO"},new ProjectPreferenceInput{Type="TASK",BugStatus="REPORTED"},new ProjectPreferenceInput{Status="TODO",BugStatus="REPORTED"}})
 Check(invalid.ValidationError is not null,"Invalid preference combination receives inline validation");
Check(prefEdit.View=="BOARD"&&prefSaved.Preferences.Filters.Type=="TASK","Preference edit state preserves saved unavailable choices without mutating the response");
var correction = new Wizard(); correction.BeginBasics(); correction.Name = "";
await correction.Next(); Check(correction.NameMessage == "Project name is required." && correction.Step == 1, "Blank wizard name stays on Basics with required error");
correction.Name = "   "; Check(correction.NameMessage is not null, "Whitespace correction remains invalid");
correction.Name = new string('x', 201); Check(correction.NameMessage?.Contains("200") == true, "Overlong correction remains invalid");
correction.Name = "Corrected project"; Check(correction.NameMessage is null && correction.Step == 1, "Valid correction clears name error without advancing");
Check(correction.Brief == "Brief", "Name correction preserves other user-entered fields");
var actorId = Guid.NewGuid();
var ownTask = new Worksync.Frontend.Models.WorkItems.Api.WorkItemResponse { Type = Worksync.Frontend.Models.WorkItems.Api.WorkItemType.TASK, AssigneeId = actorId, CreatorId = Guid.NewGuid() };
Check(Worksync.Frontend.Models.WorkItems.TaskProgressControls.CanProgress(ownTask,actorId,true,true),"My Work permits current assignee progression");
Check(!Worksync.Frontend.Models.WorkItems.TaskProgressControls.CanProgress(ownTask,actorId,false,true),"All Project Work remains monitoring even for owned tasks");
Check(!Worksync.Frontend.Models.WorkItems.TaskProgressControls.CanProgress(ownTask,ownTask.CreatorId,true,true),"Creator alone has no Task progress controls");
Check(!Worksync.Frontend.Models.WorkItems.TaskProgressControls.CanProgress(ownTask,actorId,true,false),"Archived or revoked capability denies progress controls");
ownTask.Type=Worksync.Frontend.Models.WorkItems.Api.WorkItemType.BUG;
Check(!Worksync.Frontend.Models.WorkItems.TaskProgressControls.CanProgress(ownTask,actorId,true,true),"Generic controls never progress specialized Bugs");
Check(Worksync.Frontend.Models.WorkItems.TaskProgressControls.Forward(Worksync.Frontend.Models.WorkItems.Api.WorkItemStatus.TODO)==Worksync.Frontend.Models.WorkItems.Api.WorkItemStatus.IN_PROGRESS,"Forward starts at In Progress without skipping review rules");
Check(Worksync.Frontend.Models.WorkItems.TaskProgressControls.Forward(Worksync.Frontend.Models.WorkItems.Api.WorkItemStatus.DONE) is null,"Done has no forward action");
Check(Worksync.Frontend.Models.WorkItems.TaskProgressControls.Backward(Worksync.Frontend.Models.WorkItems.Api.WorkItemStatus.DONE)==Worksync.Frontend.Models.WorkItems.Api.WorkItemStatus.IN_PROGRESS,"Reopen uses supported Done to In Progress transition");
context.SetActiveProject(new(){Id=FakeHttp.Id},new(){Role=ProjectRole.MEMBER,Responsibility=ProjectResponsibility.QA_TESTER,AllowedActions=new(){ProjectAction.VIEW_PROJECT,ProjectAction.VIEW_INTERNAL_WORK}},new(){ListViewEnabled=true,BoardViewEnabled=true});
var qaRoutes=ProjectNavigation.Groups(context).SelectMany(g=>g.Items).ToList();
Check(qaRoutes.All(i=>i.Label!="Planning")&&qaRoutes.All(i=>i.Label!="Views")&&qaRoutes.Any(i=>i.Label=="Bugs"),"QA navigation has one Bugs destination without Planning or Task Views");
Check(ProjectWorkNavigation.Normalize(FakeHttp.Id,$"/projects/{FakeHttp.Id}/board?kind=tasks&scope=mine") is not null,"Tracking kind survives safe same-project return validation");
Check(ProjectWorkNavigation.Normalize(FakeHttp.Id,$"/projects/{FakeHttp.Id}/board?kind=unknown") is null,"Unknown tracking kinds fail closed");
Check(ProjectWorkNavigation.Normalize(FakeHttp.Id,$"/projects/{FakeHttp.Id}/bugs?view=board&queue=reported&status=REPORTED&page=1") is not null,"Bug navigation preserves safe same-project board filters");
Check(ProjectWorkNavigation.Normalize(FakeHttp.Id,$"/projects/{FakeHttp.Id}/bugs?view=calendar") is null,"Unsupported Bug presentation rejected in return navigation");
Check(ProjectWorkNavigation.Normalize(FakeHttp.Id,$"/projects/{Guid.NewGuid()}/bugs?view=list") is null,"Bug return navigation rejects another project");
var taskProgress = new Worksync.Frontend.Models.WorkItems.Api.TaskProgressResponse(24,18);
Check(taskProgress.IsValid && taskProgress.Percentage==75,"Task-only completion uses done divided by all main tasks");
Check(new Worksync.Frontend.Models.WorkItems.Api.TaskProgressResponse(0,0).Percentage==0,"No tasks is not represented as complete");
Check(!new Worksync.Frontend.Models.WorkItems.Api.TaskProgressResponse(1,2).IsValid,"Invalid progress cannot inflate completion");
Check(!new Worksync.Frontend.Models.WorkItems.Api.TaskProgressResponse(-1,0).IsValid,"Negative task counts rejected");
foreach(var status in new[]{"ALL","TODO","IN_PROGRESS","IN_REVIEW","DONE"})
 Check(ProjectWorkNavigation.Normalize(FakeHttp.Id,$"/projects/{FakeHttp.Id}/my-work?status={status}&page=1") is not null,"Assigned Task return route preserves "+status+" and server page");
foreach(var status in new[]{"REPORTED","CLOSED","1","unknown"})
 Check(ProjectWorkNavigation.Normalize(FakeHttp.Id,$"/projects/{FakeHttp.Id}/my-work?status={status}") is null,"Assigned Task return route rejects unsupported status "+status);
Check(ProjectWorkNavigation.Normalize(FakeHttp.Id,$"/projects/{FakeHttp.Id}/my-work?assignedToMe=false") is null,"Personal queue return route cannot request another scope");
Check(ProjectWorkNavigation.Normalize(FakeHttp.Id,$"/projects/{FakeHttp.Id}/my-work?page=2147483647") is null,"Personal queue return rejects unsupported offset");
Check(ProjectWorkNavigation.Normalize(FakeHttp.Id,$"/projects/{FakeHttp.Id}/my-work?page=1") is not null,"Legacy personal queue page links remain compatible");
await workClient.UpdateParentAsync(FakeHttp.Id,Guid.Empty,null);
using(var payload=JsonDocument.Parse(transport.Bodies.Last())) {
 Check(transport.LastMethod==HttpMethod.Patch && transport.LastPath.EndsWith("/work-items/00000000-0000-0000-0000-000000000000/parent"),"Parent change uses its dedicated PATCH endpoint");
 Check(payload.RootElement.GetProperty("parentId").ValueKind==JsonValueKind.Null,"Clearing a parent sends explicit null rather than omitting the required field");
}
Check(ProjectWorkNavigation.Normalize(FakeHttp.Id,$"/projects/{FakeHttp.Id}/testing?page=1") is not null,"QA Task inspection preserves its safe paginated return route");
Check(ProjectWorkNavigation.Normalize(FakeHttp.Id,$"/projects/{FakeHttp.Id}/testing?scope=all") is null,"Testing return hints cannot inject unsupported scopes");
var hierarchyProject=Guid.NewGuid();
var hierarchyEpic=new Worksync.Frontend.Models.WorkItems.Api.WorkItemResponse{Id=Guid.NewGuid(),ProjectId=hierarchyProject,Type=Worksync.Frontend.Models.WorkItems.Api.WorkItemType.EPIC,Title="Epic"};
var hierarchyStory=new Worksync.Frontend.Models.WorkItems.Api.WorkItemResponse{Id=Guid.NewGuid(),ProjectId=hierarchyProject,Type=Worksync.Frontend.Models.WorkItems.Api.WorkItemType.STORY,Title="Story",ParentId=hierarchyEpic.Id};
var hierarchyTask=new Worksync.Frontend.Models.WorkItems.Api.WorkItemResponse{Id=Guid.NewGuid(),ProjectId=hierarchyProject,Type=Worksync.Frontend.Models.WorkItems.Api.WorkItemType.TASK,Title="Task",ParentId=hierarchyStory.Id};
var hierarchyChild=new Worksync.Frontend.Models.WorkItems.Api.WorkItemResponse{Id=Guid.NewGuid(),ProjectId=hierarchyProject,Type=Worksync.Frontend.Models.WorkItems.Api.WorkItemType.TASK,Title="Child",ParentId=hierarchyTask.Id};
var hierarchyRecords=new[]{hierarchyEpic,hierarchyStory,hierarchyTask,hierarchyChild}.ToDictionary(i=>i.Id);
Check(PlanningHierarchy.Resolve(hierarchyTask,hierarchyRecords).Ancestors.Select(i=>i.Id).SequenceEqual(new[]{hierarchyEpic.Id,hierarchyStory.Id}),"Planning derives Epic through Story in root-first order");
Check(PlanningHierarchy.Resolve(hierarchyChild,hierarchyRecords).Ancestors.Select(i=>i.Id).SequenceEqual(new[]{hierarchyEpic.Id,hierarchyStory.Id,hierarchyTask.Id}),"Planning subtask context includes Epic, Story and parent Task");
Check(PlanningHierarchy.Resolve(hierarchyStory,hierarchyRecords).Ancestors.Single().Id==hierarchyEpic.Id,"Story context shows its parent Epic");
var standaloneTask=new Worksync.Frontend.Models.WorkItems.Api.WorkItemResponse{Id=Guid.NewGuid(),ProjectId=hierarchyProject,Type=Worksync.Frontend.Models.WorkItems.Api.WorkItemType.TASK};
Check(PlanningHierarchy.Resolve(standaloneTask,hierarchyRecords) is {Available:true,Ancestors.Count:0},"Unrelated records cannot turn a standalone Task into hierarchy");
Check(PlanningHierarchy.Resolve(hierarchyTask,new Dictionary<Guid,Worksync.Frontend.Models.WorkItems.Api.WorkItemResponse>()) is {Available:false,Ancestors.Count:0},"Missing hierarchy is unavailable instead of standalone");
var crossStory=new Worksync.Frontend.Models.WorkItems.Api.WorkItemResponse{Id=hierarchyStory.Id,ProjectId=Guid.NewGuid(),Type=Worksync.Frontend.Models.WorkItems.Api.WorkItemType.STORY};
Check(!PlanningHierarchy.Resolve(hierarchyTask,new Dictionary<Guid,Worksync.Frontend.Models.WorkItems.Api.WorkItemResponse>{{crossStory.Id,crossStory}}).Available,"Planning never resolves cross-project parent context");
hierarchyEpic.ParentId=hierarchyChild.Id;
Check(!PlanningHierarchy.Resolve(hierarchyChild,hierarchyRecords).Available,"Cyclic hierarchy is rejected without partial labels");hierarchyEpic.ParentId=null;
hierarchyTask.ParentId=hierarchyEpic.Id;
Check(!PlanningHierarchy.Resolve(hierarchyTask,hierarchyRecords).Available,"A direct Task-Epic parent is not a valid hierarchy");hierarchyTask.ParentId=hierarchyStory.Id;
var tooDeep=new Worksync.Frontend.Models.WorkItems.Api.WorkItemResponse{Id=Guid.NewGuid(),ProjectId=hierarchyProject,Type=Worksync.Frontend.Models.WorkItems.Api.WorkItemType.TASK,ParentId=hierarchyChild.Id};
Check(!PlanningHierarchy.Resolve(tooDeep,hierarchyRecords).Available,"Planning rejects additional subtask nesting");
hierarchyStory.ParentId=null;
Check(PlanningHierarchy.Resolve(hierarchyTask,hierarchyRecords).Ancestors.Single().Id==hierarchyStory.Id,"Story without Epic remains a valid optional structure");hierarchyStory.ParentId=hierarchyEpic.Id;
Check(PlanningHierarchy.Summary(standaloneTask,hierarchyRecords)=="Standalone","A true standalone Task has a compact plain summary");
Check(PlanningHierarchy.Summary(hierarchyTask,hierarchyRecords)=="Story-linked","A Task inherits its full chain but uses one Story-linked table label");
Check(PlanningHierarchy.Summary(hierarchyStory,hierarchyRecords)=="Epic-linked","Story summary reflects its actual Epic parent");
Check(PlanningHierarchy.Summary(hierarchyChild,hierarchyRecords)=="Subtask","Task-parent relationships are identified as subtasks");
Check(PlanningHierarchy.Summary(hierarchyTask,hierarchyRecords,parentUnavailable:true)=="Hierarchy unavailable","Unavailable parents cannot be labelled standalone");
Check(PlanningHierarchy.Summary(standaloneTask,hierarchyRecords,hasRelatedWork:true)=="Related work","Legacy links are not represented as hierarchy");
Check(PlanningHierarchy.Summary(standaloneTask,hierarchyRecords,linksUnavailable:true)=="Context unavailable","Unknown legacy context cannot be presented as standalone");
Check(PlanningHierarchy.Summary(hierarchyTask,hierarchyRecords,hasRelatedWork:true)=="Story-linked","Additional legacy links never replace the real parent summary");
// Personal appearance stays scoped to a current Member and current project/account.
foreach(var responsibility in Enum.GetValues<ProjectResponsibility>()){
 context.SetActiveProject(new(){Id=FakeHttp.Id},new(){Role=ProjectRole.MEMBER,Responsibility=responsibility},new());
 context.SetPersonalAppearance(FakeHttp.Id,"OCEAN","COMFORTABLE");Check(context.CardPalette=="OCEAN"&&context.DisplayDensity=="COMFORTABLE","Member appearance applies for "+responsibility);
 context.SetPersonalAppearance("another-project","SUNSET","COMPACT");Check(context.CardPalette=="OCEAN","Appearance cannot cross project context for "+responsibility);
}
foreach(var role in new[]{ProjectRole.MANAGER,ProjectRole.VIEWER}){
 context.SetActiveProject(new(){Id=FakeHttp.Id},new(){Role=role},new());context.SetPersonalAppearance(FakeHttp.Id,"FOREST","COMFORTABLE");Check(context.CardPalette=="DEFAULT"&&context.DisplayDensity=="COMPACT","Appearance does not apply to "+role);
}
context.SetActiveProject(new(){Id=FakeHttp.Id},new(){Role=ProjectRole.MEMBER,Responsibility=ProjectResponsibility.DEVELOPER},new());context.SetPersonalAppearance(FakeHttp.Id,"UNTRUSTED","UNTRUSTED");Check(context.CardPalette=="DEFAULT"&&context.DisplayDensity=="COMPACT","Unknown appearance values resolve safely");context.SetPersonalAppearance(FakeHttp.Id,"OCEAN","COMFORTABLE");context.ClearActiveProject();Check(context.CardPalette=="DEFAULT"&&context.DisplayDensity=="COMPACT","Clearing project clears appearance");
var calendarToday = new DateOnly(2026, 12, 7);
Check(MilestoneTiming.Resolve(calendarToday.AddDays(5), "PLANNED", calendarToday).Description == "Due in 5 days", "Milestone future countdown");
Check(MilestoneTiming.Resolve(calendarToday.AddDays(1), "PLANNED", calendarToday).Caption == "day left", "Milestone singular day");
Check(MilestoneTiming.Resolve(calendarToday, "PLANNED", calendarToday).Tone == "today", "Milestone due today");
Check(MilestoneTiming.Resolve(calendarToday.AddDays(-3), "PLANNED", calendarToday).Description == "3 days overdue", "Milestone overdue countdown");
Check(MilestoneTiming.Resolve(calendarToday.AddDays(-1), "PLANNED", calendarToday).Caption == "day overdue", "Milestone singular overdue");
Check(MilestoneTiming.Resolve(calendarToday.AddDays(-3), "ACHIEVED", calendarToday).Tone == "complete", "Achieved milestone never overdue");
Check(MilestoneTiming.Resolve(new DateOnly(2028, 3, 1), "PLANNED", new DateOnly(2028, 2, 28)).Value == "2", "Countdown honors leap-year calendar days");
Console.WriteLine($"RESULT: {passed} passed, 0 failed");

sealed class Wizard:NewProject{
 public ProjectApiService Api{set=>ProjectApi=value;}public ProjectWorkspaceContextLoader Loader{set=>WorkspaceLoader=value;}public NavigationManager Nav{set=>Navigation=value;}
 public ProjectSetupState SetupService{set=>Setup=value;} public ProjectContextState ProjectContext{set=>Context=value;}
 public Task Initialize()=>OnInitializedAsync();public bool RecoveryDenied=>RecoveryFailed;public int MembersCount=>TeamMembers.Count;
 public string? Methodology=>SelectedApproachId;public List<string> Types=>SelectedPlanningToolIds;public List<string> Views=>EnabledModuleIds;
 public int Step=>CurrentStep;public string? ProjectId=>CreatedProjectId;public int Available=>ApprovedEmployees.Count;
 public void BeginBasics()=>CurrentStep=1; public string Name {set=>ProjectName=value;} public string? NameMessage=>NameError; public string Brief=>ProjectGoal;
 public Wizard(){CurrentStep=3;ProjectName="Project";ProjectGoal="Brief";}public Task Next()=>HandleContinue();public Task Retry()=>RetryEligibleUsersAsync();public Task Back()=>HandleBack();
}
sealed class FakeHttp:HttpMessageHandler{
 public const string Id="11111111-1111-4111-8111-111111111111";
 public HttpMethod? LastMethod;public string LastPath="";public bool LastHasContent;public Func<HttpRequestMessage,HttpResponseMessage>? Override;
 public string[] ServerViews=Array.Empty<string>();public string[] ServerTypes=new[]{"TASK","BUG"};
 public List<string> Bodies=new();public int Creates,Failure;public bool Owner=true;public bool FailEligible,FailPermissions,InvalidCreation;
 protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage r,CancellationToken ct){
  LastMethod=r.Method;LastPath=r.RequestUri!.PathAndQuery;LastHasContent=r.Content is not null;
  var path=r.RequestUri!.PathAndQuery;if(r.Content is not null)Bodies.Add(await r.Content.ReadAsStringAsync(ct));
  var creating=r.Method==HttpMethod.Post&&r.RequestUri.AbsolutePath.EndsWith("/projects");if(creating)Creates++;
  if(Override is not null)return Override(r);
  if(Failure>0)return new((HttpStatusCode)Failure){Content=new StringContent("{}")};
  if(FailEligible&&path.Contains("eligible-users")||FailPermissions&&path.Contains("permissions/me"))return new(HttpStatusCode.ServiceUnavailable);
  if(creating&&InvalidCreation)return new(HttpStatusCode.Created){Content=new StringContent("invalid-json")};
  var perm=new{role="MANAGER",isOwner=Owner,actions=Enum.GetNames<ProjectAction>(),configuration=new{enabledViews=ServerViews,enabledWorkTypes=ServerTypes}};
  object data;
  if(path.Contains("permissions/me"))data=perm;
  else if(path.Contains("eligible-users"))data=new{content=new[]{new{id="member",displayName="Member"}},totalElements=1};
  else if(path.Contains("members"))data=new{content=new[]{new{userId="member",displayName="Member",role="MEMBER"}},totalElements=1};
  else if(r.Method==HttpMethod.Get&&r.RequestUri.AbsolutePath.EndsWith("/projects"))data=new{content=new[]{new{id=Id,name="Project",role="MANAGER",status="ACTIVE"}},totalElements=path.Contains("page=0")?2:1};
  else if(path.Contains("/configuration"))data=new{enabledViews=ServerViews,enabledWorkTypes=ServerTypes};
  else data=new{id=Id,name="Project",methodology="SIMPLE_TASKING",status="ACTIVE",permissions=perm};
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
