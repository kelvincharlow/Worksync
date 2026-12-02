package com.eclectics.worksync.projects.dto;
import java.util.UUID;
import com.eclectics.worksync.projects.entity.*;
public record ProjectPreferenceResponse(UUID projectId,UUID userId,ProjectPreferenceFields preferences,
 PreferenceView effectiveView,PreferenceLandingPage effectiveLandingPage) {
 public static ProjectPreferenceResponse from(UUID projectId,UUID userId,ProjectWorkspacePreference saved){
  // LIST/BOARD and responsibility overview pages are not yet usable. Retain saved choices.
  // Revisit here when frontend readiness and configuration enforcement are jointly approved.
  return new ProjectPreferenceResponse(projectId,userId,saved.fields(),PreferenceView.PLANNING,PreferenceLandingPage.PLANNING);
 }
 public static ProjectPreferenceResponse resolve(UUID projectId,UUID userId,ProjectWorkspacePreference saved,
        Project project,ProjectMember member,boolean stored){
  var fields=saved.fields(); var view=fields.preferredView();
  if(view!=PreferenceView.PLANNING&&!project.getEnabledViews().contains(ProjectOptionalView.valueOf(view.name())))view=PreferenceView.PLANNING;
  var overview=switch(member.getResponsibility()){
   case TECHNICAL_LEAD->PreferenceLandingPage.TECHNICAL_OVERVIEW;
   case DEVELOPER->PreferenceLandingPage.DEVELOPMENT_OVERVIEW;
   case QA_TESTER->PreferenceLandingPage.TESTING_OVERVIEW;
  };
  var landing=stored?fields.landingPage():overview;
  if((landing==PreferenceLandingPage.LIST||landing==PreferenceLandingPage.BOARD)
      &&!project.getEnabledViews().contains(ProjectOptionalView.valueOf(landing.name())))landing=PreferenceLandingPage.PLANNING;
  if((landing==PreferenceLandingPage.TECHNICAL_OVERVIEW||landing==PreferenceLandingPage.DEVELOPMENT_OVERVIEW||landing==PreferenceLandingPage.TESTING_OVERVIEW)
      &&landing!=overview)landing=PreferenceLandingPage.PLANNING;
  return new ProjectPreferenceResponse(projectId,userId,fields,view,landing);
 }
}
