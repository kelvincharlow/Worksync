package com.eclectics.worksync.projects.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.projects.dto.AdminProjectPageResponse;
import com.eclectics.worksync.projects.entity.ProjectStatus;
import com.eclectics.worksync.projects.service.AdminProjectDirectoryService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/admin/projects")
@SecurityRequirement(name="bearerAuth")
public class AdminProjectDirectoryController {
    private final AdminProjectDirectoryService directory;
    public AdminProjectDirectoryController(AdminProjectDirectoryService directory){this.directory=directory;}
    @GetMapping
    public AdminProjectPageResponse list(HttpServletRequest request,@AuthenticationPrincipal WorkSyncPrincipal principal,
            @RequestParam(required=false) ProjectStatus status,@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size) {
        if(principal==null||principal.userId()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        if(!java.util.Set.of("status","page","size").containsAll(request.getParameterMap().keySet())
                ||request.getParameterMap().values().stream().anyMatch(values->values.length!=1))
            throw new IllegalArgumentException("Unsupported directory filter");
        return directory.list(principal.userId(),status,page,size);
    }
}
