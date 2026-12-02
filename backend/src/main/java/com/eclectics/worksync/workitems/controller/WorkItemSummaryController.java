package com.eclectics.worksync.workitems.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.workitems.dto.ClientWorkProgressSummary;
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
@RequestMapping("/api/v1/projects/{projectId}")
@SecurityRequirement(name = "bearerAuth")
public class WorkItemSummaryController {
    @org.springframework.beans.factory.annotation.Autowired private com.eclectics.worksync.workitems.service.PersonalWorkQueueService queues;
    @GetMapping("/work-summary/me")
    public com.eclectics.worksync.workitems.service.PersonalWorkQueueService.Summary personal(@PathVariable UUID projectId,@AuthenticationPrincipal WorkSyncPrincipal principal){return queues.summary(projectId,requireAuthenticatedUserId(principal));}


    private final WorkItemSummaryService workItemSummaryService;

    public WorkItemSummaryController(WorkItemSummaryService workItemSummaryService) {
        this.workItemSummaryService = workItemSummaryService;
    }

    /**
     * Returns internal aggregate work item counts for authorized project participants.
     * Path: GET /api/v1/projects/{projectId}/work-summary
     */
    @GetMapping("/work-summary")
    public ResponseEntity<WorkItemSummaryResponse> getProjectWorkSummary(
            @PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal) {

        UUID actorId = requireAuthenticatedUserId(principal);
        WorkItemSummaryResponse response = workItemSummaryService.getProjectSummary(
                projectId, actorId);
        return ResponseEntity.ok(response);
    }

    /**
     * Returns client-safe delivery progress metrics for authorized project participants (including VIEWER).
     * Path: GET /api/v1/projects/{projectId}/delivery-progress
     */
    @GetMapping("/delivery-progress")
    public ResponseEntity<ClientWorkProgressSummary> getClientDeliveryProgress(
            @PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal) {

        UUID actorId = requireAuthenticatedUserId(principal);
        ClientWorkProgressSummary response = workItemSummaryService.getClientSafeSummary(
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
