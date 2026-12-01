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
var backend=File.ReadAllText("backend/src/main/java/com/eclectics/worksync/projects/entity/ProjectAction.java");
var names=backend[(backend.IndexOf('{')+1)..backend.LastIndexOf('}')].Split(',',StringSplitOptions.TrimEntries|StringSplitOptions.RemoveEmptyEntries);
Check(names.Order().SequenceEqual(Enum.GetNames<ProjectAction>().Order()),"ProjectAction backend parity");
using var transport=new FakeHttp();using var http=new HttpClient(transport){BaseAddress=new("http://localhost/api/v1/")};
var api=new ProjectApiService(http,NullLogger<ProjectApiService>.Instance);
var create=await api.CreateProjectAsync(new(){Name="Project",Description="Complete brief",StartDate=new(2026,12,1)});
Check(create.IsSuccess&&create.Data!.Permissions.Actions.Contains(ProjectAction.VIEW_PROJECT),"Creation deserializes actual action names");
using(var payload=JsonDocument.Parse(transport.Bodies.Single()))Check(payload.RootElement.GetProperty("description").GetString()=="Complete brief"&&!payload.RootElement.TryGetProperty("ownerUserId",out _)&&!payload.RootElement.TryGetProperty("requirements",out _),"Full creation payload excludes owner manipulation");
Check((await api.GetProjectMembersAsync(FakeHttp.Id)).Data?.Count==1,"Paginated member response");
Check((await api.GetMyProjectsAsync()).Data?.Count==2,"Project selector reads all pages");
var auth=new AuthState(new MemoryJs());await auth.SetSessionAsync("test-access","test-refresh",900,new UserRecord{Id="actor",Role="USER",Status="ACTIVE"});
using var context=new ProjectContextState(auth);var loader=new ProjectWorkspaceContextLoader(api,context,auth);
Check((await loader.LoadAsync(FakeHttp.Id)).IsSuccess&&!context.ActiveConfiguration!.ListViewEnabled&&!context.ActiveConfiguration.BoardViewEnabled,"Empty configuration does not enable views");
transport.FailPermissions=true;context.ClearActiveProject();Check(!(await loader.LoadAsync(FakeHttp.Id,true)).IsSuccess&&!context.HasActiveProject,"Permissions failure stays closed");transport.FailPermissions=false;
Check(!context.CanCreateProjects,"Membership without PROJECT_CREATE does not authorize creation");
await auth.SetSessionAsync("test-access","test-refresh",900,new UserRecord{Id="actor",Role="ADMIN",Status="ACTIVE",Permissions=new(){"PROJECT_CREATE"}});Check(context.CanCreateProjects,"Explicit ADMIN grant follows backend contract");
transport.Creates=0;var wizard=new Wizard{Api=api,Loader=loader,Nav=new TestNav()};transport.FailEligible=true;await wizard.Next();Check(wizard.Step==4&&wizard.ProjectId==FakeHttp.Id&&transport.Creates==1,"Directory failure retains created project");transport.FailEligible=false;await wizard.Retry();Check(wizard.Available==1&&transport.Creates==1,"Directory retry never repeats creation");wizard.Back();await wizard.Next();Check(transport.Creates==1,"Back/Forward never repeats creation");
foreach(var status in new[]{400,401,403,404,409}){transport.Failure=status;var error=await api.GetMyProjectsAsync();Check(!error.IsSuccess&&error.StatusCode==status,"HTTP "+status+" preserved");}transport.Failure=0;
transport.Creates=0;transport.InvalidCreation=true;wizard=new(){Api=api,Loader=loader,Nav=new TestNav()};await wizard.Next();await wizard.Next();Check(transport.Creates==1,"Ambiguous success does not cause duplicate POST");
Console.WriteLine($"RESULT: {passed} passed, 0 failed");

sealed class Wizard:NewProject{
 public ProjectApiService Api{set=>ProjectApi=value;}public ProjectWorkspaceContextLoader Loader{set=>WorkspaceLoader=value;}public NavigationManager Nav{set=>Navigation=value;}
 public int Step=>CurrentStep;public string? ProjectId=>CreatedProjectId;public int Available=>ApprovedEmployees.Count;
 public Wizard(){CurrentStep=3;ProjectName="Project";ProjectGoal="Brief";}public Task Next()=>HandleContinue();public Task Retry()=>RetryEligibleUsersAsync();public void Back()=>HandleBack();
}
sealed class FakeHttp:HttpMessageHandler{
 public const string Id="11111111-1111-4111-8111-111111111111";
 public List<string> Bodies=new();public int Creates,Failure;public bool FailEligible,FailPermissions,InvalidCreation;
 protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage r,CancellationToken ct){
  var path=r.RequestUri!.PathAndQuery;if(r.Content is not null)Bodies.Add(await r.Content.ReadAsStringAsync(ct));
  var creating=r.Method==HttpMethod.Post&&r.RequestUri.AbsolutePath.EndsWith("/projects");if(creating)Creates++;
  if(Failure>0)return new((HttpStatusCode)Failure){Content=new StringContent("{}")};
  if(FailEligible&&path.Contains("eligible-users")||FailPermissions&&path.Contains("permissions/me"))return new(HttpStatusCode.ServiceUnavailable);
  if(creating&&InvalidCreation)return new(HttpStatusCode.Created){Content=new StringContent("invalid-json")};
  var perm=new{role="MANAGER",isOwner=true,actions=Enum.GetNames<ProjectAction>(),configuration=new{enabledViews=Array.Empty<string>(),enabledWorkTypes=Array.Empty<string>()}};
  object data;
  if(path.Contains("permissions/me"))data=perm;
  else if(path.Contains("eligible-users"))data=new{content=new[]{new{id="member",displayName="Member"}},totalElements=1};
  else if(path.Contains("members"))data=new{content=new[]{new{userId="member",displayName="Member",role="MEMBER"}},totalElements=1};
  else if(r.Method==HttpMethod.Get&&r.RequestUri.AbsolutePath.EndsWith("/projects"))data=new{content=new[]{new{id=Id,name="Project",role="MANAGER",status="ACTIVE"}},totalElements=path.Contains("page=0")?2:1};
  else data=new{id=Id,name="Project",status="ACTIVE",permissions=perm};
  return new(creating?HttpStatusCode.Created:HttpStatusCode.OK){Content=new StringContent(JsonSerializer.Serialize(data))};
 }
}
sealed class MemoryJs:IJSRuntime{public ValueTask<T> InvokeAsync<T>(string id,object?[]? args)=>ValueTask.FromResult(default(T)!);public ValueTask<T> InvokeAsync<T>(string id,CancellationToken ct,object?[]? args)=>InvokeAsync<T>(id,args);}
sealed class TestNav:NavigationManager{public TestNav(){Initialize("http://localhost/","http://localhost/");}protected override void NavigateToCore(string uri,bool forceLoad)=>Uri=ToAbsoluteUri(uri).ToString();}
