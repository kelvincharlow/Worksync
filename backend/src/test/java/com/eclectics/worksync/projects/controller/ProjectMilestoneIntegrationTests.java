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
class ProjectMilestoneIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserService users;
    @Autowired ProjectService creation;
    @Autowired ProjectTeamService teams;
    @Autowired ProjectMilestoneService milestones;
    @Autowired com.eclectics.worksync.projects.repository.ProjectMilestoneRepository milestoneRepository;
    @Autowired javax.sql.DataSource dataSource;
    @org.springframework.beans.factory.annotation.Value("${spring.datasource.url}") String dbUrl;
    @org.springframework.beans.factory.annotation.Value("${spring.datasource.username}") String dbUser;
    @org.springframework.beans.factory.annotation.Value("${spring.datasource.password}") String dbPassword;
    @Autowired PlatformTransactionManager manager;
    @Autowired EntityManager entityManager;
    @Autowired JwtService jwt;
    @MockitoBean JavaMailSender sender;
    UserResponse owner;
    UUID project;
    TransactionTemplate tx(){var t=new TransactionTemplate(manager);t.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);return t;}
    @BeforeEach void setup(){
        cleanup();owner=fixture(SystemRole.USER,AccountStatus.ACTIVE);
        var admin=fixture(SystemRole.ADMIN,AccountStatus.ACTIVE);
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
    String path(){return "/api/v1/projects/"+project+"/milestones";}
    String body(UUID target){return "{\"newOwnerUserId\":\""+target+"\"}";}
    UUID currentOwner(){return jdbc.queryForObject("SELECT owner_user_id FROM projects WHERE id=?",UUID.class,project);}

    MilestoneResponse milestone(){return milestones.create(project,owner.id(),new CreateMilestoneRequest("Delivery",java.time.LocalDate.of(2026,1,1)));}
    String patchPath(UUID id){return path()+"/"+id;}
    UpdateMilestoneRequest request(String json){return tools.jackson.databind.json.JsonMapper.builder().build().readValue(json,UpdateMilestoneRequest.class);}
    @Test void ownerCreatesAndAtomicallyCompletesWithFinalDetails() throws Exception {
        String response=mvc.perform(post(path()).header("Authorization",token(owner)).contentType("application/json")
                .content("{\"title\":\"Initial\",\"dueDate\":\"2024-02-29\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PLANNED"))
                .andExpect(jsonPath("$.projectId").value(project.toString())).andReturn().getResponse().getContentAsString();
        var map=tools.jackson.databind.json.JsonMapper.builder().build().readValue(response,Map.class);
        assertThat(map.keySet()).containsExactlyInAnyOrder("id","projectId","title","dueDate","status","createdAt","updatedAt");
        UUID id=UUID.fromString((String)map.get("id"));
        mvc.perform(patch(patchPath(id)).header("Authorization",token(owner)).contentType("application/json")
                .content("{\"title\":\"Final\",\"dueDate\":\"2027-01-02\",\"status\":\"ACHIEVED\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Final")).andExpect(jsonPath("$.dueDate").value("2027-01-02"))
                .andExpect(jsonPath("$.status").value("ACHIEVED"));
        assertThat(jdbc.queryForObject("SELECT status FROM project_milestones WHERE id=?",String.class,id)).isEqualTo("ACHIEVED");
    }
    @ParameterizedTest @EnumSource(ProjectRole.class)
    void projectRolesAreEnforced(ProjectRole role) throws Exception {
        var actor=participant(role);var item=milestone();
        mvc.perform(get(path()).header("Authorization",token(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(role==ProjectRole.VIEWER?0:1));
        mvc.perform(post(path()).header("Authorization",token(actor)).contentType("application/json").content("{\"title\":\"New\",\"dueDate\":\"2026-01-01\"}"))
                .andExpect(status().is(role==ProjectRole.MANAGER?201:403));
        mvc.perform(patch(patchPath(item.id())).header("Authorization",token(actor)).contentType("application/json").content("{\"title\":\"Changed\"}"))
                .andExpect(status().is(role==ProjectRole.MANAGER?200:403));
    }
    @Test void viewerUsesSeparateEmptyProjectionAndNeverQueriesMilestones() throws Exception {
        var viewer=participant(ProjectRole.VIEWER);milestone();
        try(var blocker=dataSource.getConnection();var statement=blocker.createStatement()) {
            blocker.setAutoCommit(false);statement.execute("LOCK TABLE project_milestones IN ACCESS EXCLUSIVE MODE");
            try(var pool=Executors.newSingleThreadExecutor()) {
                try {
                String response=pool.submit(()->mvc.perform(get(path()).header("Authorization",token(viewer))).andExpect(status().isOk())
                        .andExpect(jsonPath("$.content").isEmpty()).andExpect(jsonPath("$.totalElements").value(0))
                        .andReturn().getResponse().getContentAsString()).get(5,TimeUnit.SECONDS);
                assertThat(response).doesNotContain("Delivery","projectId","createdAt");
                } finally {blocker.rollback();}
            }
        }
        assertThat(milestones.list(project,viewer.id(),0,20)).isInstanceOf(ClientMilestonePageResponse.class);
    }
    @ParameterizedTest @EnumSource(SystemRole.class)
    void outsidersCannotBypassMembershipWithSystemRoleOrCreatePermission(SystemRole role) throws Exception {
        var actor=fixture(role,AccountStatus.ACTIVE);var admin=fixture(SystemRole.ADMIN,AccountStatus.ACTIVE);var item=milestone();
        users.updatePermissions(admin.id(),actor.id(),new UpdatePermissionsRequest(List.of(OrganizationPermission.PROJECT_CREATE)));
        mvc.perform(get(path()).header("Authorization",token(actor))).andExpect(status().isNotFound());
        mvc.perform(post(path()).header("Authorization",token(actor)).contentType("application/json").content("{\"title\":\"New\",\"dueDate\":\"2026-01-01\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(patch(patchPath(item.id())).header("Authorization",token(actor)).contentType("application/json").content("{\"status\":\"ACHIEVED\"}"))
                .andExpect(status().isNotFound());
    }
    @ParameterizedTest @EnumSource(value=AccountStatus.class,names="ACTIVE",mode=EnumSource.Mode.EXCLUDE)
    void inactiveOwnerCannotReadOrWrite(AccountStatus state) throws Exception {
        var item=milestone();String token=token(owner);jdbc.update("UPDATE users SET status=? WHERE id=?",state.name(),owner.id());
        mvc.perform(get(path()).header("Authorization",token)).andExpect(status().is(state==AccountStatus.PENDING_APPROVAL?403:401));
        mvc.perform(patch(patchPath(item.id())).header("Authorization",token).contentType("application/json").content("{\"status\":\"ACHIEVED\"}"))
                .andExpect(status().is(state==AccountStatus.PENDING_APPROVAL?403:401));
    }
    @ParameterizedTest @ValueSource(strings={"{}","{\"title\":null}","{\"title\":123}","{\"title\":true}","{\"title\":[]}","{\"title\":{}}",
        "{\"title\":\" \"}","{\"dueDate\":null}","{\"dueDate\":123}","{\"dueDate\":true}","{\"dueDate\":[]}","{\"dueDate\":{}}",
        "{\"dueDate\":\"+999999999-12-31\"}","{\"dueDate\":\"-0001-01-01\"}","{\"dueDate\":\"0000-01-01\"}",
        "{\"dueDate\":\"2026-1-01\"}","{\"dueDate\":\"2026-01-1\"}","{\"dueDate\":\"2026-02-30\"}","{\"dueDate\":\"2026-01-01T00:00:00\"}",
        "{\"status\":null}","{\"status\":1}","{\"status\":true}","{\"status\":[]}","{\"status\":{}}", "{\"status\":\"REOPENED\"}",
        "{\"status\":\"planned\"}","{\"projectId\":null}","{\"id\":null}"})
    void invalidPatchIsSafeAndDoesNotChangeMilestone(String body) throws Exception {
        var item=milestone();var before=jdbc.queryForMap("SELECT * FROM project_milestones WHERE id=?",item.id());
        mvc.perform(patch(patchPath(item.id())).header("Authorization",token(owner)).contentType("application/json").content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PROJECT_REQUEST"))
                .andExpect(jsonPath("$.message").value("Invalid project request"));
        assertThat(jdbc.queryForMap("SELECT * FROM project_milestones WHERE id=?",item.id())).isEqualTo(before);
    }
    @ParameterizedTest @ValueSource(strings={"{}","{\"title\":\"Missing date\"}","{\"dueDate\":\"2026-01-01\"}",
        "{\"title\":42,\"dueDate\":\"2026-01-01\"}","{\"title\":\"X\",\"dueDate\":false}","{\"title\":\"X\",\"dueDate\":\"2026-02-30\"}",
        "{\"title\":\"X\",\"dueDate\":\"2026-01-01\",\"status\":\"ACHIEVED\"}","{\"title\":\"X\",\"dueDate\":\"2026-01-01\",\"projectId\":null}"})
    void invalidCreationNeverInserts(String body) throws Exception {
        mvc.perform(post(path()).header("Authorization",token(owner)).contentType("application/json").content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Invalid project request"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM project_milestones",Integer.class)).isZero();
    }
    @Test void titleLengthAndRequiredDatesMatchContract() throws Exception {
        String title="x".repeat(200);
        mvc.perform(post(path()).header("Authorization",token(owner)).contentType("application/json").content("{\"title\":\""+title+"\",\"dueDate\":\"0001-01-01\"}"))
                .andExpect(status().isCreated());
        var item=milestone();
        for(String body:List.of("{\"title\":\""+title+"x\"}","{\"title\":\"\"}"))
            mvc.perform(patch(patchPath(item.id())).header("Authorization",token(owner)).contentType("application/json").content(body)).andExpect(status().isBadRequest());
    }
    @Test void omittedFieldsAndCurrentStatusAreIdempotent() throws Exception {
        var item=milestone();
        mvc.perform(patch(patchPath(item.id())).header("Authorization",token(owner)).contentType("application/json").content("{\"title\":\"Renamed\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.dueDate").value("2026-01-01")).andExpect(jsonPath("$.status").value("PLANNED"));
        milestones.update(project,item.id(),owner.id(),request("{\"status\":\"ACHIEVED\"}"));
        var before=jdbc.queryForMap("SELECT * FROM project_milestones WHERE id=?",item.id());
        mvc.perform(patch(patchPath(item.id())).header("Authorization",token(owner)).contentType("application/json").content("{\"status\":\"ACHIEVED\"}"))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForMap("SELECT * FROM project_milestones WHERE id=?",item.id())).isEqualTo(before);
    }
    @ParameterizedTest @ValueSource(strings={"{\"title\":\"Changed\"}","{\"dueDate\":\"2028-01-01\"}","{\"status\":\"PLANNED\"}"})
    void achievedIsTerminal(String body) throws Exception {
        var item=milestone();milestones.update(project,item.id(),owner.id(),request("{\"status\":\"ACHIEVED\"}"));
        var before=jdbc.queryForMap("SELECT * FROM project_milestones WHERE id=?",item.id());
        mvc.perform(patch(patchPath(item.id())).header("Authorization",token(owner)).contentType("application/json").content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MILESTONE_CONFLICT"));
        assertThat(jdbc.queryForMap("SELECT * FROM project_milestones WHERE id=?",item.id())).isEqualTo(before);
    }
    @Test void archivedReadsRemainAvailableButBothMutationsConflict() throws Exception {
        var item=milestone();jdbc.update("UPDATE projects SET status='ARCHIVED' WHERE id=?",project);
        mvc.perform(get(path()).header("Authorization",token(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(post(path()).header("Authorization",token(owner)).contentType("application/json").content("{\"title\":\"X\",\"dueDate\":\"2026-01-01\"}"))
                .andExpect(status().isConflict());
        mvc.perform(patch(patchPath(item.id())).header("Authorization",token(owner)).contentType("application/json").content("{\"status\":\"ACHIEVED\"}"))
                .andExpect(status().isConflict());
    }
    @Test void crossProjectMilestonesAreNotDisclosedOrChanged() throws Exception {
        var item=milestone();var before=jdbc.queryForMap("SELECT * FROM project_milestones WHERE id=?",item.id());
        UUID other=creation.createProject(owner.id(),new CreateProjectRequest("Other",null,null,null,null,null,null,null)).id();
        mvc.perform(patch("/api/v1/projects/"+other+"/milestones/"+item.id()).header("Authorization",token(owner)).contentType("application/json").content("{\"title\":\"Changed\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MILESTONE_NOT_FOUND"));
        assertThat(jdbc.queryForMap("SELECT * FROM project_milestones WHERE id=?",item.id())).isEqualTo(before);
        mvc.perform(get("/api/v1/projects/"+other+"/milestones").header("Authorization",token(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }
    @ParameterizedTest @ValueSource(strings={"page=-1&size=20","page=2147483647&size=100","page=0&size=0","page=0&size=101"})
    void unsupportedPaginationReturns400(String query) throws Exception {
        mvc.perform(get(path()+"?"+query).header("Authorization",token(owner))).andExpect(status().isBadRequest());
    }
    @Test void listIsScopedPaginatedAndOrderedByDueDateThenUuid() throws Exception {
        var a=milestone();var b=milestone();var c=milestones.create(project,owner.id(),new CreateMilestoneRequest("Earlier",java.time.LocalDate.of(2025,1,1)));
        List<UUID> expected=jdbc.queryForList("SELECT id FROM project_milestones WHERE project_id=? ORDER BY due_date,id",UUID.class,project);
        for(int page=0;page<3;page++)mvc.perform(get(path()+"?page="+page+"&size=1").header("Authorization",token(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(expected.get(page).toString())).andExpect(jsonPath("$.totalElements").value(3));
        mvc.perform(get(path()+"?page=2147483647&size=1").header("Authorization",token(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
    }
    @Test void concurrentPartialUpdatesPreserveBothChanges() throws Exception {
        var item=milestone();var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{start.await();return milestones.update(project,item.id(),owner.id(),request("{\"title\":\"Concurrent\"}"));});
            var b=pool.submit(()->{start.await();return milestones.update(project,item.id(),owner.id(),request("{\"dueDate\":\"2027-02-01\"}"));});
            start.countDown();a.get(15,TimeUnit.SECONDS);b.get(15,TimeUnit.SECONDS);
        }
        var state=jdbc.queryForMap("SELECT title,due_date FROM project_milestones WHERE id=?",item.id());
        assertThat(state.get("title")).isEqualTo("Concurrent");assertThat(state.get("due_date").toString()).isEqualTo("2027-02-01");
    }
    @Test void rollbackLeavesMilestoneAndProjectUnchanged(){
        var item=milestone();var before=jdbc.queryForMap("SELECT * FROM project_milestones WHERE id=?",item.id());
        assertThatThrownBy(()->tx().executeWithoutResult(t->{milestones.update(project,item.id(),owner.id(),request("{\"status\":\"ACHIEVED\"}"));throw new IllegalStateException("Rollback fixture");}))
                .isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForMap("SELECT * FROM project_milestones WHERE id=?",item.id())).isEqualTo(before);
    }
    @Test void cachedManagerCannotAuthorizeMutationAfterDemotion(){
        var actor=participant(ProjectRole.MANAGER);var item=milestone();
        UUID membership=jdbc.queryForObject("SELECT id FROM project_members WHERE project_id=? AND user_id=?",UUID.class,project,actor.id());
        assertThatThrownBy(()->tx().executeWithoutResult(t->{
            entityManager.find(ProjectMember.class,membership);
            jdbc.update("UPDATE project_members SET role='VIEWER' WHERE id=?",membership);
            milestones.update(project,item.id(),actor.id(),request("{\"status\":\"ACHIEVED\"}"));
        })).isInstanceOf(ProjectAccessDeniedException.class);
    }
    @Test void anonymousAndMalformedOrMissingIdsHaveSafeErrors() throws Exception {
        mvc.perform(get(path())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/projects/invalid/milestones").header("Authorization",token(owner))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/projects/"+UUID.randomUUID()+"/milestones").header("Authorization",token(owner))).andExpect(status().isNotFound());
        mvc.perform(patch(patchPath(UUID.randomUUID())).header("Authorization",token(owner)).contentType("application/json").content("{\"status\":\"ACHIEVED\"}"))
                .andExpect(status().isNotFound());
    }
    @Test void cachedPlannedMilestoneCannotBeEditedAfterConcurrentCompletion() throws Exception {
        var item=milestone();var loaded=new CountDownLatch(1);var completed=new CountDownLatch(1);
        try(var pool=Executors.newSingleThreadExecutor()) {
            var edit=pool.submit(()->tx().executeWithoutResult(t->{
                assertThat(entityManager.find(ProjectMilestone.class,item.id()).getStatus()).isEqualTo(MilestoneStatus.PLANNED);
                loaded.countDown();awaitLatch(completed);
                milestones.update(project,item.id(),owner.id(),request("{\"title\":\"Stale edit\"}"));
            }));
            try {
                awaitLatch(loaded);
                milestones.update(project,item.id(),owner.id(),request("{\"status\":\"ACHIEVED\"}"));
            } finally {completed.countDown();}
            assertThatThrownBy(()->edit.get(15,TimeUnit.SECONDS)).hasCauseInstanceOf(MilestoneConflictException.class);
        } finally {completed.countDown();}
        assertThat(jdbc.queryForObject("SELECT title FROM project_milestones WHERE id=?",String.class,item.id())).isEqualTo("Delivery");
    }
    private static void awaitLatch(CountDownLatch latch){
        try{assertThat(latch.await(15,TimeUnit.SECONDS)).isTrue();}
        catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}
    }
    @Test void v8ToV9PreservesExistingProjectMembershipAndConfiguration() throws Exception {
        String schema="milestone_migration_"+UUID.randomUUID().toString().replace("-","");
        try {
            org.flywaydb.core.Flyway.configure().dataSource(dbUrl,dbUser,dbPassword).schemas(schema).defaultSchema(schema).target("8").load().migrate();
            try(var connection=dataSource.getConnection();var statement=connection.createStatement()) {
                connection.setAutoCommit(false);statement.execute("SET LOCAL search_path TO "+schema);
                statement.execute("INSERT INTO users(id,first_name,last_name,email,phone_number,password_hash) VALUES ('"+owner.id()+"','Old','Owner','old@example.com','+254712345678','fixture-hash')");
                statement.execute("INSERT INTO projects(id,creator_user_id,owner_user_id,name) VALUES ('"+project+"','"+owner.id()+"','"+owner.id()+"','Existing')");
                statement.execute("INSERT INTO project_members(project_id,user_id,role) VALUES ('"+project+"','"+owner.id()+"','MANAGER')");
                statement.execute("INSERT INTO project_enabled_views VALUES ('"+project+"','LIST')");connection.commit();
            }
            var result=org.flywaydb.core.Flyway.configure().dataSource(dbUrl,dbUser,dbPassword).schemas(schema).defaultSchema(schema).target("9").load().migrate();
            assertThat(result.migrationsExecuted).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT name FROM "+schema+".projects WHERE id=?",String.class,project)).isEqualTo("Existing");
            assertThat(jdbc.queryForObject("SELECT role FROM "+schema+".project_members WHERE project_id=? AND user_id=?",String.class,project,owner.id())).isEqualTo("MANAGER");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".project_enabled_views",Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".project_milestones",Integer.class)).isZero();
        } finally {jdbc.execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE");}
    }

    @ParameterizedTest @ValueSource(strings={"1-1-1-1-1","AAAAAAAAAAAAAAAAAAAAAA==","AAAAAAAAAAAAAAAAAAAAAA",
        "00000000000000000000000000000001","{00000000-0000-0000-0000-000000000001}",
        "urn:uuid:00000000-0000-0000-0000-000000000001"," 00000000-0000-0000-0000-000000000001",
        "00000000-0000-0000-0000-000000000001 ","00000000-0000-0000-0000-00000000000g"})
    void noncanonicalPathUuidsReturnSafe400AndNeverChangePersistedMilestones(String invalid) throws Exception {
        var item=milestone();String token=token(owner);
        var before=jdbc.queryForList("SELECT * FROM project_milestones ORDER BY id");
        String invalidProject="/api/v1/projects/"+invalid+"/milestones";
        var responses=List.of(
            mvc.perform(get(new java.net.URI(null,null,invalidProject,null)).header("Authorization",token)).andExpect(status().isBadRequest()).andReturn().getResponse(),
            mvc.perform(post(new java.net.URI(null,null,invalidProject,null)).header("Authorization",token).contentType("application/json")
                .content("{\"title\":\"Must not insert\",\"dueDate\":\"2027-01-01\"}")).andExpect(status().isBadRequest()).andReturn().getResponse(),
            mvc.perform(patch(new java.net.URI(null,null,invalidProject+"/"+item.id(),null)).header("Authorization",token).contentType("application/json")
                .content("{\"title\":\"Must not modify\"}")).andExpect(status().isBadRequest()).andReturn().getResponse(),
            mvc.perform(patch(new java.net.URI(null,null,path()+"/"+invalid,null)).header("Authorization",token).contentType("application/json")
                .content("{\"title\":\"Must not modify\"}")).andExpect(status().isBadRequest()).andReturn().getResponse());
        for(var response:responses){
            String json=response.getContentAsString();var error=tools.jackson.databind.json.JsonMapper.builder().build().readValue(json,Map.class);
            assertThat(error.keySet()).containsExactlyInAnyOrder("code","message","timestamp");
            assertThat(error).containsEntry("code","INVALID_PROJECT_REQUEST").containsEntry("message","Invalid project request");
            assertThat(json).doesNotContain("UUID.fromString","Invalid milestone path UUID","IllegalArgumentException","stackTrace");
        }
        assertThat(jdbc.queryForList("SELECT * FROM project_milestones ORDER BY id")).isEqualTo(before);
    }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void canonicalPathUuidsAcceptEitherHexCase(boolean upperCase) throws Exception {
        var item=milestone();String projectText=project.toString(),milestoneText=item.id().toString();
        if(upperCase){projectText=projectText.toUpperCase(Locale.ROOT);milestoneText=milestoneText.toUpperCase(Locale.ROOT);}
        String url="/api/v1/projects/"+projectText+"/milestones";String token=token(owner);
        mvc.perform(get(url).header("Authorization",token)).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(post(url).header("Authorization",token).contentType("application/json").content("{\"title\":\"Canonical\",\"dueDate\":\"2027-01-01\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.projectId").value(project.toString()));
        mvc.perform(patch(url+"/"+milestoneText).header("Authorization",token).contentType("application/json").content("{\"status\":\"ACHIEVED\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(item.id().toString())).andExpect(jsonPath("$.status").value("ACHIEVED"));
    }

}
