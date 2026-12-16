package com.eclectics.worksync.projects.authorization;

import com.eclectics.worksync.projects.dto.ProjectMemberAccess;
import com.eclectics.worksync.projects.entity.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static org.assertj.core.api.Assertions.*;

class ProjectAuthorizationTests {
    final UUID project = UUID.randomUUID(), actor = UUID.randomUUID();
    ProjectMemberAccess member(ProjectRole role, ProjectResponsibility responsibility, boolean owner, ProjectStatus status) {
        return new ProjectMemberAccess(project, actor, role, responsibility, owner, status);
    }
    @ParameterizedTest @EnumSource(ProjectAction.class)
    void capabilityParityAgainstFrozenPreP1Policy(ProjectAction action) {
        for (ProjectRole role : ProjectRole.values()) {
            for (boolean owner : new boolean[]{false, true}) {
                if (owner && role != ProjectRole.MANAGER) continue;
                assertThat(ProjectAuthorization.baseAllows(role, owner, action))
                        .isEqualTo(LegacyCapabilityFixture.roleAllows(role, owner, action));
                for (ProjectStatus status : ProjectStatus.values()) {
                    assertThat(ProjectCapabilities.availableActions(role, owner, status))
                            .isEqualTo(LegacyCapabilityFixture.availableActions(role, owner, status));
                    var responsibilities = role == ProjectRole.MEMBER ? Arrays.asList(ProjectResponsibility.values())
                            : Collections.<ProjectResponsibility>singletonList(null);
                    for (var responsibility : responsibilities) {
                        // Every feature combination, not only the current mandatory-core default.
                        for (int mask = 0; mask < 16; mask++) {
                            Set<ProjectWorkType> types = EnumSet.noneOf(ProjectWorkType.class);
                            for (var type : ProjectWorkType.values()) if ((mask & (1 << type.ordinal())) != 0) types.add(type);
                            assertThat(ProjectCapabilities.availableActions(role, responsibility, owner, status, types))
                                    .isEqualTo(LegacyCapabilityFixture.availableActions(role, responsibility, owner, status, types));
                        }
                    }
                }
            }
        }
    }
    @Test void assignedScopeCannotAuthorizeSomebodyElsesRecordOrWiderScope() {
        var m = member(ProjectRole.MEMBER, ProjectResponsibility.DEVELOPER, false, ProjectStatus.ACTIVE);
        var action = ProjectAction.UPDATE_ASSIGNED_WORK;
        assertThat(ProjectAuthorization.permits(m, project, actor, action, PermissionScope.ASSIGNED,
                PermissionAuthority.EXERCISE, new ProjectPermissionContext(project, actor))).isTrue();
        assertThat(ProjectAuthorization.permits(m, project, actor, action, PermissionScope.ASSIGNED,
                PermissionAuthority.EXERCISE, new ProjectPermissionContext(project, UUID.randomUUID()))).isFalse();
        assertThat(ProjectAuthorization.permits(m, project, actor, action, PermissionScope.PROJECT,
                PermissionAuthority.EXERCISE, new ProjectPermissionContext(project, actor))).isFalse();
    }
    @Test void ownScopeRequiresAuthenticatedSubjectAndNoCrossProjectContext() {
        var m = member(ProjectRole.MEMBER, ProjectResponsibility.QA_TESTER, false, ProjectStatus.ACTIVE);
        assertThat(ProjectAuthorization.permits(m, project, actor, ProjectAction.UPDATE_PROJECT_PREFERENCES,
                PermissionScope.OWN, PermissionAuthority.EXERCISE, new ProjectPermissionContext(project, actor))).isTrue();
        assertThat(ProjectAuthorization.permits(m, project, actor, ProjectAction.UPDATE_PROJECT_PREFERENCES,
                PermissionScope.OWN, PermissionAuthority.EXERCISE, new ProjectPermissionContext(project, UUID.randomUUID()))).isFalse();
        assertThat(ProjectAuthorization.permits(m, project, actor, ProjectAction.VIEW_PROJECT,
                PermissionScope.PROJECT, PermissionAuthority.EXERCISE, new ProjectPermissionContext(UUID.randomUUID(), actor))).isFalse();
    }
    @ParameterizedTest @EnumSource(PermissionAuthority.class)
    void exerciseDoesNotImplyGrantOrManage(PermissionAuthority authority) {
        var m = member(ProjectRole.MANAGER, null, true, ProjectStatus.ACTIVE);
        assertThat(ProjectAuthorization.permits(m, project, actor, ProjectAction.ADD_PROJECT_MANAGER,
                PermissionScope.PROJECT, authority, new ProjectPermissionContext(project, null)))
                .isEqualTo(authority == PermissionAuthority.EXERCISE);
        assertThat(ProjectAuthorization.exerciseGrants(m)).allMatch(g -> g.authority() == PermissionAuthority.EXERCISE);
    }
    @ParameterizedTest @EnumSource(ProjectAction.class)
    void archivedExerciseGrantsContainOnlyLegacyReads(ProjectAction action) {
        var m = member(ProjectRole.MANAGER, null, true, ProjectStatus.ARCHIVED);
        assertThat(ProjectAuthorization.exerciseGrants(m).stream().anyMatch(g -> g.action() == action))
                .isEqualTo((LegacyCapabilityFixture.isRead(action) && LegacyCapabilityFixture.roleAllows(ProjectRole.MANAGER, true, action))
                        || action == ProjectAction.VIEW_DELIVERY);
    }
    @Test void invalidMembershipIdentityAndViewerFailClosed() {
        var m = member(ProjectRole.VIEWER, null, false, ProjectStatus.ACTIVE);
        assertThat(ProjectAuthorization.exerciseGrants(m)).extracting(ProjectPermissionGrant::action)
                .containsExactlyInAnyOrder(ProjectAction.VIEW_PROJECT, ProjectAction.VIEW_DELIVERY);
        assertThat(ProjectAuthorization.eligible(member(ProjectRole.VIEWER, null, true, ProjectStatus.ACTIVE), ProjectAction.VIEW_PROJECT)).isFalse();
        assertThat(ProjectAuthorization.eligible(member(ProjectRole.MEMBER, null, false, ProjectStatus.ACTIVE), ProjectAction.VIEW_PROJECT)).isFalse();
        assertThat(ProjectAuthorization.permits(m, UUID.randomUUID(), actor, ProjectAction.VIEW_PROJECT,
                PermissionScope.PROJECT, PermissionAuthority.EXERCISE, new ProjectPermissionContext(project, actor))).isFalse();
        assertThat(ProjectAuthorization.permits(m, project, UUID.randomUUID(), ProjectAction.VIEW_PROJECT,
                PermissionScope.PROJECT, PermissionAuthority.EXERCISE, new ProjectPermissionContext(project, actor))).isFalse();
        assertThat(ProjectAuthorization.exerciseGrants(null)).isEmpty();
        assertThatThrownBy(() -> ProjectAuthorization.exerciseGrants(m).clear()).isInstanceOf(UnsupportedOperationException.class);
    }
}
