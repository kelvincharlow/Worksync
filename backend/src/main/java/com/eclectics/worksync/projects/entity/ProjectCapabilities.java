package com.eclectics.worksync.projects.entity;

import com.eclectics.worksync.projects.authorization.ProjectAuthorization;
import java.util.Set;

/** Stable response adapter over the shared P1 compatibility policy. */
public final class ProjectCapabilities {
    private ProjectCapabilities() { }
    public static boolean roleAllows(ProjectRole role, boolean owner, ProjectAction action) {
        return ProjectAuthorization.baseAllows(role, owner, action);
    }
    public static boolean isRead(ProjectAction action) { return ProjectAuthorization.isRead(action); }
    public static Set<ProjectAction> availableActions(ProjectRole role, boolean owner, ProjectStatus status) {
        return ProjectAuthorization.advertisedBase(role, owner, status);
    }
    public static Set<ProjectAction> availableActions(ProjectRole role, ProjectResponsibility responsibility,
            boolean owner, ProjectStatus status, Set<ProjectWorkType> types) {
        return ProjectAuthorization.advertised(role, responsibility, owner, status, types);
    }
}
