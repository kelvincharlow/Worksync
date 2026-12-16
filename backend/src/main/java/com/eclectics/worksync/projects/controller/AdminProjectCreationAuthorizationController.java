package com.eclectics.worksync.projects.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.projects.dto.IssueProjectCreationAuthorizationRequest;
import com.eclectics.worksync.projects.dto.PatchProjectCreationAuthorizationRequest;
import com.eclectics.worksync.projects.dto.ProjectCreationAuthorizationResponse;
import com.eclectics.worksync.projects.dto.ProjectSetupResponse;
import com.eclectics.worksync.projects.dto.UpdateProjectSetupPolicyRequest;
import com.eclectics.worksync.projects.service.ProjectCreationSetupService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/admin")
@SecurityRequirement(name = "bearerAuth")
@ApiResponses({
        @ApiResponse(responseCode = "400", description = "Invalid authorization or setup request",
                content = @Content(schema = @Schema(implementation = com.eclectics.worksync.projects.dto.ProjectErrorResponse.class))),
        @ApiResponse(responseCode = "403", description = "Administrator access required",
                content = @Content(schema = @Schema(implementation = com.eclectics.worksync.projects.dto.ProjectErrorResponse.class))),
        @ApiResponse(responseCode = "404", description = "Authorization or user not found",
                content = @Content(schema = @Schema(implementation = com.eclectics.worksync.projects.dto.ProjectErrorResponse.class))),
        @ApiResponse(responseCode = "409", description = "Authorization or lifecycle conflict",
                content = @Content(schema = @Schema(implementation = com.eclectics.worksync.projects.dto.ProjectErrorResponse.class))),
        @ApiResponse(responseCode = "412", description = "Revision is stale",
                content = @Content(schema = @Schema(implementation = com.eclectics.worksync.projects.dto.ProjectErrorResponse.class))),
        @ApiResponse(responseCode = "428", description = "If-Match is required",
                content = @Content(schema = @Schema(implementation = com.eclectics.worksync.projects.dto.ProjectErrorResponse.class)))
})
public class AdminProjectCreationAuthorizationController {
    private final ProjectCreationSetupService setup;

    public AdminProjectCreationAuthorizationController(ProjectCreationSetupService setup) {
        this.setup = setup;
    }

    @GetMapping("/users/{userId}/project-creation-authorizations")
    @Operation(summary = "List a user's project creation authorization history")
    public List<ProjectCreationAuthorizationResponse> history(@PathVariable UUID userId,
            @AuthenticationPrincipal WorkSyncPrincipal principal) {
        return setup.authorizationHistory(actor(principal), userId);
    }

    @PostMapping("/users/{userId}/project-creation-authorizations")
    @Operation(summary = "Issue a structured project creation authorization")
    public ResponseEntity<ProjectCreationAuthorizationResponse> issue(@PathVariable UUID userId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody IssueProjectCreationAuthorizationRequest request) {
        var result = setup.issueAuthorization(actor(principal), userId,
                parseIdempotencyKey(idempotencyKey), request);
        ResponseEntity.BodyBuilder response = ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .eTag(etag(result.authorization().revision()));
        if (result.replayed()) response.header("Idempotency-Replayed", "true");
        return response.body(result.authorization());
    }

    @PatchMapping("/project-creation-authorizations/{authorizationId}")
    @Operation(summary = "Update or revoke a project creation authorization")
    public ResponseEntity<ProjectCreationAuthorizationResponse> updateAuthorization(
            @PathVariable UUID authorizationId, @AuthenticationPrincipal WorkSyncPrincipal principal,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestBody PatchProjectCreationAuthorizationRequest request) {
        ProjectCreationAuthorizationResponse response = setup.updateAuthorization(actor(principal),
                authorizationId, parseRevision(ifMatch), request);
        return ResponseEntity.ok().eTag(etag(response.revision())).body(response);
    }

    @PatchMapping("/projects/{projectId}/setup-policy")
    @Operation(summary = "Set server-enforced setup delegation restrictions")
    public ResponseEntity<ProjectSetupResponse> updateSetupPolicy(@PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestBody UpdateProjectSetupPolicyRequest request) {
        ProjectSetupResponse response = setup.updateSetupPolicy(actor(principal), projectId,
                parseRevision(ifMatch), request);
        return ResponseEntity.ok().eTag(etag(response.setupRevision())).body(response);
    }

    private static UUID actor(WorkSyncPrincipal principal) {
        if (principal == null || principal.userId() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return principal.userId();
    }

    private static String etag(long revision) {
        return "\"" + revision + "\"";
    }

    private static long parseRevision(String value) {
        if (value == null || value.isBlank()) {
            throw new com.eclectics.worksync.projects.exception.ProjectCreationSetupException(
                    HttpStatus.PRECONDITION_REQUIRED, "SETUP_PRECONDITION_REQUIRED", "If-Match is required");
        }
        if (!value.matches("\"[1-9][0-9]*\"")) {
            throw new com.eclectics.worksync.projects.exception.ProjectCreationSetupException(
                    HttpStatus.BAD_REQUEST, "INVALID_SETUP_REQUEST", "Invalid If-Match header");
        }
        try {
            return Long.parseLong(value.substring(1, value.length() - 1));
        } catch (NumberFormatException invalid) {
            throw new com.eclectics.worksync.projects.exception.ProjectCreationSetupException(
                    HttpStatus.BAD_REQUEST, "INVALID_SETUP_REQUEST", "Invalid If-Match header");
        }
    }

    private static UUID parseIdempotencyKey(String value) {
        if (value == null || value.isBlank()) {
            throw new com.eclectics.worksync.projects.exception.ProjectCreationSetupException(
                    HttpStatus.BAD_REQUEST, "IDEMPOTENCY_KEY_REQUIRED", "Idempotency-Key is required");
        }
        if (!value.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
            throw new com.eclectics.worksync.projects.exception.ProjectCreationSetupException(
                    HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY", "A valid RFC 4122 Idempotency-Key is required");
        }
        UUID key = UUID.fromString(value);
        if (key.variant() != 2 || key.version() < 1 || key.version() > 8) {
            throw new com.eclectics.worksync.projects.exception.ProjectCreationSetupException(
                    HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY", "A valid RFC 4122 Idempotency-Key is required");
        }
        return key;
    }
}
