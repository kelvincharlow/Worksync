package com.eclectics.worksync.projects.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.projects.authorization.*;
import java.util.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/projects/{projectId}")
public class ProjectPermissionAdministrationController {
    private final DynamicAuthorizationService service;
    public ProjectPermissionAdministrationController(DynamicAuthorizationService service){this.service=service;}
    static UUID id(String text){if(text==null||!text.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"))throw new IllegalArgumentException("Invalid UUID");return UUID.fromString(text);}
    static UUID actor(WorkSyncPrincipal actor){if(actor==null)throw new com.eclectics.worksync.projects.exception.ProjectAccessDeniedException();return actor.userId();}
    static PolicyRequest request(byte[] body,String...fields){return PolicyRequest.parse(body,Set.of(fields));}
    @GetMapping("/permission-profiles") public Object profiles(@PathVariable String projectId,@AuthenticationPrincipal WorkSyncPrincipal actor){return service.profiles(id(projectId),actor(actor));}
    @PutMapping("/permission-profiles/{key}") public Object profile(@PathVariable String projectId,@PathVariable String key,@AuthenticationPrincipal WorkSyncPrincipal actor,@RequestBody byte[] body){var q=request(body,"expectedRevision","inherit","grants","reason");return service.profile(id(projectId),actor(actor),key,q.expectedRevision(),q.inherit(),q.grants(),q.reason(),false);}
    @PostMapping("/permission-profiles/{key}/impact") public Object profileImpact(@PathVariable String projectId,@PathVariable String key,@AuthenticationPrincipal WorkSyncPrincipal actor,@RequestBody byte[] body){var q=request(body,"expectedRevision","inherit","grants","reason");return service.profile(id(projectId),actor(actor),key,q.expectedRevision(),q.inherit(),q.grants(),q.reason(),true);}
    @GetMapping("/permission-bundles") public Object bundles(@PathVariable String projectId,@AuthenticationPrincipal WorkSyncPrincipal actor){return service.bundles(id(projectId),actor(actor));}
    @PostMapping("/permission-bundles") public Object createBundle(@PathVariable String projectId,@AuthenticationPrincipal WorkSyncPrincipal actor,@RequestBody byte[] body){var q=request(body,"expectedRevision","name","state","grants","reason");return service.bundle(id(projectId),actor(actor),null,q.name(),q.state(),q.expectedRevision(),q.grants(),q.reason());}
    @PatchMapping("/permission-bundles/{bundleId}") public Object updateBundle(@PathVariable String projectId,@PathVariable String bundleId,@AuthenticationPrincipal WorkSyncPrincipal actor,@RequestBody byte[] body){var q=request(body,"expectedRevision","name","state","grants","reason");return service.bundle(id(projectId),actor(actor),id(bundleId),q.name(),q.state(),q.expectedRevision(),q.grants(),q.reason());}
    @PutMapping("/members/{userId}/permission-bundles/{bundleId}") public void assign(@PathVariable String projectId,@PathVariable String userId,@PathVariable String bundleId,@AuthenticationPrincipal WorkSyncPrincipal actor,@RequestBody byte[] body){var q=request(body,"reason");service.assign(id(projectId),actor(actor),id(userId),id(bundleId),true,q.reason());}
    @DeleteMapping("/members/{userId}/permission-bundles/{bundleId}") public void revoke(@PathVariable String projectId,@PathVariable String userId,@PathVariable String bundleId,@AuthenticationPrincipal WorkSyncPrincipal actor,@RequestBody byte[] body){var q=request(body,"reason");service.assign(id(projectId),actor(actor),id(userId),id(bundleId),false,q.reason());}
    @GetMapping("/members/{userId}/permission-administration") public Object delegation(@PathVariable String projectId,@PathVariable String userId,@AuthenticationPrincipal WorkSyncPrincipal actor){return service.administration(id(projectId),actor(actor),id(userId));}
    @PutMapping("/members/{userId}/permission-administration") public void delegate(@PathVariable String projectId,@PathVariable String userId,@AuthenticationPrincipal WorkSyncPrincipal actor,@RequestBody byte[] body){var q=request(body,"grants","reason");service.delegate(id(projectId),actor(actor),id(userId),q.grants(),q.reason());}
    @GetMapping("/permission-authority/me") public Object authority(@PathVariable String projectId,@AuthenticationPrincipal WorkSyncPrincipal actor){return service.capabilities(id(projectId),actor(actor));}
    @GetMapping("/governance-audit") public Object audit(@PathVariable String projectId,@AuthenticationPrincipal WorkSyncPrincipal actor,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return service.audit(id(projectId),actor(actor),page,size);}
}
