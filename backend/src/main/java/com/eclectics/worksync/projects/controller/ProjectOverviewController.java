package com.eclectics.worksync.projects.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.projects.dto.ProjectOverviewResponse;
import com.eclectics.worksync.projects.service.ProjectOverviewService;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/overview")
@SecurityRequirement(name = "bearerAuth")
public class ProjectOverviewController {
    private static final Pattern UUID_TEXT = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private final ProjectOverviewService service;
    public ProjectOverviewController(ProjectOverviewService service) { this.service = service; }

    @GetMapping
    public ProjectOverviewResponse get(
            @Parameter(schema = @Schema(type = "string", format = "uuid")) @PathVariable String projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal) {
        if (principal == null || principal.userId() == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        if (!UUID_TEXT.matcher(projectId).matches()) throw new IllegalArgumentException("Invalid project UUID");
        return service.get(UUID.fromString(projectId), principal.userId());
    }
}
