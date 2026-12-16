package com.eclectics.worksync.projects.service;
import com.eclectics.worksync.projects.dto.ProjectMemberAccess;
import com.eclectics.worksync.projects.entity.ProjectAction;
import java.util.UUID;
/** Trusted in-process contract. Actor UUID comes from WorkSyncPrincipal, never an HTTP body.
 * Capability checks do not authorize a particular work record or enable optional work features.
 * M3 must enforce enabled-type policy, assignee ownership, designated verifier and bug state.
 * Lead-to-QA-only verifier designation needs actor/candidate snapshots; eligible != authorized to designate.
 * Guard methods without an actor parameter never replace requireAction/getMemberAccess.
 */
public interface ProjectAccessService {
    /** MANDATORY writable READ_COMMITTED. Lifecycle -> Project lock, held through caller commit.
     * Call before reading/locking Work Items. null creationType means completion of existing work.
     */
    void lockForMutation(UUID projectId, UUID actorUserId, ProjectAction action, String creationType);
    void requireAction(UUID projectId, UUID actorUserId, ProjectAction action);
    /** New trusted P1 contract. Mutations must first enter lockForMutation in the outer transaction.
     * Owning module supplies current project-scoped record context and keeps its business checks.
     * Existing requireAction remains the legacy compatibility gate, not an assignee authorization.
     */
    default void requireScopedAction(UUID projectId, UUID actorUserId, ProjectAction action,
            com.eclectics.worksync.projects.authorization.PermissionScope scope,
            com.eclectics.worksync.projects.authorization.PermissionAuthority authority,
            com.eclectics.worksync.projects.authorization.ProjectPermissionContext context) {
        requireAction(projectId, actorUserId, action);
        var current = getMemberAccess(projectId, actorUserId);
        if (!com.eclectics.worksync.projects.authorization.ProjectAuthorization.permits(
                current, projectId, actorUserId, action, scope, authority, context))
            throw new com.eclectics.worksync.projects.exception.ProjectAccessDeniedException();
    }
    default java.util.Set<ProjectAction> availableActions(ProjectMemberAccess member,java.util.Set<com.eclectics.worksync.projects.entity.ProjectWorkType> types) {
        return com.eclectics.worksync.projects.entity.ProjectCapabilities.availableActions(member.role(),member.responsibility(),member.isOwner(),member.projectStatus(),types);
    }
    default com.eclectics.worksync.projects.dto.ProjectPermissionsResponse permissions(ProjectMemberAccess member,
            com.eclectics.worksync.projects.dto.ProjectConfigurationResponse configuration) {
        if(member.role()==com.eclectics.worksync.projects.entity.ProjectRole.VIEWER)throw new IllegalArgumentException("Viewer requires safe response");
        return new com.eclectics.worksync.projects.dto.ProjectPermissionsResponse(member.role(),member.responsibility(),member.isOwner(),
            availableActions(member,configuration.enabledWorkTypes().stream().map(com.eclectics.worksync.projects.entity.ProjectWorkType::valueOf).collect(java.util.stream.Collectors.toSet())).stream().map(Enum::name).sorted().toList(),configuration);
    }
    void requireWritable(UUID projectId);
    void requireAssignableMember(UUID projectId, UUID targetUserId);
    void requireEligibleVerifier(UUID projectId, UUID fixerUserId, UUID verifierUserId);
    ProjectMemberAccess getMemberAccess(UUID projectId, UUID actorUserId);
}
