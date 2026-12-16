namespace Worksync.Frontend.Models.Projects.Api;

public sealed record CreationAuthorization(string Id,string Mode,string Extent,string Status,DateTimeOffset ExpiresAt,long Revision);
public sealed record CreationReceipt(string ReceiptId,string ProjectId,string Status,string Mode,string OwnerAssignment,string OperatorAssignment,long SetupRevision,string PermittedNextAction);
public sealed class PendingProjectRequest
{
    public string CreationAuthorizationId {get;set;}="";
    public string Name {get;set;}="";
    public string? Description {get;set;}
    public string? Requirements {get;set;}
    public string? Scope {get;set;}
    public string? Deliverables {get;set;}
    public string? SuccessCriteria {get;set;}
    public DateOnly? StartDate {get;set;}
    public DateOnly? DueDate {get;set;}
}
public sealed class ProjectSetupResponse
{
    public string ProjectId {get;set;}="";
    public string Status {get;set;}="";
    public long SetupRevision {get;set;}
    public string CreationMode {get;set;}="";
    public string? OwnerUserId {get;set;}
    public string? OperatorUserId {get;set;}
    public long AssignmentGeneration {get;set;}
    public string OwnerAssignment {get;set;}="";
    public string OperatorAssignment {get;set;}="";
    public string Name {get;set;}="";
    public string? Description {get;set;}
    public string? Requirements {get;set;}
    public string? Scope {get;set;}
    public string? Deliverables {get;set;}
    public string? SuccessCriteria {get;set;}
    public DateOnly? StartDate {get;set;}
    public DateOnly? DueDate {get;set;}
    public string Methodology {get;set;}="SIMPLE_TASKING";
    public bool MethodologyConfirmed {get;set;}
    public bool ConfigurationConfirmed {get;set;}
    public List<string> EnabledViews {get;set;}=[];
    public List<string> EnabledWorkTypes {get;set;}=[];
    public List<SetupMember> Members {get;set;}=[];
    public List<string> CompletedSteps {get;set;}=[];
    public List<string> AllowedActions {get;set;}=[];
    public bool Can(string action)=>Status=="PENDING_SETUP" && AllowedActions.Contains(action,StringComparer.Ordinal);
    public int ResumeStep => !CompletedSteps.Contains("METHODOLOGY") ? 2 : !CompletedSteps.Contains("CONFIGURATION") ? 3 : 4;
}
public sealed record SetupMember(string UserId,string DisplayName,string Role,string? Responsibility,bool Owner);
public sealed record SetupAssignment(string ProjectId,string Name,string Status,long SetupRevision,string OwnerAssignment);
public sealed class SetupAssignmentPage {public List<SetupAssignment> Content {get;set;}=[]; public long TotalElements {get;set;}}
public sealed record SetupHttpResult<T>(Worksync.Frontend.Services.ApiResult<T> Result,string? ETag,bool Replayed=false);
