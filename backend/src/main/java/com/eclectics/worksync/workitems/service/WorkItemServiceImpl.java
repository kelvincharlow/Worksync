package com.eclectics.worksync.workitems.service;

import com.eclectics.worksync.projects.dto.ProjectMemberAccess;
import com.eclectics.worksync.projects.entity.ProjectAction;
import com.eclectics.worksync.projects.entity.ProjectResponsibility;
import com.eclectics.worksync.projects.exception.ProjectAccessDeniedException;
import com.eclectics.worksync.projects.service.ProjectAccessService;
import com.eclectics.worksync.workitems.dto.CreateSubtaskRequest;
import com.eclectics.worksync.workitems.dto.CreateWorkItemRequest;
import com.eclectics.worksync.workitems.dto.UpdateWorkItemRequest;
import com.eclectics.worksync.workitems.dto.WorkItemPageResponse;
import com.eclectics.worksync.workitems.dto.WorkItemResponse;
import com.eclectics.worksync.workitems.entity.WorkItem;
import com.eclectics.worksync.workitems.entity.WorkItemPriority;
import com.eclectics.worksync.workitems.entity.WorkItemStatus;
import com.eclectics.worksync.workitems.entity.WorkItemType;
import com.eclectics.worksync.workitems.exception.InvalidAssigneeException;
import com.eclectics.worksync.workitems.exception.WorkItemNotFoundException;
import com.eclectics.worksync.workitems.repository.WorkItemRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
public class WorkItemServiceImpl implements WorkItemService {

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    private final WorkItemRepository workItemRepository;
    private final WorkItemRelationshipService relationshipService;
    private final ProjectAccessService projectAccessService;

    public WorkItemServiceImpl(
            WorkItemRepository workItemRepository,
            WorkItemRelationshipService relationshipService,
            ProjectAccessService projectAccessService) {
        this.workItemRepository = workItemRepository;
        this.relationshipService = relationshipService;
        this.projectAccessService = projectAccessService;
    }

    @Override
    public WorkItemResponse createWorkItem(
            UUID projectId, 
            UUID actorId, 
            CreateWorkItemRequest request) {

        projectAccessService.lockForMutation(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK, null);
        projectAccessService.requireWritable(projectId);
        if(request.type()==WorkItemType.BUG)throw new IllegalArgumentException("Use the specialized Bugs API");
        authorizeCreationAction(projectId, actorId, request.type());
        projectAccessService.lockForMutation(projectId,actorId,creationAction(request.type()),request.type().name());

        UUID effectiveAssigneeId = resolveAndValidateAssignee(
                projectId, actorId, request.type(), request.assigneeId());

        if (request.parentId() != null) {
            relationshipService.validateParentRelationship(
                    projectId, null, request.type(), request.parentId());
        }

        WorkItem workItem = new WorkItem(
                UUID.randomUUID(),
                projectId,
                request.type(),
                request.title(),
                request.description(),
                request.priority(),
                actorId,
                effectiveAssigneeId,
                request.parentId()
        );

        WorkItem saved = workItemRepository.save(workItem);
        return WorkItemResponse.fromEntity(saved);
    }

    @Override
    public WorkItemResponse createSubtask(
            UUID projectId, 
            UUID actorId, 
            UUID parentId, 
            CreateSubtaskRequest request) {

        projectAccessService.lockForMutation(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK, null);
        projectAccessService.requireWritable(projectId);
        projectAccessService.requireAction(
                projectId, actorId, ProjectAction.CREATE_TASK);

        projectAccessService.lockForMutation(projectId,actorId,ProjectAction.CREATE_TASK,"TASK");
        UUID effectiveAssigneeId = resolveAndValidateAssignee(
                projectId, actorId, WorkItemType.TASK, request.assigneeId());

        // Validate hierarchy: verifies parent exists, is not an Epic, and is not a subtask
        relationshipService.validateParentRelationship(
                projectId, null, WorkItemType.TASK, parentId);

        WorkItem subtask = new WorkItem(
                UUID.randomUUID(),
                projectId,
                WorkItemType.TASK,
                request.title(),
                request.description(),
                request.priority(),
                actorId,
                effectiveAssigneeId,
                parentId
        );

        WorkItem saved = workItemRepository.save(subtask);
        return WorkItemResponse.fromEntity(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public WorkItemResponse getWorkItem(UUID projectId, UUID actorId, UUID workItemId) {
        projectAccessService.requireAction(
                projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK);

        WorkItem item = workItemRepository.findByIdAndProjectId(workItemId, projectId)
                .orElseThrow(() -> new WorkItemNotFoundException(workItemId));
        return WorkItemResponse.fromEntity(item);
    }

    @Override
    @Transactional(readOnly = true)
    public WorkItemPageResponse getWorkItems(
            UUID projectId, 
            UUID actorId, 
            WorkItemStatus status, 
            WorkItemType type, 
            Pageable pageable) {

        projectAccessService.requireAction(
                projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK);

        Page<WorkItem> itemsPage;
        if (status != null && type != null) {
            itemsPage = workItemRepository.findAllByProjectIdAndStatusAndType(
                    projectId, status, type, pageable);
        } else if (status != null) {
            itemsPage = workItemRepository.findAllByProjectIdAndStatus(
                    projectId, status, pageable);
        } else if (type != null) {
            itemsPage = workItemRepository.findAllByProjectIdAndType(
                    projectId, type, pageable);
        } else {
            itemsPage = workItemRepository.findAllByProjectId(
                    projectId, pageable);
        }

        Page<WorkItemResponse> responsePage = itemsPage.map(WorkItemResponse::fromEntity);
        return WorkItemPageResponse.fromPage(responsePage);
    }

    @Override
    public WorkItemResponse updateWorkItem(
            UUID projectId, 
            UUID workItemId, 
            UUID actorId, 
            UpdateWorkItemRequest request) {

        projectAccessService.lockForMutation(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK, null);
        projectAccessService.requireWritable(projectId);
        projectAccessService.requireAction(
                projectId, actorId, ProjectAction.UPDATE_ASSIGNED_WORK);

        WorkItem item = workItemRepository.findByIdAndProjectId(workItemId, projectId)
                .orElseThrow(() -> new WorkItemNotFoundException(workItemId));

        if(item.getType()==WorkItemType.BUG)throw new IllegalArgumentException("Use specialized Bug lifecycle operations");
        entityManager.refresh(item, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        validateDeveloperUpdateOwnership(projectId, actorId, item);
        projectAccessService.requireScopedAction(projectId,actorId,ProjectAction.UPDATE_ASSIGNED_WORK,
                actorId.equals(item.getAssigneeId())?com.eclectics.worksync.projects.authorization.PermissionScope.ASSIGNED:com.eclectics.worksync.projects.authorization.PermissionScope.PROJECT,
                com.eclectics.worksync.projects.authorization.PermissionAuthority.EXERCISE,
                new com.eclectics.worksync.projects.authorization.ProjectPermissionContext(item.getProjectId(),item.getAssigneeId()));

        // Recheck the current assignment after the Project lock, before changing any managed data.
        if (item.getType() == WorkItemType.TASK && request.status() != null
                && request.status() != item.getStatus() && !actorId.equals(item.getAssigneeId())) {
            throw new ProjectAccessDeniedException();
        }

        if (request.title() != null || request.description() != null 
                || request.priority() != null) {
            item.updateDetails(request.title(), request.description(), request.priority());
        }

        if (request.status() != null) {
            item.changeStatus(request.status());
        }

        WorkItem updated = workItemRepository.save(item);
        return WorkItemResponse.fromEntity(updated);
    }

    /** Project lock serializes hierarchy writers, including ancestor changes, until commit. */
    @Override
    public WorkItemResponse updateParent(UUID projectId, UUID workItemId, UUID actorId, UUID parentId) {
        projectAccessService.lockForMutation(projectId, actorId, ProjectAction.UPDATE_ASSIGNED_WORK, null);
        ProjectMemberAccess actor = projectAccessService.getMemberAccess(projectId, actorId);
        if (actor.role() != com.eclectics.worksync.projects.entity.ProjectRole.MANAGER
                && actor.responsibility() != ProjectResponsibility.TECHNICAL_LEAD) {
            throw new ProjectAccessDeniedException();
        }
        WorkItem item = workItemRepository.findByIdAndProjectId(workItemId, projectId)
                .orElseThrow(() -> new WorkItemNotFoundException("Work item not found"));
        entityManager.refresh(item, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        projectAccessService.requireScopedAction(projectId,actorId,ProjectAction.UPDATE_ASSIGNED_WORK,
                com.eclectics.worksync.projects.authorization.PermissionScope.PROJECT,
                com.eclectics.worksync.projects.authorization.PermissionAuthority.EXERCISE,
                new com.eclectics.worksync.projects.authorization.ProjectPermissionContext(item.getProjectId(),null));
        if (item.getType() != WorkItemType.STORY && item.getType() != WorkItemType.TASK) {
            throw new IllegalArgumentException("Only Stories and Tasks have editable parents");
        }
        // A writable outer transaction may have cached ancestors before acquiring the Project lock.
        var seen = new java.util.HashSet<UUID>();
        for (UUID ancestorId = parentId; ancestorId != null;) {
            if (!seen.add(ancestorId)) throw new IllegalArgumentException("Invalid parent hierarchy");
            WorkItem ancestor = workItemRepository.findByIdAndProjectId(ancestorId, projectId)
                    .orElseThrow(() -> new WorkItemNotFoundException("Parent work item not found"));
            entityManager.refresh(ancestor);
            ancestorId = ancestor.getParentId();
        }
        relationshipService.validateParentRelationship(projectId, workItemId, item.getType(), parentId);
        if (!java.util.Objects.equals(item.getParentId(), parentId)) item.setParent(parentId);
        return WorkItemResponse.fromEntity(workItemRepository.save(item));
    }

    private void validateDeveloperUpdateOwnership(
            UUID projectId, UUID actorId, WorkItem item) {
        ProjectMemberAccess access = projectAccessService.getMemberAccess(projectId, actorId);
        if (access.responsibility() == ProjectResponsibility.DEVELOPER) {
            boolean isAssignee = actorId.equals(item.getAssigneeId());
            if (!isAssignee) {
                throw new ProjectAccessDeniedException();
            }
        }
    }

    private ProjectAction creationAction(WorkItemType type) {
        return switch(type){case EPIC->ProjectAction.CREATE_EPIC;case STORY->ProjectAction.CREATE_STORY;
            case TASK->ProjectAction.CREATE_TASK;case BUG->ProjectAction.REPORT_BUG;};
    }
    private void authorizeCreationAction(UUID projectId, UUID actorId, WorkItemType type) {
        switch (type) {
            case EPIC -> projectAccessService.requireAction(
                    projectId, actorId, ProjectAction.CREATE_EPIC);
            case STORY -> projectAccessService.requireAction(
                    projectId, actorId, ProjectAction.CREATE_STORY);
            case TASK -> projectAccessService.requireAction(
                    projectId, actorId, ProjectAction.CREATE_TASK);
            case BUG -> projectAccessService.requireAction(
                    projectId, actorId, ProjectAction.REPORT_BUG);
        }
    }

    private UUID resolveAndValidateAssignee(
            UUID projectId, UUID actorId, WorkItemType type, UUID targetAssigneeId) {

        if ((type == WorkItemType.EPIC || type == WorkItemType.STORY) && targetAssigneeId != null) {
            throw new InvalidAssigneeException("Epics and Stories are unassigned work structures");
        }
        ProjectMemberAccess access = projectAccessService.getMemberAccess(projectId, actorId);

        if (access.responsibility() == ProjectResponsibility.DEVELOPER) {
            throw new ProjectAccessDeniedException();
        }

        if (targetAssigneeId != null) {
            projectAccessService.requireAssignableMember(projectId, targetAssigneeId);
        }

        return targetAssigneeId;
    }
}