package com.eclectics.worksync.workitems.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.workitems.dto.AssignWorkItemRequest;
import com.eclectics.worksync.workitems.dto.WorkItemResponse;
import com.eclectics.worksync.workitems.service.WorkItemAssignmentService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/work-items/{workItemId}/assignee")
@SecurityRequirement(name = "bearerAuth")
public class WorkItemAssignmentController {

    private final WorkItemAssignmentService assignmentService;

    public WorkItemAssignmentController(
            WorkItemAssignmentService assignmentService) {
        this.assignmentService = assignmentService;
    }

    /**
     * Assigns or reassigns an eligible member to a work item.
     * Path: PATCH /api/v1/projects/{projectId}/work-items/{workItemId}/assignee
     */
    @PatchMapping
    public ResponseEntity<WorkItemResponse> assignWorkItem(
            @PathVariable UUID projectId,
            @PathVariable UUID workItemId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @Valid @RequestBody AssignWorkItemRequest request) {

        UUID actorId = requireAuthenticatedUserId(principal);
        WorkItemResponse response = assignmentService.assignWorkItem(
                projectId, actorId, workItemId, request);
        return ResponseEntity.ok(response);
    }

    private UUID requireAuthenticatedUserId(WorkSyncPrincipal principal) {
        if (principal == null || principal.userId() == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return principal.userId();
    }
}