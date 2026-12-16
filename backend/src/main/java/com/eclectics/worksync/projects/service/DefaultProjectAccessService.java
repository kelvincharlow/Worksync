package com.eclectics.worksync.projects.service;

import com.eclectics.worksync.projects.dto.ProjectMemberAccess;
import com.eclectics.worksync.projects.entity.*;
import com.eclectics.worksync.projects.exception.*;
import com.eclectics.worksync.projects.repository.*;
import com.eclectics.worksync.users.entity.AccountStatus;
import com.eclectics.worksync.users.exception.UserNotFoundException;
import com.eclectics.worksync.users.service.UserService;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class DefaultProjectAccessService implements ProjectAccessService {
    @org.springframework.beans.factory.annotation.Autowired(required=false) private com.eclectics.worksync.projects.authorization.DynamicAuthorizationService dynamic;
    private final ProjectRepository projects;
    private final ProjectMemberRepository members;
    private final UserService users;
    @org.springframework.beans.factory.annotation.Autowired private com.eclectics.worksync.users.service.UserDirectoryService directory;
    @jakarta.persistence.PersistenceContext private jakarta.persistence.EntityManager em;
    public DefaultProjectAccessService(ProjectRepository projects, ProjectMemberRepository members, UserService users) {
        this.projects = projects; this.members = members; this.users = users;
    }
    @Override
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY,
        isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED, readOnly=false)
    public void lockForMutation(UUID projectId, UUID actorId, ProjectAction action, String creationType) {
        // V7's lifecycle lock serializes account changes for actor AND assignment targets.
        try { directory.lockActiveActorForMembershipWrite(actorId); }
        catch(UserNotFoundException unavailable) { throw new ProjectAccessDeniedException(); }
        Project project=projects.lockById(projectId).orElseThrow(ProjectNotFoundException::new);
        em.refresh(project);
        ProjectMember member=members.findByProjectIdAndUserId(projectId,actorId).orElseThrow(ProjectNotFoundException::new);
        em.refresh(member);
        requireAction(projectId,actorId,action);
        requireWritable(projectId);
        if(creationType!=null && !project.getEnabledWorkTypes().contains(ProjectWorkType.valueOf(creationType)))
            throw new ProjectFeatureDisabledException();
    }
    @Override
    public ProjectMemberAccess getMemberAccess(UUID projectId, UUID actorUserId) {
        Project project = requireProject(projectId);
        requireActive(actorUserId);
        // Constructor projection is authoritative even if an older membership entity is already managed.
        var member=members.findCurrentAccess(projectId,actorUserId).orElseThrow(ProjectAccessDeniedException::new);
        if(member.role()==null || (member.role()==ProjectRole.MEMBER ? member.responsibility()==null : member.responsibility()!=null))throw new ProjectAccessDeniedException();
        if(member.isOwner() && member.role()!=ProjectRole.MANAGER)throw new ProjectAccessDeniedException();
        return member;
    }
    @Override
    public void requireAction(UUID projectId, UUID actorUserId, ProjectAction action) {
        Objects.requireNonNull(action, "action is required");
        ProjectMemberAccess member = getMemberAccess(projectId, actorUserId);
        if ((member.projectStatus()==ProjectStatus.PENDING_SETUP||member.projectStatus()==ProjectStatus.CANCELLED)
                && !com.eclectics.worksync.projects.authorization.ProjectAuthorization.isSafeLifecycleRead(action))
            throw new com.eclectics.worksync.projects.exception.ProjectNotActiveException();
        boolean allowed = dynamic==null ? com.eclectics.worksync.projects.authorization.ProjectAuthorization.eligible(member, action) : dynamic.eligible(member,action);
        if (!allowed) throw new ProjectAccessDeniedException();
        if (action != ProjectAction.VIEW_DELIVERY && action != ProjectAction.VIEW_INTERNAL_WORK
                && !ProjectCapabilities.isRead(action) && member.projectStatus() == ProjectStatus.ARCHIVED) throw new ProjectArchivedException();
    }
    @Override
    public java.util.Set<ProjectAction> availableActions(ProjectMemberAccess member,java.util.Set<ProjectWorkType> types) {
        return dynamic==null?ProjectCapabilities.availableActions(member.role(),member.responsibility(),member.isOwner(),member.projectStatus(),types):dynamic.advertised(member,types);
    }
    @Override
    public void requireScopedAction(UUID project,UUID actor,ProjectAction action,
            com.eclectics.worksync.projects.authorization.PermissionScope scope,
            com.eclectics.worksync.projects.authorization.PermissionAuthority authority,
            com.eclectics.worksync.projects.authorization.ProjectPermissionContext context) {
        if(dynamic==null){ProjectAccessService.super.requireScopedAction(project,actor,action,scope,authority,context);return;}
        requireAction(project,actor,action);
        if(!dynamic.permits(getMemberAccess(project,actor),action,scope,authority,context))throw new ProjectAccessDeniedException();
    }
    @Override
    public void requireWritable(UUID projectId) {
        ProjectStatus status=requireProject(projectId).getStatus();
        if(status==ProjectStatus.ARCHIVED)throw new ProjectArchivedException();
        if(status!=ProjectStatus.ACTIVE)throw new com.eclectics.worksync.projects.exception.ProjectNotActiveException();
    }
    @Override
    public void requireAssignableMember(UUID projectId, UUID targetUserId) {
        requireWritable(projectId);
        ProjectMemberAccess member = getMemberAccess(projectId, targetUserId);
        if (member.role() == ProjectRole.VIEWER) throw new InvalidProjectMembershipException();
    }
    @Override
    public void requireEligibleVerifier(UUID projectId, UUID fixerUserId, UUID verifierUserId) {
        Objects.requireNonNull(fixerUserId, "fixerUserId is required");
        if (fixerUserId.equals(verifierUserId)) throw new InvalidProjectMembershipException();
        requireAssignableMember(projectId, verifierUserId);
        // M3 must pass the real attempt's fixer/submitter, and validate designation and state atomically.
    }
    private Project requireProject(UUID projectId) {
        return projects.findById(Objects.requireNonNull(projectId, "projectId is required"))
                .orElseThrow(ProjectNotFoundException::new);
    }
    private void requireActive(UUID userId) {
        Objects.requireNonNull(userId, "userId is required");
        // Scalar Users lookup avoids stale managed User entities in a joined transaction.
        if(directory.findActive(userId).isEmpty())throw new ProjectAccessDeniedException();
    }
}
