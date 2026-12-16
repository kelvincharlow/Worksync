package com.eclectics.worksync.projects.authorization;
import com.eclectics.worksync.projects.entity.ProjectAction;
import java.util.Objects;
public record ProjectPermissionGrant(ProjectAction action, PermissionScope scope, PermissionAuthority authority) {
    public ProjectPermissionGrant { Objects.requireNonNull(action); Objects.requireNonNull(scope); Objects.requireNonNull(authority); }
}
