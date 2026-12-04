package com.eclectics.worksync.workitems.service;

import com.eclectics.worksync.projects.entity.ProjectAction;
import com.eclectics.worksync.projects.service.ProjectAccessService;
import com.eclectics.worksync.workitems.dto.AssignWorkItemRequest;
import com.eclectics.worksync.workitems.dto.WorkItemResponse;
import com.eclectics.worksync.workitems.entity.WorkItem;
import com.eclectics.worksync.workitems.exception.WorkItemNotFoundException;
import com.eclectics.worksync.workitems.repository.WorkItemRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
public class WorkItemAssignmentService {

    private final WorkItemRepository workItemRepository;
    private final ProjectAccessService projectAccessService;

    public WorkItemAssignmentService(
            WorkItemRepository workItemRepository,
            ProjectAccessService projectAccessService) {
        this.workItemRepository = workItemRepository;
        this.projectAccessService = projectAccessService;
    }

    /**
     * Assigns or reassigns a work item to an active, eligible project member.
     */
    public WorkItemResponse assignWorkItem(
            UUID projectId, 
            UUID actorId, 
            UUID workItemId, 
            AssignWorkItemRequest request) {

        // 1. Guard: Project must not be archived
        projectAccessService.lockForMutation(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK, null);
        projectAccessService.requireWritable(projectId);

        // 2. Access Guard: Only Manager and Tech Lead have ASSIGN_WORK permission
        projectAccessService.requireAction(
                projectId, actorId, ProjectAction.ASSIGN_WORK);

        // 3. Member Validation: Target assignee must be an ACTIVE project participant
        projectAccessService.requireAssignableMember(
                projectId, request.assigneeId());

        // 4. Retrieve item strictly within project boundaries
        WorkItem item = workItemRepository.findByIdAndProjectId(workItemId, projectId)
                .orElseThrow(() -> new WorkItemNotFoundException(workItemId));

        if(item.getType()==com.eclectics.worksync.workitems.entity.WorkItemType.BUG)
            throw new IllegalArgumentException("Use specialized Bug assignment");
        if (item.getType() != com.eclectics.worksync.workitems.entity.WorkItemType.TASK) {
            throw new com.eclectics.worksync.workitems.exception.InvalidAssigneeException(
                    "Only Tasks can receive ordinary work assignments");
        }
        // Preserve legacy structure assignments; never silently clear or migrate them.
        // 5. Update assignment and audit timestamps
        item.assignTo(request.assigneeId());

        WorkItem updated = workItemRepository.save(item);
        return WorkItemResponse.fromEntity(updated);
    }
}