package com.eclectics.worksync.workitems.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.workitems.dto.WorkItemSummaryResponse;
import com.eclectics.worksync.workitems.service.WorkItemSummaryService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/work-summary")
@SecurityRequirement(name = "bearerAuth")
public class WorkItemSummaryController {

    private final WorkItemSummaryService workItemSummaryService;

    public WorkItemSummaryController(WorkItemSummaryService workItemSummaryService) {
        this.workItemSummaryService = workItemSummaryService;
    }

    /**
     * Returns internal aggregate work item counts for authorized project participants.
     * Path: GET /api/v1/projects/{projectId}/work-summary
     */
    @GetMapping
    public ResponseEntity<WorkItemSummaryResponse> getProjectWorkSummary(
            @PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal) {

        UUID actorId = requireAuthenticatedUserId(principal);
        WorkItemSummaryResponse response = workItemSummaryService.getProjectSummary(
                projectId, actorId);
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
