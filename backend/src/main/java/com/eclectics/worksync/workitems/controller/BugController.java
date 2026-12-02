package com.eclectics.worksync.workitems.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.workitems.dto.AssignWorkItemRequest;
import com.eclectics.worksync.workitems.dto.BugHistoryResponse;
import com.eclectics.worksync.workitems.dto.BugResponse;
import com.eclectics.worksync.workitems.dto.ReportBugRequest;
import com.eclectics.worksync.workitems.dto.SubmitBugFixRequest;
import com.eclectics.worksync.workitems.dto.TriageBugRequest;
import com.eclectics.worksync.workitems.entity.WorkItemStatus;
import com.eclectics.worksync.workitems.service.BugService;
import com.eclectics.worksync.workitems.service.BugTriageService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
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
@RequestMapping("/api/v1/projects/{projectId}/bugs")
@SecurityRequirement(name = "bearerAuth")
public class BugController {
    private final com.eclectics.worksync.workitems.service.PersonalWorkQueueService queues;

    private final BugService bugService;
    private final BugTriageService bugTriageService;

    public BugController(BugService bugService, BugTriageService bugTriageService, com.eclectics.worksync.workitems.service.PersonalWorkQueueService queues) {
        this.queues=queues;
        this.bugService = bugService;
        this.bugTriageService = bugTriageService;
    }

    @PostMapping
    public ResponseEntity<BugResponse> reportBug(
            @PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @Valid @RequestBody ReportBugRequest request) {

        UUID actorId = requireAuthenticatedUserId(principal);
        BugResponse response = bugService.reportBug(projectId, actorId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public ResponseEntity<Page<BugResponse>> getBugs(
            @PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @RequestParam(required = false) WorkItemStatus status,
            @RequestParam(defaultValue="false") boolean assignedToMe,
            @RequestParam(defaultValue="false") boolean reportedByMe,
            @RequestParam(defaultValue="false") boolean verificationAssignedToMe,
            @RequestParam(defaultValue="false") boolean triageQueue,
            @PageableDefault(size = 20, sort = "createdAt",
                             direction = Sort.Direction.DESC) Pageable pageable) {

        UUID actorId = requireAuthenticatedUserId(principal);
        Page<BugResponse> response = queues.bugs(projectId,actorId,status,assignedToMe,reportedByMe,verificationAssignedToMe,triageQueue,pageable);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{bugId}")
    public ResponseEntity<BugResponse> getBug(
            @PathVariable UUID projectId,
            @PathVariable UUID bugId,
            @AuthenticationPrincipal WorkSyncPrincipal principal) {

        UUID actorId = requireAuthenticatedUserId(principal);
        BugResponse response = bugService.getBug(projectId, actorId, bugId);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/{bugId}/triage")
    public ResponseEntity<BugResponse> triageBug(
            @PathVariable UUID projectId,
            @PathVariable UUID bugId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @Valid @RequestBody TriageBugRequest request) {

        UUID actorId = requireAuthenticatedUserId(principal);
        BugResponse response = bugTriageService.triageBug(projectId, bugId, actorId, request);
        return ResponseEntity.ok(response);
    }

    @PatchMapping("/{bugId}/assignee")
    public ResponseEntity<BugResponse> assignFixer(
            @PathVariable UUID projectId,
            @PathVariable UUID bugId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @Valid @RequestBody AssignWorkItemRequest request) {

        UUID actorId = requireAuthenticatedUserId(principal);
        BugResponse response = bugTriageService.assignFixer(projectId, bugId, actorId, request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/{bugId}/start")
    public ResponseEntity<BugResponse> startBugWork(
            @PathVariable UUID projectId,
            @PathVariable UUID bugId,
            @AuthenticationPrincipal WorkSyncPrincipal principal) {

        UUID actorId = requireAuthenticatedUserId(principal);
        BugResponse response = bugService.startBugWork(projectId, bugId, actorId);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/{bugId}/submit-fix")
    public ResponseEntity<BugResponse> submitFix(
            @PathVariable UUID projectId,
            @PathVariable UUID bugId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @Valid @RequestBody SubmitBugFixRequest request) {

        UUID actorId = requireAuthenticatedUserId(principal);
        BugResponse response = bugService.submitFix(projectId, bugId, actorId, request);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{bugId}/history")
    public ResponseEntity<java.util.List<BugHistoryResponse>> getBugHistory(
            @PathVariable UUID projectId,
            @PathVariable UUID bugId,
            @AuthenticationPrincipal WorkSyncPrincipal principal) {

        UUID actorId = requireAuthenticatedUserId(principal);
        java.util.List<BugHistoryResponse> history = bugService.getBugHistory(projectId, actorId, bugId);
        return ResponseEntity.ok(history);
    }

    private UUID requireAuthenticatedUserId(WorkSyncPrincipal principal) {
        if (principal == null || principal.userId() == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return principal.userId();
    }
}
