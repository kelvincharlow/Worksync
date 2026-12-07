package com.eclectics.worksync.projects.entity;
import jakarta.persistence.*;
import java.time.Instant;
import com.eclectics.worksync.projects.dto.*;
@Entity @Table(name="project_workspace_preferences")
public class ProjectWorkspacePreference {
 @EmbeddedId private ProjectPreferenceId id;
 @Enumerated(EnumType.STRING) @Column(name="preferred_view",nullable=false,length=16) private PreferenceView preferredView=PreferenceView.PLANNING;
 @Enumerated(EnumType.STRING) @Column(name="landing_page",nullable=false,length=32) private PreferenceLandingPage landingPage=PreferenceLandingPage.PLANNING;
 @Enumerated(EnumType.STRING) @Column(name="filter_type",length=16) private PreferenceWorkType type;
 @Enumerated(EnumType.STRING) @Column(name="filter_status",length=32) private PreferenceWorkStatus status;
 @Enumerated(EnumType.STRING) @Column(name="filter_bug_status",length=32) private PreferenceBugStatus bugStatus;
 @Enumerated(EnumType.STRING) @Column(name="filter_priority",length=16) private PreferencePriority priority;
 @Column(name="filter_assigned_to_me") private Boolean assignedToMe;
 @Enumerated(EnumType.STRING) @Column(nullable=false,length=32) private PreferenceSort sort=PreferenceSort.CREATED_AT_DESC;
 @Enumerated(EnumType.STRING) @Column(name="group_by",nullable=false,length=16) private PreferenceGroup groupBy=PreferenceGroup.NONE;
 @Enumerated(EnumType.STRING) @Column(name="card_palette",nullable=false,length=16) private PreferenceCardPalette cardPalette=PreferenceCardPalette.DEFAULT;
 @Enumerated(EnumType.STRING) @Column(name="density",nullable=false,length=16) private PreferenceDensity density=PreferenceDensity.COMPACT;
 @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
 @Column(name="updated_at",nullable=false) private Instant updatedAt;
 protected ProjectWorkspacePreference() { }
 public ProjectWorkspacePreference(ProjectPreferenceId id){this.id=id;}
 public ProjectPreferenceFields fields(){return new ProjectPreferenceFields(preferredView,landingPage,new ProjectPreferenceFilters(type,status,bugStatus,priority,assignedToMe),sort,groupBy,cardPalette,density);}
 public void apply(UpdateProjectPreferenceRequest patch){
  if(patch.cardPalette()!=null)cardPalette=patch.cardPalette();
  if(patch.density()!=null)density=patch.density();
  if(patch.preferredView()!=null)preferredView=patch.preferredView();
  if(patch.landingPage()!=null)landingPage=patch.landingPage();
  if(patch.sort()!=null)sort=patch.sort();
  if(patch.groupBy()!=null)groupBy=patch.groupBy();
  if(patch.filters()!=null){var f=patch.filters();type=f.type();status=f.status();bugStatus=f.bugStatus();priority=f.priority();assignedToMe=f.assignedToMe();}
 }
 public void initializeMemberLanding(ProjectResponsibility responsibility){landingPage=switch(responsibility){case TECHNICAL_LEAD->PreferenceLandingPage.TECHNICAL_OVERVIEW;case DEVELOPER->PreferenceLandingPage.DEVELOPMENT_OVERVIEW;case QA_TESTER->PreferenceLandingPage.TESTING_OVERVIEW;};}
 @PrePersist void insert(){createdAt=updatedAt=Instant.now();}
 @PreUpdate void update(){updatedAt=Instant.now();}
}
