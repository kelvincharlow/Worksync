package com.eclectics.worksync.projects.service;

import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.entity.ProjectRole;
import com.eclectics.worksync.projects.exception.*;
import com.eclectics.worksync.projects.repository.*;
import com.eclectics.worksync.users.service.UserDirectoryService;
import com.eclectics.worksync.users.exception.UserNotFoundException;
import jakarta.persistence.EntityManager;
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
    public ProjectArchiveService(ProjectRepository projects,ProjectMemberRepository members,ProjectAccessService access,
            UserDirectoryService users,EntityManager em){
        this.projects=projects;this.members=members;this.access=access;this.users=users;this.em=em;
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
        // Recalculate after the transition: a pre-archive snapshot would advertise writes.
        return ProjectResponse.from(saved,ProjectPermissionsResponse.from(access.getMemberAccess(projectId,actorId),ProjectConfigurationResponse.from(saved)));
    }
}
