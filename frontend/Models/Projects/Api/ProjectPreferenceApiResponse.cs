namespace Worksync.Frontend.Models.Projects.Api;
public class ProjectPreferenceFieldsApi {
 public string CardPalette {get;set;}=""; public string Density {get;set;}="";
 public string PreferredView {get;set;}="PLANNING";public string LandingPage {get;set;}="PLANNING";
 public PreferenceFiltersApi Filters {get;set;}=new();public string Sort {get;set;}="CREATED_AT_DESC";public string GroupBy {get;set;}="NONE";
}
public class PreferenceFiltersApi {
 public string? Type {get;set;}public string? Status {get;set;}public string? BugStatus {get;set;}public string? Priority {get;set;}public bool? AssignedToMe {get;set;}
}
public class ProjectPreferenceApiResponse {
 public string ProjectId {get;set;}="";public string UserId {get;set;}="";
 public ProjectPreferenceFieldsApi Preferences {get;set;}=new();
 public string EffectiveView {get;set;}="PLANNING";public string EffectiveLandingPage {get;set;}="PLANNING";
}
