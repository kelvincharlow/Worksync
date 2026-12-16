package com.eclectics.worksync.projects.authorization;

import com.eclectics.worksync.projects.dto.ProjectMemberAccess;
import com.eclectics.worksync.projects.entity.*;
import java.util.*;

/** P1 code-owned compatibility profiles, not configurable grants.
 * Trusted callers first obtain current ACTIVE account and membership from the database.
 * Legacy Work Items actions still require module-owned record and lifecycle checks.
 */
public final class ProjectAuthorization {
    private ProjectAuthorization() { }
    public static boolean isRead(ProjectAction action) {
        return switch (Objects.requireNonNull(action)) {
            case VIEW_GOVERNANCE_AUDIT, VIEW_INTERNAL_WORK, VIEW_PROJECT_PREFERENCES, VIEW_PROJECT,
                 VIEW_PROJECT_TEAM, VIEW_PROJECT_CONFIGURATION, VIEW_PROJECT_MILESTONES -> true;
            default -> false;
        };
    }
    public static boolean isSafeLifecycleRead(ProjectAction action) {
        return action == ProjectAction.VIEW_PROJECT;
    }
    public static boolean allowsForStatus(ProjectStatus status, ProjectAction action) {
        return switch (Objects.requireNonNull(status)) {
            case ACTIVE -> true;
            case ARCHIVED -> isRead(action) || action == ProjectAction.VIEW_DELIVERY;
            case PENDING_SETUP, CANCELLED -> isSafeLifecycleRead(action);
        };
    }
    /** Profile common to all responsibilities; stable legacy adapter. */
    public static boolean baseAllows(ProjectRole role, boolean owner, ProjectAction action) {
        Objects.requireNonNull(role);
        return switch (Objects.requireNonNull(action)) {
            case VIEW_PROJECT -> true;
            case VIEW_PROJECT_PREFERENCES, UPDATE_PROJECT_PREFERENCES -> role == ProjectRole.MEMBER;
            case VIEW_PROJECT_TEAM, VIEW_PROJECT_CONFIGURATION, VIEW_PROJECT_MILESTONES,
                 VIEW_INTERNAL_WORK, REPORT_BUG, VERIFY_DESIGNATED_BUG -> role != ProjectRole.VIEWER;
            case UPDATE_PROJECT_MEMBER, REMOVE_PROJECT_MEMBER, UPDATE_PROJECT_DETAILS,
                 SELECT_ELIGIBLE_USERS, ADD_PROJECT_MEMBER, UPDATE_PROJECT_CONFIGURATION,
                 CREATE_PROJECT_MILESTONE, UPDATE_PROJECT_MILESTONE -> role == ProjectRole.MANAGER;
            // Preserve ownership behavior in P1; Admin-only transfer belongs to later cutover.
            case UPDATE_PROJECT_MANAGER, REMOVE_PROJECT_MANAGER, ADD_PROJECT_MANAGER,
                 ARCHIVE_PROJECT -> role == ProjectRole.MANAGER && owner;
            case TRANSFER_PROJECT_OWNERSHIP -> false;
            default -> false;
        };
    }
    private static boolean roleAllows(ProjectRole role, ProjectResponsibility responsibility,
                                      boolean owner, ProjectAction action) {
        boolean planner = role == ProjectRole.MANAGER
                || (role == ProjectRole.MEMBER && responsibility == ProjectResponsibility.TECHNICAL_LEAD);
        return switch (action) {
            // Existing endpoint separately enforces publication-safe delivery responses.
            case VIEW_DELIVERY -> true;
            case CREATE_EPIC, CREATE_STORY, CREATE_TASK, ASSIGN_WORK, TRIAGE_BUG,
                 DESIGNATE_BUG_VERIFIER -> planner;
            case UPDATE_ASSIGNED_WORK -> planner
                    || (role == ProjectRole.MEMBER && responsibility == ProjectResponsibility.DEVELOPER);
            default -> baseAllows(role, owner, action);
        };
    }
    public static PermissionScope scope(ProjectAction action) {
        return switch (Objects.requireNonNull(action)) {
            case VIEW_PROJECT_PREFERENCES, UPDATE_PROJECT_PREFERENCES -> PermissionScope.OWN;
            case UPDATE_ASSIGNED_WORK, VERIFY_DESIGNATED_BUG -> PermissionScope.ASSIGNED;
            default -> PermissionScope.PROJECT;
        };
    }
    private static boolean valid(ProjectMemberAccess member) {
        return member != null && member.projectId() != null && member.userId() != null
                && member.role() != null && member.projectStatus() != null
                && (member.role() == ProjectRole.MEMBER ? member.responsibility() != null : member.responsibility() == null)
                && (!member.isOwner() || member.role() == ProjectRole.MANAGER);
    }
    /** Role eligibility only; preserve access-denied versus archived exception ordering. */
    public static boolean eligible(ProjectMemberAccess member, ProjectAction action) {
        Objects.requireNonNull(action);
        return valid(member) && roleAllows(member.role(), member.responsibility(), member.isOwner(), action);
    }
    /** Trusted scope-aware policy check, not a substitute for record/ACTIVE-account validation. */
    public static boolean permits(ProjectMemberAccess member, UUID projectId, UUID actorId,
                                  ProjectAction action, PermissionScope requestedScope,
                                  PermissionAuthority authority, ProjectPermissionContext context) {
        if (!valid(member) || !member.projectId().equals(projectId) || !member.userId().equals(actorId)
                || authority != PermissionAuthority.EXERCISE || requestedScope == null || action == null
                || context == null || !member.projectId().equals(context.projectId())) return false;
        if (requestedScope != PermissionScope.PROJECT && !member.userId().equals(context.subjectUserId())) return false;
        return eligible(member, action) && scope(action) == requestedScope
                && allowsForStatus(member.projectStatus(), action);
    }
    /** Typed exercise grants only; P1 deliberately grants no configurable administration. */
    public static Set<ProjectPermissionGrant> exerciseGrants(ProjectMemberAccess member) {
        if (!valid(member)) return Set.of();
        Set<ProjectPermissionGrant> grants = new HashSet<>();
        for (ProjectAction action : ProjectAction.values()) {
            if (eligible(member, action) && allowsForStatus(member.projectStatus(), action)) {
                grants.add(new ProjectPermissionGrant(action, scope(action), PermissionAuthority.EXERCISE));
            }
        }
        return Set.copyOf(grants);
    }

    /** Existing response intentionally omits delivery and feature-disabled creation hints. */
    public static Set<ProjectAction> advertised(ProjectRole role, ProjectResponsibility responsibility,
            boolean owner, ProjectStatus status, Set<ProjectWorkType> types) {
        EnumSet<ProjectAction> actions = EnumSet.noneOf(ProjectAction.class);
        actions.addAll(advertisedBase(role, owner, status));
        if (role == ProjectRole.VIEWER || status != ProjectStatus.ACTIVE) return Collections.unmodifiableSet(actions);
        for (ProjectAction action : List.of(ProjectAction.ASSIGN_WORK, ProjectAction.TRIAGE_BUG,
                ProjectAction.DESIGNATE_BUG_VERIFIER, ProjectAction.UPDATE_ASSIGNED_WORK,
                ProjectAction.CREATE_EPIC, ProjectAction.CREATE_STORY, ProjectAction.CREATE_TASK)) {
            if (roleAllows(role, responsibility, owner, action)) actions.add(action);
        }
        if (!types.contains(ProjectWorkType.EPIC)) actions.remove(ProjectAction.CREATE_EPIC);
        if (!types.contains(ProjectWorkType.STORY)) actions.remove(ProjectAction.CREATE_STORY);
        if (!types.contains(ProjectWorkType.TASK)) actions.remove(ProjectAction.CREATE_TASK);
        if (!types.contains(ProjectWorkType.BUG)) actions.remove(ProjectAction.REPORT_BUG);
        return Collections.unmodifiableSet(actions);
    }
    public static Set<ProjectAction> advertisedBase(ProjectRole role, boolean owner, ProjectStatus status) {
        Objects.requireNonNull(status);
        EnumSet<ProjectAction> actions = EnumSet.noneOf(ProjectAction.class);
        for (ProjectAction action : ProjectAction.values())
            if (baseAllows(role, owner, action) && allowsForStatus(status, action)) actions.add(action);
        return Collections.unmodifiableSet(actions);
    }
}
