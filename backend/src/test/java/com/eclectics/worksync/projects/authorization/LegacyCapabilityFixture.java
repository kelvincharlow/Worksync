// Frozen pre-P1 oracle: intentionally independent of the new evaluator.
package com.eclectics.worksync.projects.authorization;
import com.eclectics.worksync.projects.entity.*;

import java.util.*;

/** Independent compatibility oracle, excluding the approved P3 Administrator-only transfer change.
 * Work Items/delivery/configuration are not enabled by these presentation hints.
 */
final class LegacyCapabilityFixture {
    private LegacyCapabilityFixture() { }

    public static boolean roleAllows(ProjectRole role,boolean isOwner,ProjectAction action) {
        Objects.requireNonNull(role);
        return switch(action) {
            case VIEW_PROJECT -> true;
            case VIEW_PROJECT_PREFERENCES,UPDATE_PROJECT_PREFERENCES -> role==ProjectRole.MEMBER;
            case VIEW_PROJECT_TEAM,VIEW_PROJECT_CONFIGURATION,VIEW_PROJECT_MILESTONES -> role!=ProjectRole.VIEWER;
            case UPDATE_PROJECT_MEMBER,REMOVE_PROJECT_MEMBER,UPDATE_PROJECT_DETAILS,SELECT_ELIGIBLE_USERS,ADD_PROJECT_MEMBER,UPDATE_PROJECT_CONFIGURATION,CREATE_PROJECT_MILESTONE,UPDATE_PROJECT_MILESTONE -> role==ProjectRole.MANAGER;
            case UPDATE_PROJECT_MANAGER,REMOVE_PROJECT_MANAGER,ADD_PROJECT_MANAGER,ARCHIVE_PROJECT -> role==ProjectRole.MANAGER && isOwner;
            case TRANSFER_PROJECT_OWNERSHIP -> false;
            case VIEW_INTERNAL_WORK, REPORT_BUG, VERIFY_DESIGNATED_BUG -> role!=ProjectRole.VIEWER;
            case CREATE_EPIC, CREATE_STORY, ASSIGN_WORK, TRIAGE_BUG, DESIGNATE_BUG_VERIFIER,
                 CREATE_TASK, UPDATE_ASSIGNED_WORK -> false; // Responsibility-aware calculation below.
            default -> false; // Planned Work Items/delivery operations are never advertised here.
        };
    }

    public static Set<ProjectAction> availableActions(ProjectRole role, ProjectResponsibility responsibility,
            boolean owner, ProjectStatus status, Set<ProjectWorkType> types) {
        EnumSet<ProjectAction> result=EnumSet.noneOf(ProjectAction.class);
        result.addAll(availableActions(role,owner,status));
        if(role==ProjectRole.VIEWER)return Collections.unmodifiableSet(result);
        boolean manager=role==ProjectRole.MANAGER, lead=responsibility==ProjectResponsibility.TECHNICAL_LEAD;
        boolean dev=responsibility==ProjectResponsibility.DEVELOPER;
        if(status==ProjectStatus.ACTIVE) {
            if(manager||lead) result.addAll(EnumSet.of(ProjectAction.ASSIGN_WORK,ProjectAction.TRIAGE_BUG,ProjectAction.DESIGNATE_BUG_VERIFIER));
            if(manager||lead||dev) result.add(ProjectAction.UPDATE_ASSIGNED_WORK);
            if((manager||lead)&&types.contains(ProjectWorkType.EPIC))result.add(ProjectAction.CREATE_EPIC);
            if((manager||lead)&&types.contains(ProjectWorkType.STORY))result.add(ProjectAction.CREATE_STORY);
            if((manager||lead)&&types.contains(ProjectWorkType.TASK))result.add(ProjectAction.CREATE_TASK);
            if(!types.contains(ProjectWorkType.BUG))result.remove(ProjectAction.REPORT_BUG);
        }
        return Collections.unmodifiableSet(result);
    }
    public static boolean isRead(ProjectAction action) {
        return action==ProjectAction.VIEW_INTERNAL_WORK || action==ProjectAction.VIEW_PROJECT_PREFERENCES || action==ProjectAction.VIEW_PROJECT || action==ProjectAction.VIEW_PROJECT_TEAM || action==ProjectAction.VIEW_PROJECT_CONFIGURATION || action==ProjectAction.VIEW_PROJECT_MILESTONES;
    }
    public static Set<ProjectAction> availableActions(ProjectRole role,boolean isOwner,ProjectStatus status) {
        Objects.requireNonNull(status);
        EnumSet<ProjectAction> actions=EnumSet.noneOf(ProjectAction.class);
        for(var action:ProjectAction.values()) {
            boolean lifecycleSafe=status==ProjectStatus.PENDING_SETUP||status==ProjectStatus.CANCELLED
                    ? action==ProjectAction.VIEW_PROJECT : status==ProjectStatus.ACTIVE||isRead(action);
            if(roleAllows(role,isOwner,action) && lifecycleSafe) actions.add(action);
        }
        return Collections.unmodifiableSet(actions);
    }
}
