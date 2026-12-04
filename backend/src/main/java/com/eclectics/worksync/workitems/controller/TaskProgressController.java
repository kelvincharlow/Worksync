package com.eclectics.worksync.workitems.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.workitems.dto.TaskProgressResponse;
import com.eclectics.worksync.workitems.service.TaskProgressService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/task-progress")
@SecurityRequirement(name = "bearerAuth")
public class TaskProgressController {
    private static final Pattern UUID_TEXT = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private final TaskProgressService progress;
    public TaskProgressController(TaskProgressService progress) { this.progress = progress; }
    @GetMapping
    public TaskProgressResponse get(@PathVariable String projectId,
                                   @AuthenticationPrincipal WorkSyncPrincipal principal) {
        if (principal == null || principal.userId() == null)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        if (!UUID_TEXT.matcher(projectId).matches()) throw new IllegalArgumentException("Invalid project UUID");
        return progress.get(UUID.fromString(projectId), principal.userId());
    }
}
