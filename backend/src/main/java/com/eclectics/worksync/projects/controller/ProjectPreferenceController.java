package com.eclectics.worksync.projects.controller;
import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.service.ProjectPreferenceService;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/projects/{projectId}/preferences/me")
@SecurityRequirement(name="bearerAuth")
public class ProjectPreferenceController {
 private static final Pattern UUID_TEXT=Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
 private final ProjectPreferenceService service;
 public ProjectPreferenceController(ProjectPreferenceService service){this.service=service;}
 private UUID id(String raw){if(!UUID_TEXT.matcher(raw).matches())throw new IllegalArgumentException("Invalid project UUID");return UUID.fromString(raw);}
 @GetMapping public ProjectPreferenceResponse get(@Parameter(schema=@Schema(type="string",format="uuid")) @PathVariable String projectId,@AuthenticationPrincipal WorkSyncPrincipal actor){return service.get(id(projectId),actor.userId());}
 @PatchMapping public ProjectPreferenceResponse update(@Parameter(schema=@Schema(type="string",format="uuid")) @PathVariable String projectId,@AuthenticationPrincipal WorkSyncPrincipal actor,@RequestBody UpdateProjectPreferenceRequest request){return service.update(id(projectId),actor.userId(),request);}
}
