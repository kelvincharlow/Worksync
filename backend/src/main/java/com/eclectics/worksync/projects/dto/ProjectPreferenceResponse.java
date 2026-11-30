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
}
