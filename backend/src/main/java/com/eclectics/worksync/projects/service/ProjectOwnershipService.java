package com.eclectics.worksync.projects.service;

import com.eclectics.worksync.projects.dto.ProjectOwnershipResponse;
import com.eclectics.worksync.projects.dto.TransferOwnershipRequest;
import com.eclectics.worksync.projects.authorization.ProjectSetupStore;
import com.eclectics.worksync.projects.authorization.AuthorizationPolicyStore;
import com.eclectics.worksync.projects.entity.Project;
import com.eclectics.worksync.projects.entity.ProjectRole;
import com.eclectics.worksync.projects.entity.ProjectStatus;
import com.eclectics.worksync.projects.exception.ProjectAccessDeniedException;
import com.eclectics.worksync.projects.exception.ProjectArchivedException;
import com.eclectics.worksync.projects.exception.ProjectNotActiveException;
import com.eclectics.worksync.projects.exception.ProjectNotFoundException;
import com.eclectics.worksync.projects.exception.ProjectOwnershipConflictException;
import com.eclectics.worksync.projects.repository.ProjectMemberRepository;
import com.eclectics.worksync.projects.repository.ProjectRepository;
import com.eclectics.worksync.users.exception.AdministratorAccessDeniedException;
import com.eclectics.worksync.users.exception.UserNotFoundException;
import com.eclectics.worksync.users.service.UserDirectoryService;
import com.eclectics.worksync.users.service.UserService;
import jakarta.persistence.EntityManager;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProjectOwnershipService {
    private final ProjectRepository projects;
    private final ProjectMemberRepository members;
    private final ProjectSetupStore setups;
    private final UserDirectoryService directory;
    private final UserService users;
    private final EntityManager entityManager;
    private final Validator validator;
    private final AuthorizationPolicyStore governance;

    public ProjectOwnershipService(ProjectRepository projects, ProjectMemberRepository members,
            ProjectSetupStore setups, UserDirectoryService directory, UserService users,
            EntityManager entityManager, Validator validator, AuthorizationPolicyStore governance) {
        this.projects = projects;
        this.members = members;
        this.setups = setups;
        this.directory = directory;
        this.users = users;
        this.entityManager = entityManager;
        this.validator = validator;
        this.governance = governance;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectOwnershipResponse transfer(UUID projectId, UUID actorId, TransferOwnershipRequest request) {
        validate(request);
        Project project = lockProject(projectId, actorId);
        requireActive(project);
        UUID targetId = request.newOwnerUserId();
        if (targetId.equals(project.getOwnerUserId())) throw new ProjectOwnershipConflictException();
        requireActiveManager(projectId, targetId);
        UUID beforeOwner = project.getOwnerUserId();
        project.transferOwnership(targetId);
        ProjectOwnershipResponse response = ProjectOwnershipResponse.from(projects.saveAndFlush(project));
        governance.audit(projectId, actorId, "PROJECT_OWNERSHIP_TRANSFERRED", targetId.toString(),
                Map.of("ownerUserId", beforeOwner.toString()),
                Map.of("ownerUserId", targetId.toString()), request.reason().trim());
        return response;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectOwnershipResponse appoint(UUID projectId, UUID actorId, TransferOwnershipRequest request) {
        validate(request);
        Project project = lockProject(projectId, actorId);
        if (project.getOwnerUserId() != null
                || (project.getStatus() != ProjectStatus.PENDING_SETUP && project.getStatus() != ProjectStatus.CANCELLED)) {
            throw new ProjectOwnershipConflictException();
        }
        var setup = project.getStatus() == ProjectStatus.PENDING_SETUP ? setups.lock(projectId) : java.util.Optional.<ProjectSetupStore.Setup>empty();
        UUID targetId = request.newOwnerUserId();
        requireActiveManager(projectId, targetId);
        project.appointOwner(targetId);
        ProjectOwnershipResponse response = ProjectOwnershipResponse.from(projects.saveAndFlush(project));
        setup.ifPresent(state -> setups.incrementRevision(projectId, state.revision()).orElseThrow());
        governance.audit(projectId, actorId, "PROJECT_OWNER_APPOINTED", targetId.toString(),
                Map.of("ownerUserId", "null"),
                Map.of("ownerUserId", targetId.toString()), request.reason().trim());
        return response;
    }

    private void validate(TransferOwnershipRequest request) {
        Objects.requireNonNull(request, "Request required");
        var violations = validator.validate(request);
        if (!violations.isEmpty()) throw new ConstraintViolationException(violations);
    }

    private Project lockProject(UUID projectId, UUID actorId) {
        try {
            directory.lockActiveActorForMembershipWrite(actorId);
        } catch (UserNotFoundException inactive) {
            throw new ProjectAccessDeniedException();
        }
        try {
            users.requireAdministratorForWrite(actorId);
        } catch (AdministratorAccessDeniedException unauthorized) {
            throw new ProjectAccessDeniedException();
        }
        Project project = projects.lockById(projectId).orElseThrow(ProjectNotFoundException::new);
        entityManager.refresh(project);
        return project;
    }

    private void requireActiveManager(UUID projectId, UUID targetId) {
        var locked = members.lockParticipants(projectId, List.of(targetId));
        locked.forEach(entityManager::refresh);
        if (locked.size() != 1 || locked.getFirst().getRole() != ProjectRole.MANAGER
                || directory.findActive(targetId).isEmpty()) {
            throw new ProjectOwnershipConflictException();
        }
    }

    private static void requireActive(Project project) {
        if (project.getStatus() == ProjectStatus.ARCHIVED) throw new ProjectArchivedException();
        if (project.getStatus() != ProjectStatus.ACTIVE) throw new ProjectNotActiveException();
    }
}
