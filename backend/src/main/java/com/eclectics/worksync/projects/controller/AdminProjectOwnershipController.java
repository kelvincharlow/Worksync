package com.eclectics.worksync.projects.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.projects.dto.ProjectOwnershipResponse;
import com.eclectics.worksync.projects.dto.TransferOwnershipRequest;
import com.eclectics.worksync.projects.dto.AdminArchiveOverrideRequest;
import com.eclectics.worksync.projects.service.ProjectOwnershipService;
import com.eclectics.worksync.projects.service.ProjectArchiveService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/admin/projects")
@SecurityRequirement(name = "bearerAuth")
public class AdminProjectOwnershipController {
    private final ProjectOwnershipService ownership;
    private final ProjectArchiveService archives;

    public AdminProjectOwnershipController(ProjectOwnershipService ownership, ProjectArchiveService archives) {
        this.ownership = ownership;
        this.archives = archives;
    }

    @PutMapping("/{projectId}/owner")
    public ProjectOwnershipResponse appoint(@PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @Valid @RequestBody TransferOwnershipRequest request) {
        return ownership.appoint(projectId, actor(principal), request);
    }

    @PostMapping("/{projectId}/ownership-transfer")
    public ProjectOwnershipResponse transfer(@PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @Valid @RequestBody TransferOwnershipRequest request) {
        return ownership.transfer(projectId, actor(principal), request);
    }

    @PostMapping("/{projectId}/archive-override")
    public ProjectOwnershipResponse archiveOverride(@PathVariable UUID projectId,
            @AuthenticationPrincipal WorkSyncPrincipal principal,
            @Valid @RequestBody AdminArchiveOverrideRequest request) {
        return archives.archiveOverride(projectId, actor(principal), request);
    }

    private UUID actor(WorkSyncPrincipal principal) {
        if (principal == null || principal.userId() == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return principal.userId();
    }
}
