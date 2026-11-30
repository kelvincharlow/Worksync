package com.eclectics.worksync.workitems.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.workitems.dto.CreateWorkItemLinkRequest;
import com.eclectics.worksync.workitems.dto.WorkItemLinkResponse;
import com.eclectics.worksync.workitems.service.WorkItemRelationshipService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/work-items/{workItemId}/links")
@SecurityRequirement(name = "bearerAuth")
public class WorkItemLinkController {

    private final WorkItemRelationshipService relationshipService;

    public WorkItemLinkController(WorkItemRelationshipService relationshipService) {
        this.relationshipService = relationshipService;
    }

    /**
     * Creates a dependency or association link between two work items.
     * Path: POST /api/v1/projects/{projectId}/work-items/{workItemId}/links
     */
    @PostMapping
    public ResponseEntity<WorkItemLinkResponse> createLink(
            @PathVariable UUID projectId,
            @PathVariable UUID workItemId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @Valid @RequestBody CreateWorkItemLinkRequest request) {

        UUID actorId = requireAuthenticatedUserId(principal);
        WorkItemLinkResponse response = relationshipService.createLink(
                projectId, actorId, workItemId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Retrieves all incoming and outgoing links for a work item.
     * Path: GET /api/v1/projects/{projectId}/work-items/{workItemId}/links
     */
    @GetMapping
    public ResponseEntity<List<WorkItemLinkResponse>> getLinks(
            @PathVariable UUID projectId,
            @PathVariable UUID workItemId,
            @AuthenticationPrincipal WorkSyncPrincipal principal) {

        UUID actorId = requireAuthenticatedUserId(principal);
        List<WorkItemLinkResponse> response = relationshipService.getLinksForWorkItem(
                projectId, actorId, workItemId);
        return ResponseEntity.ok(response);
    }

    /**
     * Deletes a specific relationship link.
     * Path: DELETE /api/v1/projects/{projectId}/work-items/{workItemId}/links/{linkId}
     */
    @DeleteMapping("/{linkId}")
    public ResponseEntity<Void> deleteLink(
            @PathVariable UUID projectId,
            @PathVariable UUID workItemId,
            @PathVariable UUID linkId,
            @AuthenticationPrincipal WorkSyncPrincipal principal) {

        UUID actorId = requireAuthenticatedUserId(principal);
        relationshipService.deleteLink(projectId, actorId, linkId);
        return ResponseEntity.noContent().build();
    }

    private UUID requireAuthenticatedUserId(WorkSyncPrincipal principal) {
        if (principal == null || principal.userId() == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return principal.userId();
    }
}