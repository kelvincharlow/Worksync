package com.eclectics.worksync.projects.service;

import com.eclectics.worksync.projects.authorization.AuthorizationPolicyStore;
import com.eclectics.worksync.projects.authorization.ProjectCreationAuthorizationStore;
import com.eclectics.worksync.projects.authorization.ProjectSetupStore;
import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.entity.*;
import com.eclectics.worksync.projects.exception.ProjectCreationSetupException;
import com.eclectics.worksync.projects.repository.ProjectMemberRepository;
import com.eclectics.worksync.projects.repository.ProjectRepository;
import com.eclectics.worksync.users.dto.UserSelection;
import com.eclectics.worksync.users.exception.AdministratorAccessDeniedException;
import com.eclectics.worksync.users.exception.UserNotFoundException;
import com.eclectics.worksync.users.service.UserDirectoryService;
import com.eclectics.worksync.users.service.UserService;
import jakarta.persistence.EntityManager;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProjectCreationSetupService {
    public record CreationResult(ProjectCreationReceiptResponse receipt, boolean replayed) {
    }
    public record AuthorizationIssueResult(ProjectCreationAuthorizationResponse authorization, boolean replayed) {
    }
    public record SetupMemberResult(ProjectMemberResponse member, long setupRevision) {
    }

    private record LockedSetup(Project project, ProjectSetupStore.Setup setup) {
    }

    private final ProjectCreationAuthorizationStore authorizations;
    private final ProjectSetupStore setups;
    private final AuthorizationPolicyStore governance;
    private final ProjectRepository projects;
    private final ProjectMemberRepository members;
    private final UserDirectoryService directory;
    private final UserService users;
    private final EntityManager entities;
    private final Validator validator;

    public ProjectCreationSetupService(ProjectCreationAuthorizationStore authorizations, ProjectSetupStore setups,
            AuthorizationPolicyStore governance, ProjectRepository projects, ProjectMemberRepository members,
            UserDirectoryService directory, UserService users, EntityManager entities, Validator validator) {
        this.authorizations = authorizations;
        this.setups = setups;
        this.governance = governance;
        this.projects = projects;
        this.members = members;
        this.directory = directory;
        this.users = users;
        this.entities = entities;
        this.validator = validator;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AuthorizationIssueResult issueAuthorization(UUID actor, UUID target,
            UUID idempotencyKey, IssueProjectCreationAuthorizationRequest request) {
        validate(request);
        requireAdministrator(actor);
        ProjectCreationMode mode = enumValue(ProjectCreationMode.class, request.mode());
        ProjectCreationExtent extent = enumValue(ProjectCreationExtent.class, request.extent());
        String hash = fingerprint(mode.name(), extent.name(), request.expiresAt().toString(), request.reason());
        setups.lockIdempotency(actor, target, idempotencyKey, "authorization-issue");
        var existing = setups.authorizationIdempotency(actor, target, idempotencyKey);
        if (existing.isPresent()) {
            if (!sameHash(existing.get().requestHash(), hash)) {
                throw failure(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED_WITH_DIFFERENT_REQUEST",
                        "Idempotency key was already used with a different request");
            }
            return new AuthorizationIssueResult(existing.get().response(), true);
        }

        Instant now = Instant.now();
        if (!request.expiresAt().isAfter(now)) {
            throw failure(HttpStatus.BAD_REQUEST, "INVALID_CREATION_AUTHORIZATION_REQUEST",
                    "Authorization expiry must be in the future");
        }
        UserSelection recipient = directory.findActive(target).orElseThrow(() ->
                failure(HttpStatus.NOT_FOUND, "PROJECT_SETUP_ACCESS_DENIED", "Target user not found"));
        var authorization = authorizations.insert(recipient.id(), actor, mode, extent, request.expiresAt());
        var response = response(authorization, now);
        governance.audit(null, actor, "PROJECT_CREATION_AUTHORIZATION_ISSUED",
                authorization.id().toString(), null, response, request.reason());
        setups.insertAuthorizationIdempotency(actor, target, idempotencyKey, hash, authorization.id(), response);
        return new AuthorizationIssueResult(response, false);
    }

    @Transactional(readOnly = true)
    public List<ProjectCreationAuthorizationResponse> myAuthorizations(UUID actor) {
        if (directory.findActive(actor).isEmpty()) throw accessDenied();
        Instant now = Instant.now();
        return authorizations.listAvailableForUser(actor, now).stream().map(value -> response(value, now)).toList();
    }

    @Transactional(readOnly = true)
    public List<ProjectCreationAuthorizationResponse> authorizationHistory(UUID actor, UUID target) {
        requireAdministratorRead(actor);
        return authorizations.listForUser(target).stream()
                .map(value -> response(value, Instant.now()))
                .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectCreationAuthorizationResponse updateAuthorization(UUID actor, UUID id, long expectedRevision,
            PatchProjectCreationAuthorizationRequest request) {
        request.validate();
        requireAdministrator(actor);
        var authorization = authorizations.lock(id).orElseThrow(() ->
                failure(HttpStatus.NOT_FOUND, "CREATION_AUTHORIZATION_NOT_FOUND", "Authorization not found"));
        if (authorization.revision() != expectedRevision) throw revisionConflict("SETUP_REVISION_CONFLICT");
        if (authorization.revokedAt() != null) {
            throw failure(HttpStatus.CONFLICT, "CREATION_AUTHORIZATION_UNAVAILABLE", "Authorization is revoked");
        }
        if (authorization.consumedAt() != null && request.expiresAtPresent()) {
            throw failure(HttpStatus.CONFLICT, "CREATION_AUTHORIZATION_UNAVAILABLE", "Consumed authorization cannot be extended");
        }
        if (authorization.consumedAt() != null && request.revoke()) {
            throw failure(HttpStatus.CONFLICT, "CREATION_AUTHORIZATION_UNAVAILABLE", "Consumed authorization cannot be revoked");
        }
        if (request.expiresAtPresent() && !request.expiresAt().isAfter(Instant.now())) {
            throw failure(HttpStatus.BAD_REQUEST, "INVALID_CREATION_AUTHORIZATION_REQUEST",
                    "Authorization expiry must be in the future");
        }
        boolean expiryChanged = request.expiresAtPresent()
                && !request.expiresAt().equals(authorization.expiresAt());
        boolean revoke = request.revoke();
        if (!expiryChanged && !revoke) return response(authorization, Instant.now());
        var updated = authorizations.update(id, expectedRevision,
                expiryChanged ? request.expiresAt() : null, revoke).orElseThrow(() ->
                        revisionConflict("SETUP_REVISION_CONFLICT"));
        governance.audit(null, actor, revoke ? "PROJECT_CREATION_AUTHORIZATION_REVOKED"
                        : "PROJECT_CREATION_AUTHORIZATION_UPDATED",
                id.toString(), response(authorization, Instant.now()), response(updated, Instant.now()), request.reason());
        return response(updated, Instant.now());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreationResult createPending(UUID actor, UUID idempotencyKey, CreatePendingProjectRequest request) {
        validate(request);
        lockActor(actor);
        setups.lockIdempotency(actor, actor, idempotencyKey, "project-create");
        String hash = fingerprint(request.creationAuthorizationId().toString(), request.name(), request.description(),
                request.requirements(), request.scope(), request.deliverables(), request.successCriteria(),
                text(request.startDate()), text(request.dueDate()));
        var replay = setups.idempotency(actor, idempotencyKey);
        if (replay.isPresent()) {
            if (!sameHash(replay.get().requestHash(), hash)) {
                throw failure(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED_WITH_DIFFERENT_REQUEST",
                        "Idempotency key was already used with a different request");
            }
            return new CreationResult(replay.get().receipt(), true);
        }

        var authorization = authorizations.lock(request.creationAuthorizationId()).orElseThrow(() ->
                failure(HttpStatus.NOT_FOUND, "CREATION_AUTHORIZATION_NOT_FOUND", "Authorization not found"));
        if (!authorization.userId().equals(actor)) {
            throw failure(HttpStatus.NOT_FOUND, "CREATION_AUTHORIZATION_NOT_FOUND", "Authorization not found");
        }
        Instant now = Instant.now();
        if (!"ACTIVE".equals(authorization.status(now))) {
            throw failure(HttpStatus.CONFLICT, "CREATION_AUTHORIZATION_UNAVAILABLE", "Authorization is unavailable");
        }

        UUID operator = authorization.extent() == ProjectCreationExtent.FULL_SETUP ? actor : null;
        Project project = projects.saveAndFlush(Project.pendingSetup(actor, request.name(), request.description(),
                request.requirements(), request.scope(), request.deliverables(), request.successCriteria(),
                request.startDate(), request.dueDate(), ProjectMethodology.SIMPLE_TASKING));
        setups.insertSetup(project.getId(), authorization.id(), authorization.extent(), operator);
        if (authorization.mode() == ProjectCreationMode.ONE_TIME) {
            authorizations.consume(authorization.id(), authorization.revision(), project.getId(), now)
                    .orElseThrow(() -> failure(HttpStatus.CONFLICT, "CREATION_AUTHORIZATION_UNAVAILABLE",
                            "Authorization is unavailable"));
        }
        UUID receiptId = UUID.randomUUID();
        ProjectCreationReceiptResponse receipt = receipt(project.getId(), receiptId, authorization.extent(), 1);
        setups.insertIdempotency(actor, idempotencyKey, hash, receipt);
        governance.audit(project.getId(), actor, "PROJECT_CREATED_PENDING_SETUP", receiptId.toString(),
                null, receipt, "Authorized project creation");
        return new CreationResult(receipt, false);
    }

    @Transactional(readOnly = true)
    public ProjectCreationReceiptResponse creationReceipt(UUID actor, UUID projectId) {
        if (directory.findActive(actor).isEmpty()) throw accessDenied();
        var project = projects.findById(projectId).orElseThrow(() ->
                failure(HttpStatus.NOT_FOUND, "PROJECT_NOT_FOUND", "Project not found"));
        if (!project.getCreatorUserId().equals(actor) && !users.isCurrentActiveAdministrator(actor)) {
            throw failure(HttpStatus.NOT_FOUND, "PROJECT_NOT_FOUND", "Project not found");
        }
        var original = setups.receiptByProject(projectId).orElseThrow(() ->
                failure(HttpStatus.NOT_FOUND, "PROJECT_NOT_FOUND", "Project not found"));
        var state = setups.find(projectId).orElseThrow(ProjectCreationSetupService::hiddenProject);
        boolean pending = project.getStatus() == ProjectStatus.PENDING_SETUP;
        return new ProjectCreationReceiptResponse(original.receiptId(), projectId, project.getStatus().name(),
                original.mode(), project.getOwnerUserId() == null ? "AWAITING_ADMIN" : "ASSIGNED",
                !pending ? "EXPIRED" : state.operatorUserId() == null ? "AWAITING_ADMIN" : "ASSIGNED",
                state.revision(), !pending ? "NONE" : actor.equals(state.operatorUserId())
                        ? "CONTINUE_SETUP" : "WAIT_FOR_OPERATOR");
    }

    @Transactional(readOnly = true)
    public ProjectSetupAssignmentPageResponse assignments(UUID actor, int page, int size) {
        validatePage(page, size);
        if (directory.findActive(actor).isEmpty()) throw accessDenied();
        return ProjectSetupAssignmentPageResponse.from(setups.assignments(actor, page, size));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectSetupResponse getSetup(UUID actor, UUID projectId) {
        LockedSetup locked = lockProjectSetup(actor, projectId);
        boolean admin = users.isCurrentActiveAdministrator(actor);
        boolean owner = actor.equals(locked.project().getOwnerUserId());
        boolean operator = actor.equals(locked.setup().operatorUserId());
        if (!(operator || owner || admin)) {
            throw hiddenProject();
        }
        requirePending(locked.project());
        return setupResponse(locked.project(), locked.setup(), operator, admin, owner);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Page<UserSelection> eligibleUsers(UUID actor, UUID projectId, String search, int page, int size) {
        validatePage(page, size);
        LockedSetup locked = lockProjectSetup(actor, projectId);
        requireOperator(actor, locked);
        return directory.searchActiveNonMembers(projectId, search, PageRequest.of(page, size));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectSetupResponse updateBasics(UUID actor, UUID projectId, long expectedRevision,
            UpdatePendingProjectBasicsRequest request) {
        validate(request);
        LockedSetup locked = lockProjectSetup(actor, projectId);
        requireOperator(actor, locked);
        requireRevision(locked.setup(), expectedRevision);
        Project project = locked.project();
        boolean changed = !Objects.equals(project.getName(), request.name())
                || !Objects.equals(project.getDescription(), request.description())
                || !Objects.equals(project.getRequirements(), request.requirements())
                || !Objects.equals(project.getScope(), request.scope())
                || !Objects.equals(project.getDeliverables(), request.deliverables())
                || !Objects.equals(project.getSuccessCriteria(), request.successCriteria())
                || !Objects.equals(project.getStartDate(), request.startDate())
                || !Objects.equals(project.getDueDate(), request.dueDate());
        if (!changed) return setupResponse(project, locked.setup(), true, false, false);
        project.updateDetails(request.name(), request.description(), request.requirements(), request.scope(),
                request.deliverables(), request.successCriteria(), request.startDate(), request.dueDate());
        projects.saveAndFlush(project);
        var updated = bumpRevision(projectId, expectedRevision);
        return setupResponse(project, updated, true, false, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectSetupResponse confirmMethodology(UUID actor, UUID projectId, long expectedRevision,
            MethodologyConfirmationRequest request) {
        validate(request);
        LockedSetup locked = lockProjectSetup(actor, projectId);
        requireOperator(actor, locked);
        requireRevision(locked.setup(), expectedRevision);
        if (!ProjectMethodology.SIMPLE_TASKING.name().equals(request.methodology())) {
            throw failure(HttpStatus.CONFLICT, "SETUP_VALIDATION_FAILED",
                    "Only SIMPLE_TASKING is currently supported");
        }
        if (locked.setup().methodologyConfirmed()) return setupResponse(locked.project(), locked.setup(), true, false, false);
        var updated = setups.confirmMethodology(projectId, expectedRevision).orElseThrow(() ->
                revisionConflict("SETUP_REVISION_CONFLICT"));
        governance.audit(projectId, actor, "PROJECT_SETUP_METHODOLOGY_CONFIRMED", projectId.toString(),
                false, true, "Supported methodology confirmed");
        return setupResponse(locked.project(), updated, true, false, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectSetupResponse updateConfiguration(UUID actor, UUID projectId, long expectedRevision,
            ProjectSetupConfigurationRequest request) {
        request.validate();
        LockedSetup locked = lockProjectSetup(actor, projectId);
        requireOperator(actor, locked);
        requireRevision(locked.setup(), expectedRevision);
        Project project = locked.project();
        Set<ProjectOptionalView> oldViews = project.getEnabledViews();
        Set<ProjectWorkType> oldTypes = project.getEnabledWorkTypes();
        project.updateConfiguration(request.views(), request.workTypes());
        boolean changed = !oldViews.equals(project.getEnabledViews()) || !oldTypes.equals(project.getEnabledWorkTypes());
        if (!changed && locked.setup().configurationConfirmed()) {
            return setupResponse(project, locked.setup(), true, false, false);
        }
        projects.saveAndFlush(project);
        var updated = setups.confirmConfiguration(projectId, expectedRevision).orElseThrow(() ->
                revisionConflict("SETUP_REVISION_CONFLICT"));
        governance.audit(projectId, actor, "PROJECT_SETUP_CONFIGURATION_CONFIRMED", projectId.toString(),
                new ProjectConfigurationResponse(oldViews.stream().map(Enum::name).sorted().toList(),
                        oldTypes.stream().map(Enum::name).sorted().toList()),
                ProjectConfigurationResponse.from(project), "Setup configuration updated");
        return setupResponse(project, updated, true, false, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SetupMemberResult addSetupMember(UUID actor, UUID projectId, long expectedRevision,
            SetupMemberRequest request) {
        request.validate();
        LockedSetup locked = lockProjectSetup(actor, projectId);
        requireOperator(actor, locked);
        requireRevision(locked.setup(), expectedRevision);
        if (request.userId().equals(actor) && request.role() == ProjectRole.MANAGER) {
            throw failure(HttpStatus.CONFLICT, "SETUP_SELF_PROMOTION_FORBIDDEN",
                    "A setup operator cannot appoint themselves Manager");
        }
        UserSelection target = directory.findEligibleProjectMember(projectId, request.userId())
                .orElseThrow(() -> failure(HttpStatus.CONFLICT, "SETUP_OPERATOR_INELIGIBLE",
                        "Target user is not eligible for project membership"));
        ProjectMember member = members.saveAndFlush(new ProjectMember(projectId, target.id(),
                request.role(), request.responsibility()));
        ProjectSetupStore.Setup updated;
        if (request.role() == ProjectRole.MANAGER) {
            updated = setups.incrementManagerAppointments(projectId, expectedRevision).orElseThrow(() ->
                    failure(HttpStatus.CONFLICT, "SETUP_MANAGER_APPOINTMENT_LIMIT_REACHED",
                            "Administrator-configured Manager appointment limit reached"));
        } else {
            updated = bumpRevision(projectId, expectedRevision);
        }
        return new SetupMemberResult(
                ProjectMemberResponse.from(member, target.displayName(), locked.project().getOwnerUserId()),
                updated.revision());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectSetupResponse assignOperator(UUID actor, UUID projectId, long expectedRevision,
            SetupOperatorAssignmentRequest request) {
        validate(request);
        LockedSetup locked = lockProjectSetup(actor, projectId);
        boolean admin = currentAdministrator(actor);
        boolean owner = actor.equals(locked.project().getOwnerUserId());
        if (!admin && !owner) throw accessDenied();
        requirePending(locked.project());
        ProjectSetupStore.Setup state = locked.setup();
        if (!admin && (state.operatorUserId() == null || !actor.equals(locked.project().getOwnerUserId())
                || !state.ownerMayReassignOperator())) {
            throw accessDenied();
        }
        requireRevision(state, expectedRevision);
        if (state.operatorUserId() == null && !admin) throw accessDenied();
        UserSelection target = directory.findActive(request.userId()).orElseThrow(() ->
                failure(HttpStatus.CONFLICT, "SETUP_OPERATOR_INELIGIBLE", "Setup operator must be active"));
        if (Objects.equals(state.operatorUserId(), target.id())) {
            return setupResponse(locked.project(), state, actor.equals(state.operatorUserId()), admin, owner);
        }
        ProjectSetupStore.Setup updated = setups.updateOperator(projectId, expectedRevision, target.id())
                .orElseThrow(() -> revisionConflict("SETUP_REVISION_CONFLICT"));
        governance.audit(projectId, actor,
                state.operatorUserId() == null ? "PROJECT_SETUP_OPERATOR_ASSIGNED" : "PROJECT_SETUP_OPERATOR_REASSIGNED",
                projectId.toString(), state.operatorUserId(), target.id(), request.reason());
        return setupResponse(locked.project(), updated, actor.equals(target.id()), admin, owner);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectSetupResponse updateSetupPolicy(UUID actor, UUID projectId, long expectedRevision,
            UpdateProjectSetupPolicyRequest request) {
        request.validate();
        LockedSetup locked = lockProjectSetup(actor, projectId);
        requireAdministrator(actor);
        requirePending(locked.project());
        requireRevision(locked.setup(), expectedRevision);
        ProjectSetupStore.Setup state = locked.setup();
        Integer managerLimit = request.managerAppointmentLimitPresent()
                ? request.managerAppointmentLimit() : state.managerAppointmentLimit();
        if (state.ownerMayReassignOperator() == request.ownerMayReassignOperator()
                && Objects.equals(state.managerAppointmentLimit(), managerLimit)) {
            return setupResponse(locked.project(), state, false, true, false);
        }
        ProjectSetupStore.Setup updated = setups.updatePolicy(projectId, expectedRevision,
                request.ownerMayReassignOperator(), managerLimit).orElseThrow(() ->
                        revisionConflict("SETUP_REVISION_CONFLICT"));
        governance.audit(projectId, actor, "PROJECT_SETUP_POLICY_UPDATED", projectId.toString(),
                Map.of("ownerMayReassignOperator", state.ownerMayReassignOperator(),
                        "managerAppointmentLimit", state.managerAppointmentLimit() == null ? "UNLIMITED" : state.managerAppointmentLimit()),
                Map.of("ownerMayReassignOperator", updated.ownerMayReassignOperator(),
                        "managerAppointmentLimit", updated.managerAppointmentLimit() == null ? "UNLIMITED" : updated.managerAppointmentLimit()),
                request.reason());
        return setupResponse(locked.project(), updated, false, true, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectSetupResponse activate(UUID actor, UUID projectId, long expectedRevision) {
        LockedSetup locked = lockProjectSetup(actor, projectId);
        requireOperator(actor, locked);
        requireRevision(locked.setup(), expectedRevision);
        Project project = locked.project();
        ProjectSetupStore.Setup state = locked.setup();
        if (!state.methodologyConfirmed() || !state.configurationConfirmed()) {
            throw failure(HttpStatus.CONFLICT, "SETUP_VALIDATION_FAILED",
                    "Methodology and project configuration must be confirmed");
        }
        UUID ownerId = project.getOwnerUserId();
        if (ownerId == null) {
            throw failure(HttpStatus.CONFLICT, "PROJECT_OWNER_REQUIRED_FOR_ACTIVATION",
                    "An Administrator-designated Owner is required");
        }
        ProjectMember owner = members.findByProjectIdAndUserId(projectId, ownerId).orElse(null);
        if (owner == null || owner.getRole() != ProjectRole.MANAGER || directory.findActive(ownerId).isEmpty()) {
            throw failure(HttpStatus.CONFLICT, "PROJECT_OWNER_REQUIRED_FOR_ACTIVATION",
                    "An active Owner with Manager membership is required");
        }
        Project.requireCoreWorkTypes(project.getEnabledWorkTypes());
        project.activateSetup();
        projects.saveAndFlush(project);
        ProjectSetupStore.Setup updated = setups.expireOperator(projectId, expectedRevision).orElseThrow(() ->
                revisionConflict("SETUP_REVISION_CONFLICT"));
        governance.audit(projectId, actor, "PROJECT_SETUP_ACTIVATED", projectId.toString(),
                Map.of("status", "PENDING_SETUP", "operatorUserId", actor),
                Map.of("status", "ACTIVE", "setupAuthority", "EXPIRED"), "Validated setup activated");
        return setupResponse(project, updated, false, false, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectSetupResponse cancel(UUID actor, UUID projectId, long expectedRevision,
            CancelProjectSetupRequest request) {
        validate(request);
        LockedSetup locked = lockProjectSetup(actor, projectId);
        boolean admin = currentAdministrator(actor);
        if (!admin && !actor.equals(locked.project().getOwnerUserId())) throw accessDenied();
        requirePending(locked.project());
        requireRevision(locked.setup(), expectedRevision);
        locked.project().cancelSetup();
        projects.saveAndFlush(locked.project());
        ProjectSetupStore.Setup updated = setups.expireOperator(projectId, expectedRevision).orElseThrow(() ->
                revisionConflict("SETUP_REVISION_CONFLICT"));
        governance.audit(projectId, actor, "PROJECT_SETUP_CANCELLED", projectId.toString(),
                Map.of("status", "PENDING_SETUP",
                        "operatorAssigned", locked.setup().operatorUserId() != null),
                Map.of("status", "CANCELLED", "setupAuthority", "EXPIRED"), request.reason());
        return setupResponse(locked.project(), updated, false, admin, !admin);
    }

    private LockedSetup lockProjectSetup(UUID actor, UUID projectId) {
        lockActor(actor);
        Project project = projects.lockById(projectId).orElseThrow(() ->
                failure(HttpStatus.NOT_FOUND, "PROJECT_NOT_FOUND", "Project not found"));
        entities.refresh(project);
        ProjectSetupStore.Setup setup = setups.lock(projectId).orElseThrow(ProjectCreationSetupService::hiddenProject);
        return new LockedSetup(project, setup);
    }

    private void requireOperator(UUID actor, LockedSetup locked) {
        if (!actor.equals(locked.setup().operatorUserId())) throw hiddenProject();
        requirePending(locked.project());
    }

    private ProjectSetupResponse setupResponse(Project project, ProjectSetupStore.Setup state, boolean operatorView,
            boolean adminView, boolean ownerView) {
        if (operatorView) {
            ownerView = state.operatorUserId().equals(project.getOwnerUserId());
            adminView = users.isCurrentActiveAdministrator(state.operatorUserId());
        }
        List<ProjectSetupMemberSummary> summaries = operatorView ? memberSummaries(project) : List.of();
        List<String> views = operatorView
                ? project.getEnabledViews().stream().map(Enum::name).sorted().toList() : List.of();
        List<String> types = operatorView
                ? project.getEnabledWorkTypes().stream().map(Enum::name).sorted().toList() : List.of();
        List<String> completed = new ArrayList<>();
        completed.add("BASICS");
        if (state.methodologyConfirmed()) completed.add("METHODOLOGY");
        if (state.configurationConfirmed()) completed.add("CONFIGURATION");
        if (project.getOwnerUserId() != null) completed.add("OWNER");
        List<String> actions = new ArrayList<>();
        if (operatorView) {
            actions.addAll(List.of("UPDATE_BASICS", "CONFIRM_METHODOLOGY", "UPDATE_CONFIGURATION",
                    "ASSIGN_MEMBER"));
            if (state.methodologyConfirmed() && state.configurationConfirmed()
                    && project.getOwnerUserId() != null) actions.add("ACTIVATE");
        }
        // Setup work and governance are independent authorities; an Owner/Admin may also be the operator.
        {
            if (adminView || (ownerView && state.operatorUserId() != null && state.ownerMayReassignOperator())) {
                actions.add("ASSIGN_OPERATOR");
            }
            if (adminView || ownerView) actions.add("CANCEL_SETUP");
        }
        return new ProjectSetupResponse(project.getId(), project.getStatus().name(), state.revision(),
                state.creationMode().name(), project.getOwnerUserId(), state.operatorUserId(),
                state.assignmentGeneration(), project.getOwnerUserId() == null ? "AWAITING_ADMIN" : "ASSIGNED",
                state.operatorUserId() == null ? "AWAITING_ADMIN" : "ASSIGNED",
                project.getName(), project.getDescription(), project.getRequirements(), project.getScope(),
                project.getDeliverables(), project.getSuccessCriteria(), project.getStartDate(), project.getDueDate(),
                project.getMethodology().name(), state.methodologyConfirmed(), views, types,
                state.configurationConfirmed(), summaries, List.copyOf(completed), List.copyOf(actions));
    }

    private List<ProjectSetupMemberSummary> memberSummaries(Project project) {
        List<ProjectSetupMemberSummary> result = new ArrayList<>();
        int page = 0;
        Page<ProjectMember> membersPage;
        do {
            membersPage = members.findByProjectId(project.getId(), PageRequest.of(page++, 100));
            List<UUID> ids = membersPage.getContent().stream().map(ProjectMember::getUserId).toList();
            Map<UUID, UserSelection> usersById = directory.findSelections(ids);
            for (ProjectMember member : membersPage.getContent()) {
                UserSelection user = usersById.get(member.getUserId());
                if (user != null) result.add(new ProjectSetupMemberSummary(member.getUserId(), user.displayName(),
                        member.getRole().name(), member.getResponsibility() == null ? null : member.getResponsibility().name(),
                        member.getUserId().equals(project.getOwnerUserId())));
            }
        } while (membersPage.hasNext());
        return List.copyOf(result);
    }

    private ProjectSetupStore.Setup bumpRevision(UUID projectId, long expectedRevision) {
        return setups.incrementRevision(projectId, expectedRevision).orElseThrow(() ->
                revisionConflict("SETUP_REVISION_CONFLICT"));
    }

    private static void requirePending(Project project) {
        if (project.getStatus() != ProjectStatus.PENDING_SETUP) {
            throw failure(HttpStatus.CONFLICT, "PROJECT_NOT_PENDING_SETUP", "Project is not pending setup");
        }
    }

    private void requireRevision(ProjectSetupStore.Setup state, long expectedRevision) {
        if (state.revision() != expectedRevision) throw revisionConflict("SETUP_REVISION_CONFLICT");
    }

    private ProjectCreationAuthorizationResponse response(
            ProjectCreationAuthorizationStore.Authorization authorization, Instant now) {
        return new ProjectCreationAuthorizationResponse(authorization.id(), authorization.mode().name(),
                authorization.extent().name(), authorization.status(now), authorization.expiresAt(), authorization.revision());
    }

    private ProjectCreationReceiptResponse receipt(UUID projectId, UUID receiptId, ProjectCreationExtent extent, long revision) {
        boolean full = extent == ProjectCreationExtent.FULL_SETUP;
        return new ProjectCreationReceiptResponse(receiptId, projectId, ProjectStatus.PENDING_SETUP.name(),
                extent.name(), "AWAITING_ADMIN", full ? "ASSIGNED_TO_CREATOR" : "AWAITING_ADMIN",
                revision, full ? "CONTINUE_SETUP" : "WAIT_FOR_OPERATOR");
    }

    private void requireAdministrator(UUID actor) {
        try {
            users.requireAdministratorForWrite(actor);
        } catch (AdministratorAccessDeniedException | UserNotFoundException denied) {
            throw accessDenied();
        }
    }

    private boolean currentAdministrator(UUID actor) {
        return users.isCurrentActiveAdministrator(actor);
    }

    private void requireAdministratorRead(UUID actor) {
        if (directory.findActive(actor).isEmpty() || !currentAdministrator(actor)) throw accessDenied();
    }

    private void lockActor(UUID actor) {
        try {
            directory.lockActiveActorForMembershipWrite(actor);
        } catch (UserNotFoundException unavailable) {
            throw accessDenied();
        }
    }

    private void validate(Object request) {
        Objects.requireNonNull(request, "request is required");
        var violations = validator.validate(request);
        if (!violations.isEmpty()) throw new ConstraintViolationException(violations);
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String value) {
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException invalid) {
            throw failure(HttpStatus.BAD_REQUEST, "INVALID_CREATION_AUTHORIZATION_REQUEST",
                    "Invalid authorization mode or extent");
        }
    }

    private static void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw failure(HttpStatus.BAD_REQUEST, "INVALID_SETUP_REQUEST", "Invalid pagination");
        }
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static String fingerprint(String... values) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String value : values) {
                if (value == null) {
                    digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(-1).array());
                    continue;
                }
                byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
                digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static boolean sameHash(String left, String right) {
        return MessageDigest.isEqual(left.getBytes(StandardCharsets.US_ASCII),
                right.getBytes(StandardCharsets.US_ASCII));
    }

    private static ProjectCreationSetupException failure(HttpStatus status, String code, String message) {
        return new ProjectCreationSetupException(status, code, message);
    }

    private static ProjectCreationSetupException accessDenied() {
        return failure(HttpStatus.FORBIDDEN, "PROJECT_SETUP_ACCESS_DENIED", "Project setup access denied");
    }

    private static ProjectCreationSetupException hiddenProject() {
        return failure(HttpStatus.NOT_FOUND, "PROJECT_NOT_FOUND", "Project not found");
    }

    private static ProjectCreationSetupException revisionConflict(String code) {
        return failure(HttpStatus.PRECONDITION_FAILED, code, "The setup revision is stale");
    }
}
