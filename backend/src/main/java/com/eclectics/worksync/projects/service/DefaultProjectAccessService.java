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
        if(project.getStatus()==ProjectStatus.ARCHIVED)throw new ProjectArchivedException();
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
        boolean manager = member.role() == ProjectRole.MANAGER;
        boolean lead = member.responsibility() == ProjectResponsibility.TECHNICAL_LEAD;
        boolean developer = member.responsibility() == ProjectResponsibility.DEVELOPER;
        boolean internal = member.role() != ProjectRole.VIEWER;
        boolean allowed = switch (action) {
            case UPDATE_PROJECT_MEMBER,UPDATE_PROJECT_MANAGER,REMOVE_PROJECT_MEMBER,REMOVE_PROJECT_MANAGER,VIEW_PROJECT,VIEW_PROJECT_TEAM,UPDATE_PROJECT_DETAILS,SELECT_ELIGIBLE_USERS,
                    ADD_PROJECT_MEMBER,ADD_PROJECT_MANAGER,TRANSFER_PROJECT_OWNERSHIP,VIEW_PROJECT_CONFIGURATION,UPDATE_PROJECT_CONFIGURATION,VIEW_PROJECT_MILESTONES,CREATE_PROJECT_MILESTONE,UPDATE_PROJECT_MILESTONE,ARCHIVE_PROJECT,VIEW_PROJECT_PREFERENCES,UPDATE_PROJECT_PREFERENCES -> ProjectCapabilities.roleAllows(member.role(),member.isOwner(),action);
            case VIEW_DELIVERY -> true;
            case VIEW_INTERNAL_WORK, REPORT_BUG -> internal;
            case CREATE_EPIC, CREATE_STORY, ASSIGN_WORK, TRIAGE_BUG, DESIGNATE_BUG_VERIFIER -> manager || lead;
            case CREATE_TASK -> manager || lead;
            case UPDATE_ASSIGNED_WORK -> manager || lead || developer;
            case VERIFY_DESIGNATED_BUG -> internal;
        };
        if (!allowed) throw new ProjectAccessDeniedException();
        if (action != ProjectAction.VIEW_DELIVERY && action != ProjectAction.VIEW_INTERNAL_WORK
                && !ProjectCapabilities.isRead(action) && member.projectStatus() == ProjectStatus.ARCHIVED) throw new ProjectArchivedException();
    }
    @Override
    public void requireWritable(UUID projectId) {
        if (requireProject(projectId).getStatus() == ProjectStatus.ARCHIVED) throw new ProjectArchivedException();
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
