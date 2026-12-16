package com.eclectics.worksync.projects.controller;

import com.eclectics.worksync.auth.service.JwtService;
import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.entity.*;
import com.eclectics.worksync.projects.repository.*;
import com.eclectics.worksync.projects.service.*;
import com.eclectics.worksync.users.dto.*;
import com.eclectics.worksync.users.entity.*;
import com.eclectics.worksync.users.service.UserService;
import com.eclectics.worksync.workitems.service.WorkItemSummaryService;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"debug=false","logging.level.org.springframework=WARN"})
@AutoConfigureMockMvc @ActiveProfiles("test")
class ProjectOverviewIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserService users;
    @Autowired ProjectService creation;
    @Autowired ProjectTeamService teams;
    @Autowired ProjectMilestoneService milestones;
    @Autowired ProjectOverviewService overview;
    @Autowired ProjectMemberRepository memberships;
    @Autowired EntityManager entities;
    @Autowired PlatformTransactionManager manager;
    @Autowired JwtService jwt;
    @MockitoBean JavaMailSender sender;
    @MockitoSpyBean WorkItemSummaryService work;
    UserResponse owner;
    UUID project;

    @BeforeEach void setup() {
        cleanup(); owner=fixture(SystemRole.USER,AccountStatus.ACTIVE);
        var admin=fixture(SystemRole.ADMIN,AccountStatus.ACTIVE);
        users.updatePermissions(admin.id(),owner.id(),new UpdatePermissionsRequest(List.of(OrganizationPermission.PROJECT_CREATE)));
        project=creation.createProject(owner.id(),new CreateProjectRequest("Private overview","Internal description","Internal requirements",null,null,null,null,null)).id();
        clearInvocations(work);
    }
    @AfterEach void cleanup() {
        new TransactionTemplate(manager).executeWithoutResult(t -> {
            for(String table:List.of("project_milestones","work_item_history","bug_verifications","bug_details","work_item_links","work_items","organization_permissions","project_members","projects","refresh_tokens","password_reset_tokens","users"))jdbc.update("DELETE FROM "+table);
        });
    }
    UserResponse fixture(SystemRole role,AccountStatus status) {
        var u=users.createPendingUser(new CreateUserCommand("Test","Participant",UUID.randomUUID()+"@example.invalid","+254712345678","fixture-hash"));
        jdbc.update("UPDATE users SET role=?,status=? WHERE id=?",role.name(),status.name(),u.id());return users.getUserById(u.id());
    }
    String token(UserResponse actor) { return "Bearer "+jwt.generateToken(actor.id().toString(),actor.email(),"ADMIN","ACTIVE",Set.of("PROJECT_CREATE")); }
    String path() { return "/api/v1/projects/"+project+"/overview"; }
    UserResponse participant(String role) {
        if(role.equals("OWNER")) return owner;
        var user=fixture(SystemRole.USER,AccountStatus.ACTIVE);
        teams.addMember(project,owner.id(),new AddProjectMemberRequest(user.id(),role.equals("MANAGER")?ProjectRole.MANAGER:role.equals("VIEWER")?ProjectRole.VIEWER:ProjectRole.MEMBER,
                Set.of("OWNER","MANAGER","VIEWER").contains(role)?null:ProjectResponsibility.valueOf(role)));
        return user;
    }
    static java.util.stream.Stream<Arguments> internalRoles() {
        return Arrays.stream(ProjectStatus.values()).flatMap(status -> java.util.stream.Stream.of("OWNER","MANAGER","TECHNICAL_LEAD","DEVELOPER","QA_TESTER").map(role->Arguments.of(role,status)));
    }
    @ParameterizedTest @MethodSource("internalRoles")
    void internalRolesReadCurrentProjectIncludingArchived(String role,ProjectStatus projectStatus) throws Exception {
        var actor=participant(role);
        jdbc.update("UPDATE projects SET status=? WHERE id=?",projectStatus.name(),project);
        if(projectStatus==ProjectStatus.PENDING_SETUP||projectStatus==ProjectStatus.CANCELLED) {
            mvc.perform(get(path()).header("Authorization",token(actor))).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("PROJECT_NOT_ACTIVE"));
            verifyNoInteractions(work);
            return;
        }
        mvc.perform(get(path()).header("Authorization",token(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.project.id").value(project.toString()))
                .andExpect(jsonPath("$.project.status").value(projectStatus.name()))
                .andExpect(jsonPath("$.project.methodology").value("SIMPLE_TASKING"))
                .andExpect(jsonPath("$.project.permissions.isOwner").value(role.equals("OWNER")))
                .andExpect(jsonPath("$.project.permissions.configuration.enabledWorkTypes").value(org.hamcrest.Matchers.containsInAnyOrder("TASK","BUG")))
                .andExpect(jsonPath("$.milestones").isEmpty())
                .andExpect(jsonPath("$.workSummary.totalItems").value(0));
        verify(work).getProjectSummary(project,actor.id());
    }
    @ParameterizedTest @EnumSource(ProjectStatus.class)
    void viewerNeverRetrievesInternalSummaryOrMilestones(ProjectStatus projectStatus) throws Exception {
        var actor=participant("VIEWER");
        milestones.create(project,owner.id(),new CreateMilestoneRequest("Hidden milestone",LocalDate.of(2026,12,20)));
        jdbc.update("UPDATE projects SET status=? WHERE id=?",projectStatus.name(),project);
        String body=mvc.perform(get(path()).header("Authorization",token(actor))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PROJECT_ACCESS_DENIED")).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("Hidden milestone","Internal description","workSummary","configuration");
        verifyNoInteractions(work);
    }
    @Test void completeResponseUsesOrderedScopedMilestonesAndActualWorkCountsWithoutWrites() throws Exception {
        var other=creation.createProject(owner.id(),new CreateProjectRequest("Other project",null,null,null,null,null,null,null)).id();
        milestones.create(other,owner.id(),new CreateMilestoneRequest("Other milestone",LocalDate.of(2025,1,1)));
        milestones.create(project,owner.id(),new CreateMilestoneRequest("Later",LocalDate.of(2027,1,1)));
        milestones.create(project,owner.id(),new CreateMilestoneRequest("Earlier",LocalDate.of(2026,1,1)));
        // Include legacy structures and subtasks: aggregate work is deliberately not task-only progress.
        UUID root=insertWork(project,"TASK","DONE",null);
        insertWork(project,"TASK","TODO",root);
        insertWork(project,"EPIC","TODO",null);
        insertWork(other,"TASK","TODO",null);
        var before=jdbc.queryForList("SELECT id,updated_at FROM projects ORDER BY id");
        String body=mvc.perform(get(path()).header("Authorization",token(owner))).andExpect(status().isOk())
                .andExpect(jsonPath("$.milestones[0].title").value("Earlier"))
                .andExpect(jsonPath("$.milestones[1].title").value("Later"))
                .andExpect(jsonPath("$.workSummary.projectId").value(project.toString()))
                .andExpect(jsonPath("$.workSummary.totalItems").value(3))
                .andExpect(jsonPath("$.workSummary.taskCount").value(2))
                .andExpect(jsonPath("$.workSummary.epicCount").value(1))
                .andExpect(jsonPath("$.workSummary.doneCount").value(1))
                .andReturn().getResponse().getContentAsString();
        Map<?,?> response=tools.jackson.databind.json.JsonMapper.builder().build().readValue(body,Map.class);
        assertThat(response.keySet().stream().map(Object::toString)).containsExactlyInAnyOrder("project","milestones","workSummary");
        assertThat(body).doesNotContain("Other milestone","fixture-hash","password","email","accessToken");
        assertThat(jdbc.queryForList("SELECT id,updated_at FROM projects ORDER BY id")).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM work_items",Integer.class)).isEqualTo(4);
    }
    UUID insertWork(UUID id,String type,String status,UUID parent) {
        UUID workId=UUID.randomUUID();
        jdbc.update("INSERT INTO work_items(id,project_id,type,title,status,creator_id,parent_id) VALUES (?,?,?,'Fixture work',?,?,?)",workId,id,type,status,owner.id(),parent);
        return workId;
    }
    @ParameterizedTest @EnumSource(SystemRole.class)
    void outsiderSystemRolesCannotReadPrivateProjects(SystemRole role) throws Exception {
        var outsider=fixture(role,AccountStatus.ACTIVE);
        mvc.perform(get(path()).header("Authorization",token(outsider))).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROJECT_NOT_FOUND"));
        verifyNoInteractions(work);
    }
    @Test void projectCreatePermissionWithoutMembershipDoesNotGrantAccess() throws Exception {
        var outsider=fixture(SystemRole.USER,AccountStatus.ACTIVE);var admin=fixture(SystemRole.ADMIN,AccountStatus.ACTIVE);
        users.updatePermissions(admin.id(),outsider.id(),new UpdatePermissionsRequest(List.of(OrganizationPermission.PROJECT_CREATE)));
        mvc.perform(get(path()).header("Authorization",token(outsider))).andExpect(status().isNotFound());verifyNoInteractions(work);
    }
    @Test void participantInProjectACannotReadProjectB() throws Exception {
        var actor=participant("DEVELOPER");
        var hidden=creation.createProject(owner.id(),new CreateProjectRequest("Hidden B",null,null,null,null,null,null,null)).id();
        String body=mvc.perform(get("/api/v1/projects/"+hidden+"/overview").header("Authorization",token(actor)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value("Project not found")).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("Hidden B","workSummary","permissions","milestones");verifyNoInteractions(work);
    }
    @ParameterizedTest @EnumSource(value=AccountStatus.class,names={"PENDING_APPROVAL","BLOCKED","REJECTED"})
    void currentInactiveStatusOverridesExistingToken(AccountStatus accountStatus) throws Exception {
        String bearer=token(owner);jdbc.update("UPDATE users SET status=? WHERE id=?",accountStatus.name(),owner.id());
        mvc.perform(get(path()).header("Authorization",bearer)).andExpect(status().is4xxClientError());verifyNoInteractions(work);
    }
    @Test void removedMembershipImmediatelyRevokesAccess() throws Exception {
        var actor=participant("DEVELOPER");String bearer=token(actor);
        mvc.perform(get(path()).header("Authorization",bearer)).andExpect(status().isOk());clearInvocations(work);
        jdbc.update("DELETE FROM project_members WHERE project_id=? AND user_id=?",project,actor.id());
        mvc.perform(get(path()).header("Authorization",bearer)).andExpect(status().isNotFound());verifyNoInteractions(work);
    }
    @Test void cachedMembershipCannotExposeOverviewAfterDowngrade() {
        var actor=participant("DEVELOPER");
        var outer=new TransactionTemplate(manager);outer.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        outer.executeWithoutResult(t->{
            var cached=memberships.findByProjectIdAndUserId(project,actor.id()).orElseThrow();
            var change=new TransactionTemplate(manager);change.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            change.executeWithoutResult(inner->jdbc.update("UPDATE project_members SET role='VIEWER',responsibility=null WHERE project_id=? AND user_id=?",project,actor.id()));
            assertThat(cached.getRole()).isEqualTo(ProjectRole.MEMBER);
            assertThatThrownBy(()->overview.get(project,actor.id())).isInstanceOf(com.eclectics.worksync.projects.exception.ProjectAccessDeniedException.class);
            t.setRollbackOnly(); // The denied joined service correctly marks the outer transaction rollback-only.
        });
        verifyNoInteractions(work);
    }
    @Test void anonymousAndMissingProjectRequestsAreSafe() throws Exception {
        mvc.perform(get(path())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/projects/"+UUID.randomUUID()+"/overview").header("Authorization",token(owner))).andExpect(status().isNotFound());verifyNoInteractions(work);
    }
    @ParameterizedTest @ValueSource(strings={"1-1-1-1-1","invalid","AAAAAAAAAAAAAAAAAAAAAA==","00000000-0000-0000-0000-00000000000g"})
    void invalidUuidTextIsSanitizedBeforeLookup(String id) throws Exception {
        String body=mvc.perform(get("/api/v1/projects/"+id+"/overview").header("Authorization",token(owner)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PROJECT_REQUEST"))
                .andExpect(jsonPath("$.message").value("Invalid project request")).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("java.","Exception","SELECT","fixture-hash");verifyNoInteractions(work);
    }
    @Test void uppercaseCanonicalUuidRemainsSupported() throws Exception {
        mvc.perform(get("/api/v1/projects/"+project.toString().toUpperCase(Locale.ROOT)+"/overview").header("Authorization",token(owner))).andExpect(status().isOk());
    }
}
