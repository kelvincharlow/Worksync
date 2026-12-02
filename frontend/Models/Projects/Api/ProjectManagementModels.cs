using System.ComponentModel.DataAnnotations;

namespace Worksync.Frontend.Models.Projects.Api;

public class ProjectDetailsInput
{
    [Required, StringLength(200)] public string Name { get; set; } = string.Empty;
    public string Description { get; set; } = string.Empty;
    public string Requirements { get; set; } = string.Empty;
    public string Scope { get; set; } = string.Empty;
    public string Deliverables { get; set; } = string.Empty;
    public string SuccessCriteria { get; set; } = string.Empty;
    public DateOnly? StartDate { get; set; }
    public DateOnly? DueDate { get; set; }

    public static ProjectDetailsInput From(ProjectResponse p) => new() {
        Name=p.Name, Description=p.Description??"", Requirements=p.Requirements??"", Scope=p.Scope??"",
        Deliverables=p.Deliverables??"", SuccessCriteria=p.SuccessCriteria??"", StartDate=p.StartDate, DueDate=p.DueDate
    };
    // Only supplied differences are patched. Null dates clear; unchanged fields are omitted.
    public Dictionary<string,object?> ChangesFrom(ProjectResponse p)
    {
        var changes=new Dictionary<string,object?>();
        void Text(string key,string next,string? old) {if(next!=(old??""))changes[key]=next;}
        Text("name",Name.Trim(),p.Name);Text("description",Description,p.Description);Text("requirements",Requirements,p.Requirements);
        Text("scope",Scope,p.Scope);Text("deliverables",Deliverables,p.Deliverables);Text("successCriteria",SuccessCriteria,p.SuccessCriteria);
        if(StartDate!=p.StartDate)changes["startDate"]=StartDate;
        if(DueDate!=p.DueDate)changes["dueDate"]=DueDate;
        return changes;
    }
    public bool DatesValid => !StartDate.HasValue || !DueDate.HasValue || StartDate<=DueDate;
}

public class MilestoneApiResponse
{
    public string Id {get;set;}="";
    public string ProjectId {get;set;}="";
    public string Title {get;set;}="";
    public DateOnly DueDate {get;set;}
    public string Status {get;set;}="PLANNED";
    public DateTimeOffset CreatedAt {get;set;}
    public DateTimeOffset UpdatedAt {get;set;}
}
public class MilestonePageApiResponse
{
    public List<MilestoneApiResponse> Content {get;set;}=new();
    public int Page {get;set;}
    public int Size {get;set;}
    public long TotalElements {get;set;}
}
public class MilestoneInput
{
    [Required, StringLength(200)] public string Title {get;set;}="";
    [Required] public DateOnly? DueDate {get;set;}
}
