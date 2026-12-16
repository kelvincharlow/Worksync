package com.eclectics.worksync.workitems.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.workitems.dto.CreateSubtaskRequest;
import com.eclectics.worksync.workitems.dto.CreateWorkItemRequest;
import com.eclectics.worksync.workitems.dto.UpdateWorkItemRequest;
import com.eclectics.worksync.workitems.dto.WorkItemPageResponse;
import com.eclectics.worksync.workitems.dto.WorkItemResponse;
import com.eclectics.worksync.workitems.entity.WorkItemStatus;
import com.eclectics.worksync.workitems.entity.WorkItemType;
import com.eclectics.worksync.workitems.service.WorkItemService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/work-items")
@SecurityRequirement(name = "bearerAuth")
public class WorkItemController {

    private final com.eclectics.worksync.workitems.service.PersonalWorkQueueService queues;
    private final WorkItemService workItemService;

    public WorkItemController(WorkItemService workItemService, com.eclectics.worksync.workitems.service.PersonalWorkQueueService queues) {
        this.queues=queues;
        this.workItemService = workItemService;
    }

    @PostMapping
    public ResponseEntity<WorkItemResponse> createWorkItem(
            @PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @Valid @RequestBody CreateWorkItemRequest request) {

        UUID actorId = requireAuthenticatedUserId(principal);
        WorkItemResponse response = workItemService.createWorkItem(
                projectId, actorId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Creates a child subtask under a designated parent work item.
     * Path: POST /api/v1/projects/{projectId}/work-items/{workItemId}/subtasks
     */
    @PostMapping("/{workItemId}/subtasks")
    public ResponseEntity<WorkItemResponse> createSubtask(
            @PathVariable UUID projectId,
            @PathVariable UUID workItemId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @Valid @RequestBody CreateSubtaskRequest request) {

        UUID actorId = requireAuthenticatedUserId(principal);
        WorkItemResponse response = workItemService.createSubtask(
                projectId, actorId, workItemId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/{workItemId}")
    public ResponseEntity<WorkItemResponse> getWorkItem(
            @PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @PathVariable UUID workItemId) {

        UUID actorId = requireAuthenticatedUserId(principal);
        WorkItemResponse response = workItemService.getWorkItem(
                projectId, actorId, workItemId);
        return ResponseEntity.ok(response);
    }

    @GetMapping
    public ResponseEntity<WorkItemPageResponse> getWorkItems(
            @PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @RequestParam(required = false) WorkItemStatus status,
            @RequestParam(required = false) WorkItemType type,
            @RequestParam(defaultValue="false") boolean assignedToMe,
            @RequestParam(defaultValue="false") boolean unassigned,
            @RequestParam(defaultValue="true") boolean includeSubtasks,
            @PageableDefault(size = 20, sort = "createdAt", 
                             direction = Sort.Direction.DESC) Pageable pageable) {

        UUID actorId = requireAuthenticatedUserId(principal);
        WorkItemPageResponse response = queues.work(projectId,actorId,status,type,assignedToMe,unassigned,includeSubtasks,pageable);
        return ResponseEntity.ok(response);
    }

    @PatchMapping("/{workItemId}")
    public ResponseEntity<WorkItemResponse> updateWorkItem(
            @PathVariable UUID projectId,
            @PathVariable UUID workItemId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @Valid @RequestBody UpdateWorkItemRequest request) {

        UUID actorId = requireAuthenticatedUserId(principal);
        WorkItemResponse response = workItemService.updateWorkItem(
                projectId, workItemId, actorId, request);
        return ResponseEntity.ok(response);
    }

    @PatchMapping("/{workItemId}/parent")
    public ResponseEntity<WorkItemResponse> updateParent(
            @PathVariable String projectId,
            @PathVariable String workItemId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @RequestBody com.eclectics.worksync.workitems.dto.UpdateWorkItemParentRequest request) {
        UUID actorId = requireAuthenticatedUserId(principal);
        return ResponseEntity.ok(workItemService.updateParent(
                com.eclectics.worksync.workitems.dto.UpdateWorkItemParentRequest.canonicalUuid(projectId),
                com.eclectics.worksync.workitems.dto.UpdateWorkItemParentRequest.canonicalUuid(workItemId),
                actorId, request.parentId()));
    }

    private UUID requireAuthenticatedUserId(WorkSyncPrincipal principal) {
        if (principal == null || principal.userId() == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return principal.userId();
    }
}