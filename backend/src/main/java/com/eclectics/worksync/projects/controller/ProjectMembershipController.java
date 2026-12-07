package com.eclectics.worksync.projects.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.service.ProjectMembershipService;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController @RequestMapping("/api/v1/projects/{projectId}/members/{userId}")
@SecurityRequirement(name="bearerAuth")
public class ProjectMembershipController {
    private static final Pattern UUID_TEXT=Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private final ProjectMembershipService service;
    public ProjectMembershipController(ProjectMembershipService service){this.service=service;}
    private static UUID id(String value){if(!UUID_TEXT.matcher(value).matches())throw new IllegalArgumentException("Invalid project member UUID");return UUID.fromString(value);}
    private static UUID actor(WorkSyncPrincipal user){if(user==null||user.userId()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);return user.userId();}
    @PatchMapping public ProjectMemberResponse update(@Parameter(schema=@Schema(type="string",format="uuid")) @PathVariable String projectId,
            @Parameter(schema=@Schema(type="string",format="uuid")) @PathVariable String userId,@AuthenticationPrincipal WorkSyncPrincipal user,@RequestBody UpdateProjectMemberRequest request){return service.update(id(projectId),actor(user),id(userId),request);}
    @DeleteMapping @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@Parameter(schema=@Schema(type="string",format="uuid")) @PathVariable String projectId,
            @Parameter(schema=@Schema(type="string",format="uuid")) @PathVariable String userId,@AuthenticationPrincipal WorkSyncPrincipal user,
            @RequestBody(required=false) byte[] body){if(body!=null&&body.length>0)throw new IllegalArgumentException("Membership removal is bodyless");service.remove(id(projectId),actor(user),id(userId));}
}
