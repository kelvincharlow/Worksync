package com.eclectics.worksync.workitems.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.workitems.dto.AssignBugVerifierRequest;
import com.eclectics.worksync.workitems.dto.BugResponse;
import com.eclectics.worksync.workitems.dto.VerifyBugRequest;
import com.eclectics.worksync.workitems.entity.BugVerification;
import com.eclectics.worksync.workitems.service.BugVerificationService;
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
@RequestMapping("/api/v1/projects/{projectId}/bugs/{bugId}")
@SecurityRequirement(name = "bearerAuth")
public class BugVerificationController {

    private final BugVerificationService bugVerificationService;

    public BugVerificationController(BugVerificationService bugVerificationService) {
        this.bugVerificationService = bugVerificationService;
    }

    @PatchMapping("/verifier")
    public ResponseEntity<BugResponse> designateVerifier(
            @PathVariable UUID projectId,
            @PathVariable UUID bugId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @Valid @RequestBody AssignBugVerifierRequest request) {

        UUID actorId = requireAuthenticatedUserId(principal);
        BugResponse response = bugVerificationService.designateVerifier(
                projectId, bugId, actorId, request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/verification")
    public ResponseEntity<BugResponse> verifyBug(
            @PathVariable UUID projectId,
            @PathVariable UUID bugId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @Valid @RequestBody VerifyBugRequest request) {

        UUID actorId = requireAuthenticatedUserId(principal);
        BugResponse response = bugVerificationService.verifyBug(
                projectId, bugId, actorId, request);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/verifications")
    public ResponseEntity<List<BugVerification>> getVerificationAttempts(
            @PathVariable UUID projectId,
            @PathVariable UUID bugId,
            @AuthenticationPrincipal WorkSyncPrincipal principal) {

        UUID actorId = requireAuthenticatedUserId(principal);
        List<BugVerification> attempts = bugVerificationService.getVerificationAttempts(
                projectId, actorId, bugId);
        return ResponseEntity.ok(attempts);
    }

    private UUID requireAuthenticatedUserId(WorkSyncPrincipal principal) {
        if (principal == null || principal.userId() == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return principal.userId();
    }
}
