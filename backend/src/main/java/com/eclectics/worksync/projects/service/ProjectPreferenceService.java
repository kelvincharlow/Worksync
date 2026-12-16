package com.eclectics.worksync.projects.service;
import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.entity.*;
import com.eclectics.worksync.projects.exception.*;
import com.eclectics.worksync.projects.repository.*;
import com.eclectics.worksync.users.service.UserDirectoryService;
import com.eclectics.worksync.users.exception.UserNotFoundException;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service @Transactional(readOnly=true)
public class ProjectPreferenceService {
 @org.springframework.beans.factory.annotation.Autowired private ProjectAccessService access;
 private final ProjectRepository projects;
 private final ProjectMemberRepository members;
 private final ProjectWorkspacePreferenceRepository preferences;
 private final UserDirectoryService users;
 private final EntityManager em;
 public ProjectPreferenceService(ProjectRepository projects,ProjectMemberRepository members,ProjectWorkspacePreferenceRepository preferences,UserDirectoryService users,EntityManager em){this.projects=projects;this.members=members;this.preferences=preferences;this.users=users;this.em=em;}
 private void authorize(UUID project,UUID actor){
  if(users.findActive(actor).isEmpty())throw new ProjectAccessDeniedException();
  var member=members.findByProjectIdAndUserId(project,actor).orElseThrow(ProjectNotFoundException::new);
  em.refresh(member);
  if(member.getRole()!=ProjectRole.MEMBER||!member.isRoleResponsibilityValid())throw new ProjectAccessDeniedException();
 }
 public ProjectPreferenceResponse get(UUID project,UUID actor){
  authorize(project,actor);access.requireAction(project,actor,ProjectAction.VIEW_PROJECT_PREFERENCES);
  var id=new ProjectPreferenceId(project,actor);
  var saved=preferences.findById(id).orElseGet(()->new ProjectWorkspacePreference(id));
  if(em.contains(saved))em.refresh(saved);
  return ProjectPreferenceResponse.resolve(project,actor,saved,projects.findById(project).orElseThrow(ProjectNotFoundException::new),
   members.findByProjectIdAndUserId(project,actor).orElseThrow(ProjectNotFoundException::new),em.contains(saved));
 }
 @Transactional(isolation=Isolation.READ_COMMITTED)
 public ProjectPreferenceResponse update(UUID projectId,UUID actor,UpdateProjectPreferenceRequest request){
  java.util.Objects.requireNonNull(request);
  try{users.lockActiveActorForMembershipWrite(actor);}catch(UserNotFoundException inactive){throw new ProjectAccessDeniedException();}
  var project=projects.lockById(projectId).orElseThrow(ProjectNotFoundException::new);em.refresh(project);
  authorize(projectId,actor);access.requireAction(projectId,actor,ProjectAction.UPDATE_PROJECT_PREFERENCES);
  if(project.getStatus()==ProjectStatus.ARCHIVED)throw new ProjectArchivedException();
  var id=new ProjectPreferenceId(projectId,actor);
  var saved=preferences.findById(id).orElse(null);
  if(saved==null){saved=new ProjectWorkspacePreference(id);
   // Creating appearance settings must not turn a role-default entry into Planning.
   if(request.landingPage()==null&&(request.cardPalette()!=null||request.density()!=null))
    saved.initializeMemberLanding(members.findByProjectIdAndUserId(projectId,actor).orElseThrow(ProjectNotFoundException::new).getResponsibility());
   em.persist(saved);}else em.refresh(saved);
  saved.apply(request);em.flush();
  return ProjectPreferenceResponse.resolve(projectId,actor,saved,project,
   members.findByProjectIdAndUserId(projectId,actor).orElseThrow(ProjectNotFoundException::new),true);
 }
}
