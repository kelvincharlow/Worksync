package com.eclectics.worksync.projects.dto;

import com.eclectics.worksync.projects.entity.ProjectAction;
import java.util.List;

/** Safe permission projection for projects that are not available as a workspace. */
public record ProjectLifecyclePermissionsResponse(
        com.eclectics.worksync.projects.entity.ProjectRole role,
        com.eclectics.worksync.projects.entity.ProjectResponsibility responsibility,
        boolean isOwner,
        List<String> actions) {
    public static ProjectLifecyclePermissionsResponse from(ProjectMemberAccess member) {
        return new ProjectLifecyclePermissionsResponse(member.role(), member.responsibility(), member.isOwner(),
                List.of(ProjectAction.VIEW_PROJECT.name()));
    }
}
