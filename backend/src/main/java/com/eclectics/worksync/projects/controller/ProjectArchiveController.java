package com.eclectics.worksync.projects.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.projects.dto.ProjectResponse;
import com.eclectics.worksync.projects.service.ProjectArchiveService;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.util.UUID;
import java.io.IOException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.regex.Pattern;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/v1/projects/{projectId}/archive")
@SecurityRequirement(name="bearerAuth")
public class ProjectArchiveController {
    private static final Pattern UUID_TEXT=Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private final ProjectArchiveService service;
    public ProjectArchiveController(ProjectArchiveService service){this.service=service;}
    @PatchMapping
    public ProjectResponse archive(@Parameter(schema=@Schema(type="string",format="uuid")) @PathVariable String projectId,
            @AuthenticationPrincipal WorkSyncPrincipal actor,HttpServletRequest request) throws IOException {
        if(request.getInputStream().read()!=-1)throw new IllegalArgumentException("Archive is bodyless");
        if(!UUID_TEXT.matcher(projectId).matches())throw new IllegalArgumentException("Invalid project UUID");
        return service.archive(UUID.fromString(projectId),actor.userId());
    }
}
