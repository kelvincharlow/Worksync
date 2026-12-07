package com.eclectics.worksync.workitems.service;

import com.eclectics.worksync.workitems.dto.CreateSubtaskRequest;
import com.eclectics.worksync.workitems.dto.CreateWorkItemRequest;
import com.eclectics.worksync.workitems.dto.UpdateWorkItemRequest;
import com.eclectics.worksync.workitems.dto.WorkItemPageResponse;
import com.eclectics.worksync.workitems.dto.WorkItemResponse;
import com.eclectics.worksync.workitems.entity.WorkItemStatus;
import com.eclectics.worksync.workitems.entity.WorkItemType;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

public interface WorkItemService {

    WorkItemResponse updateParent(UUID projectId, UUID workItemId, UUID actorId, UUID parentId);

    /**
     * Creates a new EPIC, STORY, or TASK within a project with role authorization.
     */
    WorkItemResponse createWorkItem(
            UUID projectId, 
            UUID actorId, 
            CreateWorkItemRequest request
    );

    /**
     * Creates a child subtask (type TASK) under an existing parent, enforcing depth rules.
     */
    WorkItemResponse createSubtask(
            UUID projectId, 
            UUID actorId, 
            UUID parentId, 
            CreateSubtaskRequest request
    );

    /**
     * Retrieves an authorized work item by ID, verifying VIEW_INTERNAL_WORK.
     */
    WorkItemResponse getWorkItem(
            UUID projectId, 
            UUID actorId, 
            UUID workItemId
    );

    /**
     * Returns paginated, filtered work items, blocking unauthorized roles (VIEWER).
     */
    WorkItemPageResponse getWorkItems(
            UUID projectId, 
            UUID actorId, 
            WorkItemStatus status, 
            WorkItemType type, 
            Pageable pageable
    );

    /**
     * Updates permitted fields, enforcing developer task ownership rules.
     */
    WorkItemResponse updateWorkItem(
            UUID projectId, 
            UUID workItemId, 
            UUID actorId, 
            UpdateWorkItemRequest request
    );
}