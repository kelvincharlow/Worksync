package com.eclectics.worksync.projects.service;

import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.entity.*;
import com.eclectics.worksync.projects.exception.*;
import com.eclectics.worksync.projects.repository.*;
import com.eclectics.worksync.users.exception.UserNotFoundException;
import com.eclectics.worksync.users.service.UserDirectoryService;
import com.eclectics.worksync.workitems.service.MembershipImpactService;
import jakarta.persistence.EntityManager;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class ProjectMembershipService {
    private final ProjectRepository projects;private final ProjectMemberRepository members;
    private final ProjectAccessService access;private final UserDirectoryService users;
    private final MembershipImpactService impact;private final EntityManager entities;
    public ProjectMembershipService(ProjectRepository projects,ProjectMemberRepository members,ProjectAccessService access,
            UserDirectoryService users,MembershipImpactService impact,EntityManager entities){
        this.projects=projects;this.members=members;this.access=access;this.users=users;this.impact=impact;this.entities=entities;
    }
    private record Locked(Project project,ProjectMember target) { }
    private Locked authorize(UUID projectId,UUID actor,UUID target,ProjectRole next) {
        try{users.lockActiveActorForMembershipWrite(actor);}catch(UserNotFoundException unavailable){throw new ProjectAccessDeniedException();}
        var project=projects.lockById(projectId).orElseThrow(ProjectNotFoundException::new);entities.refresh(project);
        ProjectMemberAccess current;
        try{current=access.getMemberAccess(projectId,actor);}catch(ProjectAccessDeniedException hidden){throw new ProjectNotFoundException();}
        if(project.getStatus()==ProjectStatus.ARCHIVED)throw new ProjectArchivedException();
        if(project.getStatus()!=ProjectStatus.ACTIVE)throw new com.eclectics.worksync.projects.exception.ProjectNotActiveException();
        var locked=members.lockParticipants(projectId,new HashSet<>(Arrays.asList(actor,target)));locked.forEach(entities::refresh);
        var member=locked.stream().filter(m->m.getUserId().equals(target)).findFirst().orElseThrow(ProjectNotFoundException::new);
        if((member.getRole()==ProjectRole.MANAGER || next==ProjectRole.MANAGER) && !current.isOwner())throw new ProjectAccessDeniedException();
        if(target.equals(project.getOwnerUserId()))throw new ProjectMembershipConflictException();
        return new Locked(project,member);
    }
    public ProjectMemberResponse update(UUID projectId,UUID actor,UUID userId,UpdateProjectMemberRequest request) {
        Objects.requireNonNull(request);request.validate();var locked=authorize(projectId,actor,userId,request.role());
        var user=users.findActive(userId).orElseThrow(ProjectMembershipConflictException::new);
        access.requireAction(projectId,actor,locked.target().getRole()==ProjectRole.MANAGER||request.role()==ProjectRole.MANAGER?ProjectAction.UPDATE_PROJECT_MANAGER:ProjectAction.UPDATE_PROJECT_MEMBER);
        var target=locked.target();
        if(target.getRole()!=request.role() || target.getResponsibility()!=request.responsibility()) {
            if(actor.equals(userId))throw new ProjectAccessDeniedException();
            boolean internal=request.role()!=ProjectRole.VIEWER;
            boolean structures=request.role()==ProjectRole.MANAGER || request.responsibility()==ProjectResponsibility.TECHNICAL_LEAD;
            boolean tasks=structures || request.responsibility()==ProjectResponsibility.DEVELOPER;
            if(impact.hasUnresolvedImpact(projectId,userId,new MembershipImpactService.Eligibility(internal,tasks,structures)))throw new ProjectMembershipImpactException();
            target.replaceRole(request.role(),request.responsibility());members.saveAndFlush(target);
        }
        return ProjectMemberResponse.from(target,user.displayName(),locked.project().getOwnerUserId());
    }
    public void remove(UUID projectId,UUID actor,UUID userId) {
        var locked=authorize(projectId,actor,userId,null);
        access.requireAction(projectId,actor,locked.target().getRole()==ProjectRole.MANAGER?ProjectAction.REMOVE_PROJECT_MANAGER:ProjectAction.REMOVE_PROJECT_MEMBER);
        if(impact.hasUnresolvedImpact(projectId,userId,new MembershipImpactService.Eligibility(false,false,false)))throw new ProjectMembershipImpactException();
        members.delete(locked.target());members.flush();
    }
}
