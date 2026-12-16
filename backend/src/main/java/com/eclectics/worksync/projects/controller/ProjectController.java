package com.eclectics.worksync.projects.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.service.ProjectCreationSetupService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/projects")
@SecurityRequirement(name = "bearerAuth")
@ApiResponses({
        @ApiResponse(responseCode = "400", description = "Invalid project or setup request",
                content = @Content(schema = @Schema(implementation = ProjectErrorResponse.class))),
        @ApiResponse(responseCode = "403", description = "Project setup access denied",
                content = @Content(schema = @Schema(implementation = ProjectErrorResponse.class))),
        @ApiResponse(responseCode = "404", description = "Project or authorization not found",
                content = @Content(schema = @Schema(implementation = ProjectErrorResponse.class))),
        @ApiResponse(responseCode = "409", description = "Authorization or lifecycle conflict",
                content = @Content(schema = @Schema(implementation = ProjectErrorResponse.class))),
        @ApiResponse(responseCode = "412", description = "Setup revision is stale",
                content = @Content(schema = @Schema(implementation = ProjectErrorResponse.class))),
        @ApiResponse(responseCode = "428", description = "If-Match is required",
                content = @Content(schema = @Schema(implementation = ProjectErrorResponse.class)))
})
public class ProjectController {
    private final ProjectCreationSetupService setup;

    public ProjectController(ProjectCreationSetupService setup) {
        this.setup = setup;
    }

    @PostMapping
    @Operation(summary = "Create a pending project using a structured creation authorization")
    public ResponseEntity<ProjectCreationReceiptResponse> create(
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreatePendingProjectRequest request) {
        var result = setup.createPending(actor(principal), parseIdempotencyKey(idempotencyKey), request);
        HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        ResponseEntity.BodyBuilder response = ResponseEntity.status(status);
        if (result.replayed()) response.header("Idempotency-Replayed", "true");
        return response.body(result.receipt());
    }

    @GetMapping("/creation-authorizations/me")
    @Operation(summary = "List the current user's available project creation authorizations")
    public java.util.List<ProjectCreationAuthorizationResponse> myAuthorizations(
            @AuthenticationPrincipal WorkSyncPrincipal principal) {
        return setup.myAuthorizations(actor(principal));
    }

    @GetMapping("/setup-assignments")
    @Operation(summary = "List pending projects assigned to the current setup operator")
    public ProjectSetupAssignmentPageResponse assignments(@AuthenticationPrincipal WorkSyncPrincipal principal,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return setup.assignments(actor(principal), page, size);
    }

    @GetMapping("/{projectId}/creation-receipt")
    @Operation(summary = "Read a safe creation receipt")
    public ProjectCreationReceiptResponse receipt(@PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal) {
        return setup.creationReceipt(actor(principal), projectId);
    }

    @GetMapping("/{projectId}/setup")
    @Operation(summary = "Read authoritative project setup state")
    public ResponseEntity<ProjectSetupResponse> getSetup(@PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal) {
        ProjectSetupResponse response = setup.getSetup(actor(principal), projectId);
        return ResponseEntity.ok().eTag(etag(response.setupRevision())).body(response);
    }

    @PatchMapping("/{projectId}/setup/basics")
    @Operation(summary = "Update pending project basics")
    public ResponseEntity<ProjectSetupResponse> updateBasics(@PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdatePendingProjectBasicsRequest request) {
        ProjectSetupResponse response = setup.updateBasics(actor(principal), projectId,
                parseRevision(ifMatch), request);
        return withEtag(response);
    }

    @PutMapping("/{projectId}/setup/methodology")
    @Operation(summary = "Confirm the supported project methodology")
    public ResponseEntity<ProjectSetupResponse> confirmMethodology(@PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody MethodologyConfirmationRequest request) {
        return withEtag(setup.confirmMethodology(actor(principal), projectId, parseRevision(ifMatch), request));
    }

    @PutMapping("/{projectId}/setup/configuration")
    @Operation(summary = "Replace pending project work-type and view configuration")
    public ResponseEntity<ProjectSetupResponse> updateConfiguration(@PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestBody ProjectSetupConfigurationRequest request) {
        return withEtag(setup.updateConfiguration(actor(principal), projectId, parseRevision(ifMatch), request));
    }

    @GetMapping("/{projectId}/setup/eligible-users")
    @Operation(summary = "List eligible active users for setup membership assignment")
    public EligibleUserPageResponse eligibleUsers(@PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        Page<com.eclectics.worksync.users.dto.UserSelection> result =
                setup.eligibleUsers(actor(principal), projectId, search, page, size);
        return EligibleUserPageResponse.from(result);
    }

    @PostMapping("/{projectId}/setup/members")
    @Operation(summary = "Assign one permanent non-Owner project membership")
    public ResponseEntity<ProjectMemberResponse> addMember(@PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestBody SetupMemberRequest request) {
        var result = setup.addSetupMember(actor(principal), projectId, parseRevision(ifMatch), request);
        return ResponseEntity.status(HttpStatus.CREATED).eTag(etag(result.setupRevision())).body(result.member());
    }

    @PutMapping("/{projectId}/setup/operator")
    @Operation(summary = "Assign or reassign the temporary setup operator")
    public ResponseEntity<ProjectSetupResponse> assignOperator(@PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody SetupOperatorAssignmentRequest request) {
        return withEtag(setup.assignOperator(actor(principal), projectId, parseRevision(ifMatch), request));
    }

    @PostMapping("/{projectId}/setup/activation")
    @Operation(summary = "Validate and activate a configured pending project")
    public ResponseEntity<ProjectSetupResponse> activate(@PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestBody(required = false) byte[] body) {
        rejectNonEmptyBody(body);
        return withEtag(setup.activate(actor(principal), projectId, parseRevision(ifMatch)));
    }

    @PostMapping("/{projectId}/setup/cancellation")
    @Operation(summary = "Cancel a pending project")
    public ResponseEntity<ProjectSetupResponse> cancel(@PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody CancelProjectSetupRequest request) {
        return withEtag(setup.cancel(actor(principal), projectId, parseRevision(ifMatch), request));
    }

    private static <T> ResponseEntity<T> withEtag(T response) {
        long revision = response instanceof ProjectSetupResponse value ? value.setupRevision()
                : ((ProjectCreationAuthorizationResponse) response).revision();
        return ResponseEntity.ok().eTag(etag(revision)).body(response);
    }

    private static String etag(long revision) {
        return "\"" + revision + "\"";
    }

    private static long parseRevision(String value) {
        if (value == null || value.isBlank()) {
            throw new com.eclectics.worksync.projects.exception.ProjectCreationSetupException(
                    HttpStatus.PRECONDITION_REQUIRED, "SETUP_PRECONDITION_REQUIRED",
                    "If-Match is required");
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

    private static void rejectNonEmptyBody(byte[] body) {
        if (body != null && body.length > 0) {
            throw new com.eclectics.worksync.projects.exception.ProjectCreationSetupException(
                    HttpStatus.BAD_REQUEST, "INVALID_SETUP_REQUEST", "Activation does not accept a request body");
        }
    }

    private static UUID actor(WorkSyncPrincipal principal) {
        if (principal == null || principal.userId() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return principal.userId();
    }
}
