package com.eclectics.worksync.workitems.service;

import com.eclectics.worksync.projects.entity.ProjectAction;
import com.eclectics.worksync.projects.service.ProjectAccessService;
import com.eclectics.worksync.projects.authorization.PermissionAuthority;
import com.eclectics.worksync.projects.authorization.PermissionScope;
import com.eclectics.worksync.projects.authorization.ProjectPermissionContext;
import com.eclectics.worksync.workitems.dto.CreateWorkItemLinkRequest;
import com.eclectics.worksync.workitems.dto.WorkItemLinkResponse;
import com.eclectics.worksync.workitems.entity.WorkItem;
import com.eclectics.worksync.workitems.entity.WorkItemLink;
import com.eclectics.worksync.workitems.entity.WorkItemLinkType;
import com.eclectics.worksync.workitems.entity.WorkItemType;
import com.eclectics.worksync.workitems.exception.InvalidWorkItemRelationshipException;
import com.eclectics.worksync.workitems.exception.WorkItemNotFoundException;
import com.eclectics.worksync.workitems.repository.WorkItemLinkRepository;
import com.eclectics.worksync.workitems.repository.WorkItemRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
@Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
public class WorkItemRelationshipService {

    private final WorkItemRepository workItemRepository;
    private final WorkItemLinkRepository workItemLinkRepository;
    private final ProjectAccessService projectAccessService;

    private record LinkEndpoints(WorkItem source, WorkItem target) { }

    public WorkItemRelationshipService(
            WorkItemRepository workItemRepository,
            WorkItemLinkRepository workItemLinkRepository,
            ProjectAccessService projectAccessService) {
        this.workItemRepository = workItemRepository;
        this.workItemLinkRepository = workItemLinkRepository;
        this.projectAccessService = projectAccessService;
    }

    /**
     * Creates a new same-project relationship link between two work items.
     */
    public WorkItemLinkResponse createLink(
            UUID projectId, 
            UUID actorId, 
            UUID sourceId, 
            CreateWorkItemLinkRequest request) {

        projectAccessService.lockForMutation(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK, null);
        projectAccessService.requireWritable(projectId);
        projectAccessService.requireAction(
                projectId, actorId, ProjectAction.UPDATE_ASSIGNED_WORK);

        LinkEndpoints endpoints = resolveLinkEndpoints(projectId, sourceId, request.targetId());
        requireLinkMutationPermission(projectId, actorId, endpoints.source());
        requireLinkMutationPermission(projectId, actorId, endpoints.target());

        // Prevent duplicate link
        if (workItemLinkRepository.existsByProjectIdAndSourceIdAndTargetIdAndLinkType(
                projectId, sourceId, request.targetId(), request.linkType())) {
            throw new InvalidWorkItemRelationshipException(
                    "Duplicate link already exists between these work items");
        }

        // Prevent circular dependency: A blocks B while B already blocks A
        if (request.linkType() == WorkItemLinkType.BLOCKS &&
                workItemLinkRepository.existsByProjectIdAndSourceIdAndTargetIdAndLinkType(
                        projectId, request.targetId(), sourceId, WorkItemLinkType.BLOCKS)) {
            throw new InvalidWorkItemRelationshipException(
                    "Circular dependency: target item already blocks source item");
        }

        WorkItemLink link = new WorkItemLink(
                UUID.randomUUID(), 
                projectId, 
                sourceId, 
                request.targetId(), 
                request.linkType()
        );

        WorkItemLink saved = workItemLinkRepository.save(link);
        return WorkItemLinkResponse.fromEntity(saved);
    }

    /**
     * Retrieves all incoming and outgoing links for a specific work item.
     */
    @Transactional(readOnly = true)
    public List<WorkItemLinkResponse> getLinksForWorkItem(
            UUID projectId, 
            UUID actorId, 
            UUID workItemId) {

        projectAccessService.requireAction(
                projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK);

        if (!workItemRepository.existsByIdAndProjectId(workItemId, projectId)) {
            throw new WorkItemNotFoundException(workItemId);
        }

        List<WorkItemLink> outgoing = 
                workItemLinkRepository.findAllByProjectIdAndSourceId(projectId, workItemId);
        List<WorkItemLink> incoming = 
                workItemLinkRepository.findAllByProjectIdAndTargetId(projectId, workItemId);

        List<WorkItemLinkResponse> allLinks = new ArrayList<>();
        outgoing.forEach(l -> allLinks.add(WorkItemLinkResponse.fromEntity(l)));
        incoming.forEach(l -> allLinks.add(WorkItemLinkResponse.fromEntity(l)));

        return allLinks;
    }

    /**
     * Deletes a specific relationship link within project boundaries.
     */
    public void deleteLink(UUID projectId, UUID actorId, UUID linkId) {
        projectAccessService.lockForMutation(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK, null);
        projectAccessService.requireWritable(projectId);
        projectAccessService.requireAction(
                projectId, actorId, ProjectAction.UPDATE_ASSIGNED_WORK);

        WorkItemLink link = workItemLinkRepository.findByIdAndProjectId(linkId, projectId)
                .orElseThrow(() -> new WorkItemNotFoundException("Link not found: " + linkId));
        LinkEndpoints endpoints = resolveLinkEndpoints(projectId, link.getSourceId(), link.getTargetId());
        requireLinkMutationPermission(projectId, actorId, endpoints.source());
        requireLinkMutationPermission(projectId, actorId, endpoints.target());

        workItemLinkRepository.delete(link);
    }

    /**
     * Validates parent-child compatibility, nesting depth, subtree reparenting, and cycles.
     */
    public void validateParentRelationship(
            UUID projectId, 
            UUID childId, 
            WorkItemType childType, 
            UUID parentId) {

        if (parentId == null) {
            return;
        }

        if (childType == WorkItemType.EPIC) {
            throw new InvalidWorkItemRelationshipException(
                    "An EPIC cannot have a parent work item");
        }

        if (childId != null && childId.equals(parentId)) {
            throw new InvalidWorkItemRelationshipException(
                    "Work item cannot reference itself as parent");
        }

        WorkItem parent = workItemRepository.findByIdAndProjectId(parentId, projectId)
                .orElseThrow(() -> new WorkItemNotFoundException(
                        "Parent work item not found in project: " + parentId));

        validateTypeHierarchy(childType, parent.getType());

        if (childType == WorkItemType.TASK && parent.getType() == WorkItemType.TASK) {
            validateParentNotAlreadySubtask(projectId, parent);
            validateChildDoesNotHaveExistingSubtasks(projectId, childId);
        }

        if (childId != null) {
            checkForCycles(projectId, childId, parentId);
        }
    }

    public void validateLinkRelationship(
            UUID projectId, 
            UUID sourceId, 
            UUID targetId, 
            WorkItemLinkType linkType) {

        resolveLinkEndpoints(projectId, sourceId, targetId);
    }

    private LinkEndpoints resolveLinkEndpoints(UUID projectId, UUID sourceId, UUID targetId) {
        if (sourceId.equals(targetId)) {
            throw new InvalidWorkItemRelationshipException(
                    "Work item cannot link to itself");
        }

        WorkItem source = workItemRepository.findByIdAndProjectId(sourceId, projectId)
                .orElseThrow(() -> new WorkItemNotFoundException(
                        "Source work item not found in project: " + sourceId));
        WorkItem target = workItemRepository.findByIdAndProjectId(targetId, projectId)
                .orElseThrow(() -> new WorkItemNotFoundException(
                        "Target work item not found in project: " + targetId));
        return new LinkEndpoints(source, target);
    }

    private void requireLinkMutationPermission(UUID projectId, UUID actorId, WorkItem item) {
        PermissionScope scope = actorId.equals(item.getAssigneeId())
                ? PermissionScope.ASSIGNED : PermissionScope.PROJECT;
        projectAccessService.requireScopedAction(projectId, actorId, ProjectAction.UPDATE_ASSIGNED_WORK,
                scope, PermissionAuthority.EXERCISE,
                new ProjectPermissionContext(projectId, item.getAssigneeId()));
    }

    private void validateTypeHierarchy(WorkItemType childType, WorkItemType parentType) {
        switch (childType) {
            case STORY -> {
                if (parentType != WorkItemType.EPIC) {
                    throw new InvalidWorkItemRelationshipException(
                            "A STORY can only belong under an EPIC, but found: " + parentType);
                }
            }
            case TASK -> {
                if (parentType != WorkItemType.STORY && parentType != WorkItemType.TASK) {
                    throw new InvalidWorkItemRelationshipException(
                            "A TASK can only belong under a STORY or another TASK, but found: " 
                            + parentType);
                }
            }
            case BUG -> {}
            case EPIC -> throw new InvalidWorkItemRelationshipException(
                    "An EPIC cannot have a parent");
        }
    }

    private void validateParentNotAlreadySubtask(UUID projectId, WorkItem parentTask) {
        if (parentTask.getParentId() != null) {
            Optional<WorkItem> grandParent = workItemRepository.findByIdAndProjectId(
                    parentTask.getParentId(), projectId);

            if (grandParent.isPresent() && grandParent.get().getType() == WorkItemType.TASK) {
                throw new InvalidWorkItemRelationshipException(
                        "Subtasks cannot be nested more than one level deep");
            }
        }
    }

    private void validateChildDoesNotHaveExistingSubtasks(UUID projectId, UUID childId) {
        if (childId != null && workItemRepository.existsByProjectIdAndParentId(projectId, childId)) {
            throw new InvalidWorkItemRelationshipException(
                    "Cannot make task a subtask because it already has child subtasks");
        }
    }

    private void checkForCycles(UUID projectId, UUID childId, UUID parentId) {
        UUID current = parentId;
        Set<UUID> visited = new HashSet<>();

        while (current != null) {
            if (current.equals(childId)) {
                throw new InvalidWorkItemRelationshipException(
                        "Circular parent hierarchy detected: " + childId);
            }
            if (!visited.add(current)) {
                throw new InvalidWorkItemRelationshipException(
                        "Cycle detected among ancestors of: " + parentId);
            }

            Optional<WorkItem> ancestor = workItemRepository.findByIdAndProjectId(
                    current, projectId);
            if (ancestor.isEmpty()) {
                break;
            }
            current = ancestor.get().getParentId();
        }
    }
}