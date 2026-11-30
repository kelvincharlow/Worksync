package com.eclectics.worksync.projects.controller;
import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.service.ProjectMilestoneService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.*;
import jakarta.validation.Valid;
import java.util.UUID;
import java.util.regex.Pattern;
import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/projects/{projectId}/milestones")
@SecurityRequirement(name="bearerAuth")
public class ProjectMilestoneController {
    private static final Pattern UUID_TEXT=Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    /** Validate raw path text before UUID conversion; no global converter or JSON behavior changes. */
    private static UUID canonicalUuid(String value){
        if(value==null || !UUID_TEXT.matcher(value).matches())throw new IllegalArgumentException("Invalid milestone path UUID");
        return UUID.fromString(value);
    }
    private final ProjectMilestoneService service;
    public ProjectMilestoneController(ProjectMilestoneService service){this.service=service;}
    @GetMapping @ApiResponse(responseCode="200",content=@Content(schema=@Schema(anyOf={MilestonePageResponse.class,ClientMilestonePageResponse.class})))
    public Object list(@Parameter(schema=@Schema(type="string",format="uuid")) @PathVariable String projectId,@AuthenticationPrincipal WorkSyncPrincipal actor,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return service.list(canonicalUuid(projectId),actor.userId(),page,size);}
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public MilestoneResponse create(@Parameter(schema=@Schema(type="string",format="uuid")) @PathVariable String projectId,@AuthenticationPrincipal WorkSyncPrincipal actor,@Valid @RequestBody CreateMilestoneRequest request){
        return service.create(canonicalUuid(projectId),actor.userId(),request);
    }
    @PatchMapping("/{milestoneId}")
    public MilestoneResponse update(@Parameter(schema=@Schema(type="string",format="uuid")) @PathVariable String projectId,@Parameter(schema=@Schema(type="string",format="uuid")) @PathVariable String milestoneId,@AuthenticationPrincipal WorkSyncPrincipal actor,@RequestBody UpdateMilestoneRequest request){
        return service.update(canonicalUuid(projectId),canonicalUuid(milestoneId),actor.userId(),request);
    }
}
