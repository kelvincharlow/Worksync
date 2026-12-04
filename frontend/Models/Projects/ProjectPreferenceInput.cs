using Worksync.Frontend.Models.Projects.Api;

namespace Worksync.Frontend.Models.Projects;

public sealed class ProjectPreferenceInput
{
    public string View { get; set; } = "PLANNING";
    public string Landing { get; set; } = "PLANNING";
    public string Type { get; set; } = "";
    public string Status { get; set; } = "";
    public string BugStatus { get; set; } = "";
    public string Priority { get; set; } = "";
    public string Sort { get; set; } = "CREATED_AT_DESC";
    public string Group { get; set; } = "NONE";
    public bool Mine { get; set; }
    public string? ValidationError => Status != "" && (BugStatus != "" || Type == "BUG")
        ? "Ordinary status cannot be combined with Bug status or the Bug work type. Clear the ordinary status or choose an ordinary work type."
        : BugStatus != "" && Type is not ("" or "BUG")
            ? "Bug status requires Any or Bug as the work type. Clear Bug status or change the work type."
            : null;

    public static ProjectPreferenceInput From(ProjectPreferenceApiResponse response)
    {
        var p = response.Preferences;
        return new() { View=p.PreferredView, Landing=p.LandingPage, Type=p.Filters.Type??"", Status=p.Filters.Status??"",
            BugStatus=p.Filters.BugStatus??"", Priority=p.Filters.Priority??"", Mine=p.Filters.AssignedToMe==true, Sort=p.Sort, Group=p.GroupBy };
    }

    public object ToPatch()
    {
        if (ValidationError is { } error) throw new InvalidOperationException(error);
        var filters = new Dictionary<string,object>();
        if (Type != "") filters["type"]=Type;
        if (Status != "") filters["status"]=Status;
        if (BugStatus != "") filters["bugStatus"]=BugStatus;
        if (Priority != "") filters["priority"]=Priority;
        if (Mine) filters["assignedToMe"]=true;
        return new { preferredView=View, landingPage=Landing, filters, sort=Sort, groupBy=Group };
    }
}
