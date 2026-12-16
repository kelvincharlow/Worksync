package com.eclectics.worksync.projects.authorization;

import com.eclectics.worksync.projects.entity.*;
import com.eclectics.worksync.projects.dto.ProjectMemberAccess;
import java.util.*;

/** Only implemented operations. Protected designation/audience rules are never configurable. */
public final class PermissionCatalog {
    private PermissionCatalog() { }
    public static final Set<ProjectAction> PROTECTED = Set.of(ProjectAction.VIEW_PROJECT, ProjectAction.VIEW_DELIVERY,
            ProjectAction.TRANSFER_PROJECT_OWNERSHIP, ProjectAction.ARCHIVE_PROJECT,
            ProjectAction.ADD_PROJECT_MANAGER, ProjectAction.UPDATE_PROJECT_MANAGER, ProjectAction.REMOVE_PROJECT_MANAGER);
    public static String profile(ProjectMemberAccess m) {
        return m.role()==ProjectRole.MEMBER ? m.responsibility().name() : m.role().name();
    }
    public static boolean configurable(ProjectAction a) { return !PROTECTED.contains(a); }
    public static void validate(ProjectPermissionGrant g, boolean administration) {
        if(g==null || !configurable(g.action()) || !(g.scope()==ProjectAuthorization.scope(g.action())||(g.action()==ProjectAction.UPDATE_ASSIGNED_WORK&&g.scope()==PermissionScope.PROJECT))
                || (administration ? g.authority()==PermissionAuthority.EXERCISE : g.authority()!=PermissionAuthority.EXERCISE))
            throw new IllegalArgumentException("Unsupported permission grant");
    }
    public static Set<ProjectPermissionGrant> defaults(String key) {
        ProjectRole role=key.equals("MANAGER")?ProjectRole.MANAGER:key.equals("VIEWER")?ProjectRole.VIEWER:ProjectRole.MEMBER;
        ProjectResponsibility responsibility=role==ProjectRole.MEMBER?ProjectResponsibility.valueOf(key):null;
        var member=new ProjectMemberAccess(new UUID(0,1),new UUID(0,2),role,responsibility,false,ProjectStatus.ACTIVE);
        Set<ProjectPermissionGrant> grants=new HashSet<>(ProjectAuthorization.exerciseGrants(member));
        grants.removeIf(g->!configurable(g.action()));
        if(key.equals("MANAGER")||key.equals("TECHNICAL_LEAD"))grants.add(new ProjectPermissionGrant(ProjectAction.UPDATE_ASSIGNED_WORK,PermissionScope.PROJECT,PermissionAuthority.EXERCISE));
        return Set.copyOf(grants);
    }
    public static Set<ProjectPermissionGrant> ceiling() {
        Set<ProjectPermissionGrant> grants=new HashSet<>();
        for(var a:ProjectAction.values())if(configurable(a))grants.add(new ProjectPermissionGrant(a,ProjectAuthorization.scope(a),PermissionAuthority.EXERCISE));
        grants.add(new ProjectPermissionGrant(ProjectAction.UPDATE_ASSIGNED_WORK,PermissionScope.PROJECT,PermissionAuthority.EXERCISE));
        return Set.copyOf(grants);
    }
    public static ProjectPermissionGrant exercise(ProjectPermissionGrant g) {
        return new ProjectPermissionGrant(g.action(),g.scope(),PermissionAuthority.EXERCISE);
    }
}
