package com.eclectics.worksync.projects.controller;

import com.eclectics.worksync.auth.service.JwtService;
import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.entity.*;
import com.eclectics.worksync.projects.exception.*;
import com.eclectics.worksync.projects.service.*;
import com.eclectics.worksync.users.dto.*;
import com.eclectics.worksync.users.entity.*;
import com.eclectics.worksync.users.service.UserService;
import jakarta.persistence.EntityManager;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"debug=false","logging.level.org.springframework=WARN"})
@AutoConfigureMockMvc @ActiveProfiles("test")
class ProjectArchiveIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserService users;
    @Autowired ProjectService creation;
    @Autowired ProjectTeamService teams;
    @Autowired ProjectMilestoneService milestones;
    @Autowired ProjectArchiveService archives;
    @Autowired ProjectDetailsService details;
    @Autowired ProjectTeamService team;
    @Autowired ProjectOwnershipService ownership;
    @Autowired ProjectConfigurationService configuration;
    @Autowired ProjectAccessService access;
    @Autowired com.eclectics.worksync.projects.repository.ProjectMilestoneRepository milestoneRepository;
    @Autowired javax.sql.DataSource dataSource;
    @org.springframework.beans.factory.annotation.Value("${spring.datasource.url}") String dbUrl;
    @org.springframework.beans.factory.annotation.Value("${spring.datasource.username}") String dbUser;
    @org.springframework.beans.factory.annotation.Value("${spring.datasource.password}") String dbPassword;
    @Autowired PlatformTransactionManager manager;
    @Autowired EntityManager entityManager;
    @Autowired JwtService jwt;
    @MockitoBean JavaMailSender sender;
    UserResponse owner,admin;
    UUID project;
    TransactionTemplate tx(){var t=new TransactionTemplate(manager);t.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);return t;}
    @BeforeEach void setup(){
        cleanup();owner=fixture(SystemRole.USER,AccountStatus.ACTIVE);
        admin=fixture(SystemRole.ADMIN,AccountStatus.ACTIVE);
        users.updatePermissions(admin.id(),owner.id(),new UpdatePermissionsRequest(List.of(OrganizationPermission.PROJECT_CREATE)));
        project=creation.createProject(owner.id(),new CreateProjectRequest("Transfer",null,null,null,null,null,null,null)).id();
    }
    @AfterEach void cleanup(){tx().executeWithoutResult(t->{for(String table:List.of("project_milestones","bug_verifications","bug_details","work_item_links","work_items","organization_permissions","project_members","projects","refresh_tokens","password_reset_tokens","users"))jdbc.update("DELETE FROM "+table);});}
    UserResponse fixture(SystemRole role,AccountStatus status){
        var u=users.createPendingUser(new CreateUserCommand("Test","Person",UUID.randomUUID()+"@example.com","+254712345678","fixture-hash"));
        jdbc.update("UPDATE users SET role=?,status=? WHERE id=?",role.name(),status.name(),u.id());return users.getUserById(u.id());
    }
    UserResponse participant(ProjectRole role){var u=fixture(SystemRole.USER,AccountStatus.ACTIVE);teams.addMember(project,owner.id(),new AddProjectMemberRequest(u.id(),role,role==ProjectRole.MEMBER?ProjectResponsibility.DEVELOPER:null));return u;}
    String token(UserResponse u){return "Bearer "+jwt.generateToken(u.id().toString(),u.email(),"ADMIN","ACTIVE",Set.of("PROJECT_CREATE"));}
    String path(){return "/api/v1/projects/"+project+"/archive";}
    String body(UUID target){return "{\"newOwnerUserId\":\""+target+"\"}";}
    UUID currentOwner(){return jdbc.queryForObject("SELECT owner_user_id FROM projects WHERE id=?",UUID.class,project);}

    MilestoneResponse milestone(){return milestones.create(project,owner.id(),new CreateMilestoneRequest("Delivery",java.time.LocalDate.of(2026,1,1)));}
    String patchPath(UUID id){return path()+"/"+id;}
    UpdateMilestoneRequest request(String json){return tools.jackson.databind.json.JsonMapper.builder().build().readValue(json,UpdateMilestoneRequest.class);}
    @Test void ownerArchivesOnlyStatusAndTimestampAndReturnsFreshReadPermissions() throws Exception {
        var item=milestone();var viewer=participant(ProjectRole.VIEWER);
        jdbc.update("INSERT INTO project_enabled_views VALUES (?, 'LIST')",project);
        UUID work=UUID.randomUUID();
        jdbc.update("INSERT INTO work_items(id,project_id,type,title,status,creator_id) VALUES (?,?,'TASK','Historical work','TODO',?)",work,project,owner.id());
        var before=jdbc.queryForMap("SELECT * FROM projects WHERE id=?",project);
        var memberRows=jdbc.queryForList("SELECT * FROM project_members WHERE project_id=? ORDER BY id",project);
        var milestoneBefore=jdbc.queryForMap("SELECT * FROM project_milestones WHERE id=?",item.id());
        var workBefore=jdbc.queryForMap("SELECT * FROM work_items WHERE id=?",work);
        mvc.perform(patch(path()).header("Authorization",token(owner))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED")).andExpect(jsonPath("$.ownerUserId").value(owner.id().toString()))
                .andExpect(jsonPath("$.permissions.isOwner").value(true)).andExpect(jsonPath("$.permissions.role").value("MANAGER"))
                .andExpect(jsonPath("$.permissions.actions").value(org.hamcrest.Matchers.containsInAnyOrder("VIEW_INTERNAL_WORK","VIEW_PROJECT","VIEW_PROJECT_TEAM","VIEW_PROJECT_CONFIGURATION","VIEW_PROJECT_MILESTONES")))
                .andExpect(jsonPath("$.permissions.configuration.enabledViews[0]").value("LIST"));
        var after=jdbc.queryForMap("SELECT * FROM projects WHERE id=?",project);
        assertThat(((java.sql.Timestamp)after.get("updated_at")).toInstant()).isAfter(((java.sql.Timestamp)before.get("updated_at")).toInstant());
        before.remove("status");before.remove("updated_at");after.remove("status");after.remove("updated_at");assertThat(after).isEqualTo(before);
        assertThat(jdbc.queryForList("SELECT * FROM project_members WHERE project_id=? ORDER BY id",project)).isEqualTo(memberRows);
        assertThat(jdbc.queryForMap("SELECT * FROM project_milestones WHERE id=?",item.id())).isEqualTo(milestoneBefore);
        assertThat(jdbc.queryForMap("SELECT * FROM work_items WHERE id=?",work)).isEqualTo(workBefore);
        mvc.perform(get("/api/v1/projects/"+project+"/permissions/me").header("Authorization",token(owner))).andExpect(status().isOk())
                .andExpect(jsonPath("$.actions").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("ARCHIVE_PROJECT"))));
        mvc.perform(get("/api/v1/projects/"+project).header("Authorization",token(viewer))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED")).andExpect(jsonPath("$.permissions").doesNotExist()).andExpect(jsonPath("$.description").doesNotExist());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM authorization_governance_audit
                WHERE project_id=? AND event='PROJECT_ARCHIVED'
                """, Integer.class, project)).isOne();
    }
    @Test void activeOwnerCanArchiveAfterProjectCreateGrantIsRevoked() throws Exception {
        var admin=fixture(SystemRole.ADMIN,AccountStatus.ACTIVE);
        users.updatePermissions(admin.id(),owner.id(),new UpdatePermissionsRequest(List.of()));
        assertThat(users.getGrantedPermissions(owner.id())).isEmpty();
        var permissionsBefore=jdbc.queryForList("SELECT * FROM organization_permissions ORDER BY user_id,permission");
        String ownerToken="Bearer "+jwt.generateToken(owner.id().toString(),owner.email(),"USER","ACTIVE",Set.of());
        mvc.perform(patch(path()).header("Authorization",ownerToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED")).andExpect(jsonPath("$.permissions.isOwner").value(true));
        assertThat(jdbc.queryForObject("SELECT status FROM projects WHERE id=?",String.class,project)).isEqualTo("ARCHIVED");
        assertThat(users.getGrantedPermissions(owner.id())).isEmpty();
        assertThat(jdbc.queryForList("SELECT * FROM organization_permissions ORDER BY user_id,permission")).isEqualTo(permissionsBefore);
    }
    @Test void administratorArchiveOverrideRequiresActiveProjectReasonReferenceAndAuditsAtomically() throws Exception {
        var admin=fixture(SystemRole.ADMIN,AccountStatus.ACTIVE);
        String token="Bearer "+jwt.generateToken(admin.id().toString(),admin.email(),"ADMIN","ACTIVE",Set.of());

        mvc.perform(post("/api/v1/admin/projects/"+project+"/archive-override")
                        .header("Authorization",token).contentType("application/json")
                        .content("{\"reasonCode\":\"LEGAL_REGULATORY\",\"justification\":\"A documented closure order requires permanent project archival.\",\"reference\":\"CASE-2026-100\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ARCHIVED"));
        assertThat(jdbc.queryForObject("SELECT status FROM projects WHERE id=?",String.class,project)).isEqualTo("ARCHIVED");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM authorization_governance_audit
                WHERE project_id=? AND event='PROJECT_ARCHIVE_OVERRIDDEN'
                """, Integer.class, project)).isOne();

        mvc.perform(post("/api/v1/admin/projects/"+project+"/archive-override")
                        .header("Authorization",token).contentType("application/json")
                        .content("{\"reasonCode\":\"SECURITY_ABUSE\",\"justification\":\"A substantiated abuse incident requires permanent closure.\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test void administratorArchiveOverrideRejectsNonAdministratorsAndPreservesProject() throws Exception {
        mvc.perform(post("/api/v1/admin/projects/"+project+"/archive-override")
                        .header("Authorization",token(owner)).contentType("application/json")
                        .content("{\"reasonCode\":\"OWNER_UNAVAILABLE\",\"justification\":\"The Owner is permanently unavailable and transfer is not possible.\",\"reference\":\"INCIDENT-42\"}"))
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT status FROM projects WHERE id=?",String.class,project)).isEqualTo("ACTIVE");
    }

    @Test void adminWithoutAnyGrantsOrMembershipCannotArchivePrivateProject() throws Exception {
        var admin=fixture(SystemRole.ADMIN,AccountStatus.ACTIVE);
        assertThat(users.getGrantedPermissions(admin.id())).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM project_members WHERE project_id=? AND user_id=?",Integer.class,project,admin.id())).isZero();
        var projectBefore=jdbc.queryForMap("SELECT * FROM projects WHERE id=?",project);
        var membershipBefore=jdbc.queryForList("SELECT * FROM project_members WHERE project_id=? ORDER BY id",project);
        String adminToken="Bearer "+jwt.generateToken(admin.id().toString(),admin.email(),"ADMIN","ACTIVE",Set.of());
        mvc.perform(patch(path()).header("Authorization",adminToken)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PROJECT_NOT_FOUND")).andExpect(jsonPath("$.message").value("Project not found"));
        assertThat(jdbc.queryForMap("SELECT * FROM projects WHERE id=?",project)).isEqualTo(projectBefore);
        assertThat(jdbc.queryForList("SELECT * FROM project_members WHERE project_id=? ORDER BY id",project)).isEqualTo(membershipBefore);
        assertThat(jdbc.queryForObject("SELECT status FROM projects WHERE id=?",String.class,project)).isEqualTo("ACTIVE");
    }
    @Test void repeatArchiveHasSafe409(){
        archives.archive(project,owner.id());
        assertThatThrownBy(()->archives.archive(project,owner.id())).isInstanceOf(ProjectArchivedException.class);
    }
    @ParameterizedTest @EnumSource(ProjectRole.class)
    void nonOwnerParticipantsCannotArchive(ProjectRole role) throws Exception {
        var actor=participant(role);
        mvc.perform(patch(path()).header("Authorization",token(actor))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PROJECT_ACCESS_DENIED"));
        assertThat(jdbc.queryForObject("SELECT status FROM projects WHERE id=?",String.class,project)).isEqualTo("ACTIVE");
    }
    @ParameterizedTest @EnumSource(SystemRole.class)
    void systemRoleAndProjectCreateCannotReplaceOwnership(SystemRole role) throws Exception {
        var actor=fixture(role,AccountStatus.ACTIVE);var admin=fixture(SystemRole.ADMIN,AccountStatus.ACTIVE);
        users.updatePermissions(admin.id(),actor.id(),new UpdatePermissionsRequest(List.of(OrganizationPermission.PROJECT_CREATE)));
        mvc.perform(patch(path()).header("Authorization",token(actor))).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROJECT_NOT_FOUND"));
    }
    @ParameterizedTest @EnumSource(value=AccountStatus.class,names="ACTIVE",mode=EnumSource.Mode.EXCLUDE)
    void inactiveOwnerCannotArchive(AccountStatus state) throws Exception {
        String token=token(owner);jdbc.update("UPDATE users SET status=? WHERE id=?",state.name(),owner.id());
        mvc.perform(patch(path()).header("Authorization",token)).andExpect(status().is(state==AccountStatus.PENDING_APPROVAL?403:401));
        assertThatThrownBy(()->archives.archive(project,owner.id())).isInstanceOf(ProjectAccessDeniedException.class);
    }
    @ParameterizedTest @ValueSource(strings={"1-1-1-1-1","AAAAAAAAAAAAAAAAAAAAAA==","00000000000000000000000000000001",
        " 00000000-0000-0000-0000-000000000001","00000000-0000-0000-0000-000000000001 ","00000000-0000-0000-0000-00000000000g"})
    void invalidCanonicalPathReturnsSafe400WithoutChanges(String value) throws Exception {
        var before=jdbc.queryForMap("SELECT * FROM projects WHERE id=?",project);
        mvc.perform(patch(new java.net.URI(null,null,"/api/v1/projects/"+value+"/archive",null)).header("Authorization",token(owner)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PROJECT_REQUEST"))
                .andExpect(jsonPath("$.message").value("Invalid project request"));
        assertThat(jdbc.queryForMap("SELECT * FROM projects WHERE id=?",project)).isEqualTo(before);
    }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void canonicalUuidAcceptsBothHexCases(boolean uppercase) throws Exception {
        String id=uppercase?project.toString().toUpperCase(Locale.ROOT):project.toString();
        mvc.perform(patch("/api/v1/projects/"+id+"/archive").header("Authorization",token(owner))).andExpect(status().isOk());
    }
    @ParameterizedTest @ValueSource(strings={"{}","[]","null"," ","\n","{\"status\":\"ACTIVE\"}"})
    void everyNonemptyBodyIsRejected(String body) throws Exception {
        var before=jdbc.queryForMap("SELECT * FROM projects WHERE id=?",project);
        mvc.perform(patch(path()).header("Authorization",token(owner)).contentType("application/json").content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Invalid project request"));
        assertThat(jdbc.queryForMap("SELECT * FROM projects WHERE id=?",project)).isEqualTo(before);
    }
    @Test void anonymousAndUnknownProjectResponsesAreSafe() throws Exception {
        mvc.perform(patch(path())).andExpect(status().isUnauthorized());
        mvc.perform(patch("/api/v1/projects/"+UUID.randomUUID()+"/archive").header("Authorization",token(owner)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value("Project not found"));
    }
    @Test void allHistoricalReadsAndArchivedWriteRestrictionsRemainIntact() throws Exception {
        var item=milestone();var target=participant(ProjectRole.MANAGER);var candidate=fixture(SystemRole.USER,AccountStatus.ACTIVE);var viewer=participant(ProjectRole.VIEWER);
        archives.archive(project,owner.id());String root="/api/v1/projects/"+project;String token=token(owner);
        for(String url:List.of(root,root+"/members",root+"/configuration",root+"/milestones",root+"/permissions/me"))
            mvc.perform(get(url).header("Authorization",token)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/projects?status=ARCHIVED").header("Authorization",token)).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(root+"/milestones").header("Authorization",token(viewer))).andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(root+"/eligible-users").header("Authorization",token)).andExpect(status().isConflict());
        var requests=List.of(
            patch(root).content("{\"name\":\"Changed\"}"),
            post(root+"/members").content("{\"userId\":\""+candidate.id()+"\",\"role\":\"VIEWER\"}"),
            patch(root+"/configuration").content("{\"enabledViews\":[]}"),
            post(root+"/milestones").content("{\"title\":\"New\",\"dueDate\":\"2027-01-01\"}"),
            patch(root+"/milestones/"+item.id()).content("{\"status\":\"ACHIEVED\"}"),patch(path()));
        for(var request:requests)mvc.perform(request.header("Authorization",token).contentType("application/json"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_ARCHIVED"));
        mvc.perform(post(root+"/ownership-transfer").content("{\"newOwnerUserId\":\""+target.id()+"\",\"reason\":\"Approved Administrator ownership transfer governance\"}")
                        .header("Authorization",token).contentType("application/json"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PROJECT_ACCESS_DENIED"));
        assertThatThrownBy(()->access.requireWritable(project)).isInstanceOf(ProjectArchivedException.class);
        // This verifies the Projects guard, not archive safety of Work Items repository writes.
    }
    @Test void cachedProjectOwnerCannotAuthorizeAfterOwnershipChanged() {
        var target=participant(ProjectRole.MANAGER);
        assertThatThrownBy(()->tx().executeWithoutResult(t->{
            var cached=entityManager.find(Project.class,project);assertThat(cached.getOwnerUserId()).isEqualTo(owner.id());
            jdbc.update("UPDATE projects SET owner_user_id=? WHERE id=?",target.id(),project);
            archives.archive(project,owner.id());
        })).isInstanceOf(ProjectAccessDeniedException.class);
        assertThat(jdbc.queryForObject("SELECT status FROM projects WHERE id=?",String.class,project)).isEqualTo("ACTIVE");
    }
    @Test void cachedOwnerMembershipCannotHideAnInvalidCurrentRole(){
        UUID id=jdbc.queryForObject("SELECT id FROM project_members WHERE project_id=? AND user_id=?",UUID.class,project,owner.id());
        assertThatThrownBy(()->tx().executeWithoutResult(t->{
            entityManager.find(ProjectMember.class,id);
            // Deferred Owner/Manager FK permits this intermediate fixture only until rollback.
            jdbc.update("UPDATE project_members SET role='VIEWER' WHERE id=?",id);
            archives.archive(project,owner.id());
        })).isInstanceOf(ProjectNotFoundException.class);
    }
    @Test void cachedActiveProjectCannotHideAlreadyArchivedState(){
        assertThatThrownBy(()->tx().executeWithoutResult(t->{
            assertThat(entityManager.find(Project.class,project).getStatus()).isEqualTo(ProjectStatus.ACTIVE);
            jdbc.update("UPDATE projects SET status='ARCHIVED' WHERE id=?",project);
            archives.archive(project,owner.id());
        })).isInstanceOf(ProjectArchivedException.class);
    }
    @Test void generatedOpenApiKeepsArchiveBodylessAndDocumentsUuid() throws Exception {
        String json=mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var root=tools.jackson.databind.json.JsonMapper.builder().build().readTree(json);
        var operation=root.path("paths").path("/api/v1/projects/{projectId}/archive").path("patch");
        assertThat(operation.has("requestBody")).isFalse();
        assertThat(operation.path("parameters").get(0).path("schema").path("format").asString()).isEqualTo("uuid");
    }
    @Test void rollbackRestoresProjectAndTimestamp(){
        var before=jdbc.queryForMap("SELECT * FROM projects WHERE id=?",project);
        assertThatThrownBy(()->tx().executeWithoutResult(t->{archives.archive(project,owner.id());throw new IllegalStateException("Rollback fixture");}))
                .isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForMap("SELECT * FROM projects WHERE id=?",project)).isEqualTo(before);
    }
    enum Race { DETAILS, MEMBER, TRANSFER, CONFIGURATION, MILESTONE_CREATE, MILESTONE_UPDATE, ARCHIVE }
    void competingMutation(Race race,UserResponse target,UserResponse candidate,MilestoneResponse item){
        switch(race){
            case DETAILS -> details.update(project,owner.id(),tools.jackson.databind.json.JsonMapper.builder().build().readValue("{\"name\":\"Racing edit\"}",UpdateProjectRequest.class));
            case MEMBER -> team.addMember(project,owner.id(),new AddProjectMemberRequest(candidate.id(),ProjectRole.VIEWER,null));
            case TRANSFER -> ownership.transfer(project,admin.id(),new TransferOwnershipRequest(target.id()));
            case CONFIGURATION -> {var request=new UpdateProjectConfigurationRequest();request.setEnabledViews(tools.jackson.databind.json.JsonMapper.builder().build().readTree("[]"));configuration.update(project,owner.id(),request);}
            case MILESTONE_CREATE -> milestones.create(project,owner.id(),new CreateMilestoneRequest("Racing",java.time.LocalDate.of(2027,1,1)));
            case MILESTONE_UPDATE -> milestones.update(project,item.id(),owner.id(),request("{\"status\":\"ACHIEVED\"}"));
            case ARCHIVE -> archives.archive(project,owner.id());
        }
    }
    @ParameterizedTest @EnumSource(Race.class)
    void archiveWinningLockRejectsEveryCompetingProjectMutation(Race race) throws Exception {
        var target=participant(ProjectRole.MANAGER);var candidate=fixture(SystemRole.USER,AccountStatus.ACTIVE);var item=milestone();
        var held=new CountDownLatch(1);var release=new CountDownLatch(1);var attempting=new CountDownLatch(1);var pid=new java.util.concurrent.atomic.AtomicInteger();
        try(var pool=Executors.newFixedThreadPool(2)){
            var first=pool.submit(()->tx().executeWithoutResult(t->{archives.archive(project,owner.id());held.countDown();await(release);}));await(held);
            var second=pool.submit(()->tx().executeWithoutResult(t->{pid.set(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));attempting.countDown();competingMutation(race,target,candidate,item);}));
            try{await(attempting);assertBlocked(pid.get());assertThat(second.isDone()).isFalse();}finally{release.countDown();}
            first.get(15,TimeUnit.SECONDS);assertThatThrownBy(()->second.get(15,TimeUnit.SECONDS)).hasCauseInstanceOf(ProjectArchivedException.class);
        }finally{release.countDown();}
        assertThat(jdbc.queryForObject("SELECT status FROM projects WHERE id=?",String.class,project)).isEqualTo("ARCHIVED");
        assertThat(jdbc.queryForObject("SELECT status FROM project_milestones WHERE id=?",String.class,item.id())).isEqualTo("PLANNED");
        assertThat(currentOwner()).isEqualTo(owner.id());
    }
    @ParameterizedTest @EnumSource(value=Race.class,names="ARCHIVE",mode=EnumSource.Mode.EXCLUDE)
    void mutationWinningLockCommitsBeforeArchiveRechecksState(Race race) throws Exception {
        var target=participant(ProjectRole.MANAGER);var candidate=fixture(SystemRole.USER,AccountStatus.ACTIVE);var item=milestone();
        var held=new CountDownLatch(1);var release=new CountDownLatch(1);var attempting=new CountDownLatch(1);var pid=new java.util.concurrent.atomic.AtomicInteger();
        try(var pool=Executors.newFixedThreadPool(2)){
            var first=pool.submit(()->tx().executeWithoutResult(t->{competingMutation(race,target,candidate,item);held.countDown();await(release);}));await(held);
            var second=pool.submit(()->tx().executeWithoutResult(t->{pid.set(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));attempting.countDown();archives.archive(project,owner.id());}));
            try{await(attempting);assertBlocked(pid.get());}finally{release.countDown();}
            first.get(15,TimeUnit.SECONDS);
            if(race==Race.TRANSFER){assertThatThrownBy(()->second.get(15,TimeUnit.SECONDS)).hasCauseInstanceOf(ProjectAccessDeniedException.class);assertThat(currentOwner()).isEqualTo(target.id());}
            else {second.get(15,TimeUnit.SECONDS);assertThat(jdbc.queryForObject("SELECT status FROM projects WHERE id=?",String.class,project)).isEqualTo("ARCHIVED");}
        }finally{release.countDown();}
    }
    @Test void blockingWinningLifecycleLockPreventsArchive() throws Exception {
        var held=new CountDownLatch(1);var release=new CountDownLatch(1);var attempting=new CountDownLatch(1);var pid=new java.util.concurrent.atomic.AtomicInteger();
        try(var pool=Executors.newFixedThreadPool(2)){
            var first=pool.submit(()->tx().executeWithoutResult(t->{users.blockUser(owner.id());held.countDown();await(release);}));await(held);
            var second=pool.submit(()->tx().executeWithoutResult(t->{pid.set(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));attempting.countDown();archives.archive(project,owner.id());}));
            try{await(attempting);assertBlocked(pid.get());}finally{release.countDown();}
            first.get(15,TimeUnit.SECONDS);assertThatThrownBy(()->second.get(15,TimeUnit.SECONDS)).hasCauseInstanceOf(ProjectAccessDeniedException.class);
        }finally{release.countDown();}
        assertThat(jdbc.queryForObject("SELECT status FROM projects WHERE id=?",String.class,project)).isEqualTo("ACTIVE");
    }
    void assertBlocked(int pid){
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);boolean blocked=false;
        while(System.nanoTime()<deadline){blocked=Boolean.TRUE.equals(jdbc.queryForObject("SELECT cardinality(pg_blocking_pids(?))>0",Boolean.class,pid));if(blocked)break;Thread.yield();}
        assertThat(blocked).as("PostgreSQL reports competing transaction blocked").isTrue();
    }
    static void await(CountDownLatch latch){try{assertThat(latch.await(15,TimeUnit.SECONDS)).isTrue();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}}
}
