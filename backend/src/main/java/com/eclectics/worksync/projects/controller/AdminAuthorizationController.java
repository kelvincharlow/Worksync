package com.eclectics.worksync.projects.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.projects.authorization.*;
import java.util.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/v1/admin")
public class AdminAuthorizationController {
    private final DynamicAuthorizationService service;
    public AdminAuthorizationController(DynamicAuthorizationService service){this.service=service;}
    @GetMapping("/authorization/default-profiles") public Object defaults(@AuthenticationPrincipal WorkSyncPrincipal actor){return service.defaults(ProjectPermissionAdministrationController.actor(actor));}
    @PutMapping("/authorization/default-profiles/{key}") public Object defaults(@PathVariable String key,@AuthenticationPrincipal WorkSyncPrincipal actor,@RequestBody byte[] body){var q=ProjectPermissionAdministrationController.request(body,"expectedRevision","grants","reason");return service.defaultProfile(ProjectPermissionAdministrationController.actor(actor),key,q.expectedRevision(),q.grants(),q.reason());}
    @GetMapping("/authorization/delegation-ceiling") public Object ceiling(@AuthenticationPrincipal WorkSyncPrincipal actor){return service.limitState(null,ProjectPermissionAdministrationController.actor(actor));}
    @GetMapping("/projects/{projectId}/authorization-limits") public Object ceiling(@PathVariable String projectId,@AuthenticationPrincipal WorkSyncPrincipal actor){return service.limitState(ProjectPermissionAdministrationController.id(projectId),ProjectPermissionAdministrationController.actor(actor));}
    @PutMapping("/authorization/delegation-ceiling") public Object ceiling(@AuthenticationPrincipal WorkSyncPrincipal actor,@RequestBody byte[] body){var q=ProjectPermissionAdministrationController.request(body,"expectedRevision","grants","reason");return service.limit(null,ProjectPermissionAdministrationController.actor(actor),q.expectedRevision(),q.grants(),q.reason());}
    @PutMapping("/projects/{projectId}/authorization-limits") public Object ceiling(@PathVariable String projectId,@AuthenticationPrincipal WorkSyncPrincipal actor,@RequestBody byte[] body){var q=ProjectPermissionAdministrationController.request(body,"expectedRevision","grants","reason");return service.limit(ProjectPermissionAdministrationController.id(projectId),ProjectPermissionAdministrationController.actor(actor),q.expectedRevision(),q.grants(),q.reason());}
    @GetMapping("/governance-audit") public Object audit(@AuthenticationPrincipal WorkSyncPrincipal actor,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return service.audit(null,ProjectPermissionAdministrationController.actor(actor),page,size);}
}
