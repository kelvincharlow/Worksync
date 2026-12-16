package com.eclectics.worksync.projects.service;

import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.entity.ProjectRole;
import com.eclectics.worksync.projects.entity.ProjectStatus;
import com.eclectics.worksync.projects.exception.*;
import com.eclectics.worksync.projects.repository.*;
import com.eclectics.worksync.projects.authorization.AuthorizationPolicyStore;
import com.eclectics.worksync.users.service.UserDirectoryService;
import com.eclectics.worksync.users.service.UserService;
import com.eclectics.worksync.users.exception.AdministratorAccessDeniedException;
import com.eclectics.worksync.users.exception.UserNotFoundException;
import jakarta.persistence.EntityManager;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ProjectArchiveService {
    private final ProjectRepository projects;
    private final ProjectMemberRepository members;
    private final ProjectAccessService access;
    private final UserDirectoryService users;
    private final EntityManager em;
    private final AuthorizationPolicyStore governance;
    private final UserService usersService;
    public ProjectArchiveService(ProjectRepository projects,ProjectMemberRepository members,ProjectAccessService access,
            UserDirectoryService users,EntityManager em,AuthorizationPolicyStore governance,UserService usersService){
        this.projects=projects;this.members=members;this.access=access;this.users=users;this.em=em;
        this.governance=governance;this.usersService=usersService;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public ProjectResponse archive(UUID projectId,UUID actorId){
        // Keep V7's lifecycle lock ahead of all Projects locks, and hold both through outer commit.
        try{users.lockActiveActorForMembershipWrite(actorId);}catch(UserNotFoundException inactive){throw new ProjectAccessDeniedException();}
        var project=projects.lockById(projectId).orElseThrow(ProjectNotFoundException::new);
        em.refresh(project);
        var membership=members.findByProjectIdAndUserId(projectId,actorId).orElseThrow(ProjectNotFoundException::new);
        em.refresh(membership);
        ProjectMemberAccess actor;
        try{actor=access.getMemberAccess(projectId,actorId);}catch(ProjectAccessDeniedException hidden){throw new ProjectNotFoundException();}
        if(!actor.isOwner() || actor.role()!=ProjectRole.MANAGER)throw new ProjectAccessDeniedException();
        project.archive();
        var saved=projects.saveAndFlush(project);
        governance.audit(projectId, actorId, "PROJECT_ARCHIVED", projectId.toString(),
                Map.of("status","ACTIVE"), Map.of("status","ARCHIVED"),
                "Protected Owner archived the active project");
        // Recalculate after the transition: a pre-archive snapshot would advertise writes.
        return ProjectResponse.from(saved,access.permissions(access.getMemberAccess(projectId,actorId),ProjectConfigurationResponse.from(saved)));
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public ProjectOwnershipResponse archiveOverride(UUID projectId, UUID actorId, AdminArchiveOverrideRequest request) {
        Objects.requireNonNull(request,"Request required");
        validateOverride(request);
        try{users.lockActiveActorForMembershipWrite(actorId);}catch(UserNotFoundException inactive){throw new ProjectAccessDeniedException();}
        try{usersService.requireAdministratorForWrite(actorId);}catch(AdministratorAccessDeniedException unauthorized){throw new ProjectAccessDeniedException();}
        var project=projects.lockById(projectId).orElseThrow(ProjectNotFoundException::new);
        em.refresh(project);
        if(project.getStatus()!=ProjectStatus.ACTIVE)throw new ProjectArchivedException();
        project.archive();
        var saved=projects.saveAndFlush(project);
        governance.audit(projectId, actorId, "PROJECT_ARCHIVE_OVERRIDDEN", projectId.toString(),
                Map.of("status","ACTIVE","ownerUserId",saved.getOwnerUserId()==null?"null":saved.getOwnerUserId().toString()),
                Map.of("status","ARCHIVED","ownerUserId",saved.getOwnerUserId()==null?"null":saved.getOwnerUserId().toString()),
                request.reasonCode()+": "+request.justification().trim()
                        +(request.reference()==null||request.reference().isBlank()?"":" ["+request.reference().trim()+"]"));
        return ProjectOwnershipResponse.from(saved);
    }

    private void validateOverride(AdminArchiveOverrideRequest request) {
        if(request.reasonCode()==null||request.justification()==null
                ||request.justification().trim().length()<20||request.justification().trim().length()>1000)
            throw new IllegalArgumentException("Invalid archive override request");
        if(!java.util.Set.of("LEGAL_REGULATORY","SECURITY_ABUSE","OWNER_UNAVAILABLE").contains(request.reasonCode()))
            throw new IllegalArgumentException("Invalid archive override reason");
        boolean referenceRequired="LEGAL_REGULATORY".equals(request.reasonCode())||"SECURITY_ABUSE".equals(request.reasonCode());
        if(referenceRequired&&(request.reference()==null||request.reference().isBlank()))
            throw new IllegalArgumentException("Archive override reference required");
        if(request.reference()!=null&&!request.reference().isBlank()
                &&!request.reference().matches("[A-Za-z0-9][A-Za-z0-9._:/-]{2,99}"))
            throw new IllegalArgumentException("Invalid archive override reference");
    }
}
