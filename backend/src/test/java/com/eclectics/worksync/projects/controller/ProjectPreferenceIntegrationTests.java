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
class ProjectPreferenceIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserService users;
    @Autowired ProjectService creation;
    @Autowired ProjectTeamService teams;
    @Autowired ProjectArchiveService archives;
    @Autowired javax.sql.DataSource dataSource;
    @org.springframework.beans.factory.annotation.Value("${spring.datasource.url}") String dbUrl;
    @org.springframework.beans.factory.annotation.Value("${spring.datasource.username}") String dbUser;
    @org.springframework.beans.factory.annotation.Value("${spring.datasource.password}") String dbPassword;
    @Autowired PlatformTransactionManager manager;
    @Autowired EntityManager entityManager;
    @Autowired JwtService jwt;
    @MockitoBean JavaMailSender sender;
    @Autowired ProjectPreferenceService preferences;
    UserResponse member;
    UserResponse owner;
    UUID project;
    TransactionTemplate tx(){var t=new TransactionTemplate(manager);t.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);return t;}
    @BeforeEach void setup(){
        cleanup();owner=fixture(SystemRole.USER,AccountStatus.ACTIVE);
        var admin=fixture(SystemRole.ADMIN,AccountStatus.ACTIVE);
        users.updatePermissions(admin.id(),owner.id(),new UpdatePermissionsRequest(List.of(OrganizationPermission.PROJECT_CREATE)));
        project=creation.createProject(owner.id(),new CreateProjectRequest("Transfer",null,null,null,null,null,null,null)).id();
        member=participant(ProjectRole.MEMBER);
    }
    @AfterEach void cleanup(){tx().executeWithoutResult(t->{for(String table:List.of("work_item_history","project_milestones","bug_verifications","bug_details","work_item_links","work_items","organization_permissions","project_members","projects","refresh_tokens","password_reset_tokens","users"))jdbc.update("DELETE FROM "+table);});}
    UserResponse fixture(SystemRole role,AccountStatus status){
        var u=users.createPendingUser(new CreateUserCommand("Test","Person",UUID.randomUUID()+"@example.com","+254712345678","fixture-hash"));
        jdbc.update("UPDATE users SET role=?,status=? WHERE id=?",role.name(),status.name(),u.id());return users.getUserById(u.id());
    }
    UserResponse participant(ProjectRole role){var u=fixture(SystemRole.USER,AccountStatus.ACTIVE);teams.addMember(project,owner.id(),new AddProjectMemberRequest(u.id(),role,role==ProjectRole.MEMBER?ProjectResponsibility.DEVELOPER:null));return u;}
    String token(UserResponse u){return "Bearer "+jwt.generateToken(u.id().toString(),u.email(),"ADMIN","ACTIVE",Set.of("PROJECT_CREATE"));}
    String path(){return "/api/v1/projects/"+project+"/preferences/me";}


    int count(){return jdbc.queryForObject("SELECT count(*) FROM project_workspace_preferences",Integer.class);}
    org.springframework.test.web.servlet.ResultActions update(UserResponse actor,String body) throws Exception {
        return mvc.perform(patch(path()).header("Authorization",token(actor)).contentType("application/json").content(body));
    }
    @ParameterizedTest @EnumSource(ProjectResponsibility.class)
    void eachResponsibilityGetsDefaultsWithoutInsert(ProjectResponsibility responsibility) throws Exception {
        jdbc.update("UPDATE project_members SET responsibility=? WHERE project_id=? AND user_id=?",responsibility.name(),project,member.id());
        mvc.perform(get(path()).header("Authorization",token(member))).andExpect(status().isOk())
          .andExpect(jsonPath("$.userId").value(member.id().toString()))
          .andExpect(jsonPath("$.preferences.preferredView").value("PLANNING"))
          .andExpect(jsonPath("$.preferences.filters").isEmpty())
          .andExpect(jsonPath("$.effectiveLandingPage").value(switch(responsibility){case TECHNICAL_LEAD->"TECHNICAL_OVERVIEW";case DEVELOPER->"DEVELOPMENT_OVERVIEW";case QA_TESTER->"TESTING_OVERVIEW";}));
        assertThat(count()).isZero();
    }
    @Test void savesChoicesRetainsOmittedAndReplacesFilters() throws Exception {
        update(member,"{\"preferredView\":\"BOARD\",\"landingPage\":\"TECHNICAL_OVERVIEW\",\"filters\":{\"type\":\"TASK\",\"status\":\"TODO\",\"assignedToMe\":true}}")
          .andExpect(status().isOk()).andExpect(jsonPath("$.preferences.preferredView").value("BOARD"))
          .andExpect(jsonPath("$.effectiveView").value("PLANNING")).andExpect(jsonPath("$.effectiveLandingPage").value("PLANNING"));
        update(member,"{\"sort\":\"DUE_DATE_ASC\",\"filters\":{\"priority\":\"HIGH\"}}")
          .andExpect(status().isOk()).andExpect(jsonPath("$.preferences.preferredView").value("BOARD"))
          .andExpect(jsonPath("$.preferences.filters.status").doesNotExist());
        update(member,"{\"filters\":{}}").andExpect(status().isOk()).andExpect(jsonPath("$.preferences.filters").isEmpty());
        assertThat(count()).isEqualTo(1);
        assertThat(preferences.get(project,member.id()).preferences().sort()).isEqualTo(PreferenceSort.DUE_DATE_ASC);
    }
    static java.util.stream.Stream<String> invalidBodies(){return java.util.stream.Stream.of(
      "{}","null","[]","{\"userId\":\"x\"}","{\"preferredView\":null}","{\"preferredView\":1}","{\"preferredView\":true}",
      "{\"preferredView\":\"UNKNOWN\"}","{\"preferredView\":\"LIST\",\"preferredView\":\"BOARD\"}",
      "{\"filters\":null}","{\"filters\":[]}","{\"filters\":{\"type\":null}}","{\"filters\":{\"priority\":\"URGENT\"}}",
      "{\"filters\":{\"assignedToMe\":\"true\"}}","{\"filters\":{\"assignedToMe\":1}}",
      "{\"filters\":{\"assignedToMe\":true,\"assignedToMe\":false}}","{\"filters\":{\"unknown\":true}}",
      "{\"filters\":{\"status\":\"TODO\",\"bugStatus\":\"REPORTED\"}}","{\"filters\":{\"type\":\"BUG\",\"status\":\"TODO\"}}",
      "{\"filters\":{\"type\":\"TASK\",\"bugStatus\":\"CLOSED\"}}","{\"filters\":{\"status\":\"REPORTED\"}}");}
    @ParameterizedTest @MethodSource("invalidBodies") void rejectsInvalidWithoutPersistence(String body) throws Exception {
      update(member,body).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PROJECT_REQUEST"));assertThat(count()).isZero();
    }
    @ParameterizedTest @EnumSource(ProjectRole.class) void onlyMemberRoleAllowed(ProjectRole role) throws Exception {
      var actor=role==ProjectRole.MANAGER?owner:role==ProjectRole.MEMBER?member:participant(role);
      int expected=role==ProjectRole.MEMBER?200:403;
      mvc.perform(get(path()).header("Authorization",token(actor))).andExpect(status().is(expected));
      update(actor,"{\"groupBy\":\"STATUS\"}").andExpect(status().is(expected));
    }
    @Test void outsidersAndOrganizationPrivilegesDoNotBypassMembership() throws Exception {
      var admin=fixture(SystemRole.ADMIN,AccountStatus.ACTIVE);
      users.updatePermissions(admin.id(),admin.id(),new UpdatePermissionsRequest(List.of(OrganizationPermission.PROJECT_CREATE)));
      mvc.perform(get(path()).header("Authorization",token(admin))).andExpect(status().isNotFound());
      update(admin,"{\"sort\":\"PRIORITY_DESC\"}").andExpect(status().isNotFound());
      mvc.perform(get(path())).andExpect(status().isUnauthorized());
    }
    @Test void archivedReadsAllowedWritesRejected() throws Exception {
      update(member,"{\"preferredView\":\"LIST\"}").andExpect(status().isOk());archives.archive(project,owner.id());
      mvc.perform(get(path()).header("Authorization",token(member))).andExpect(status().isOk()).andExpect(jsonPath("$.preferences.preferredView").value("LIST"));
      update(member,"{\"preferredView\":\"BOARD\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_ARCHIVED"));
    }
    @ParameterizedTest @ValueSource(strings={"1-1-1-1-1","AAAAAAAAAAAAAAAAAAAAAA==","not-a-uuid"})
    void invalidPathRejected(String id) throws Exception {
      String url="/api/v1/projects/"+id+"/preferences/me";
      mvc.perform(get(url).header("Authorization",token(member))).andExpect(status().isBadRequest());
      mvc.perform(patch(url).header("Authorization",token(member)).contentType("application/json").content("{\"filters\":{}}"))
       .andExpect(status().isBadRequest());assertThat(count()).isZero();
    }
    @Test void uppercaseUuidAcceptedAndMissingBodyRejected() throws Exception {
      mvc.perform(get(path().toUpperCase().replace("/API/V1/PROJECTS/","/api/v1/projects/").replace("/PREFERENCES/ME","/preferences/me")).header("Authorization",token(member))).andExpect(status().isOk());
      mvc.perform(patch(path()).header("Authorization",token(member)).contentType("application/json")).andExpect(status().isBadRequest());
    }
    @Test void personalAndProjectIsolation() throws Exception {
      update(member,"{\"groupBy\":\"ASSIGNEE\"}").andExpect(status().isOk());var other=participant(ProjectRole.MEMBER);
      assertThat(preferences.get(project,other.id()).preferences().groupBy()).isEqualTo(PreferenceGroup.NONE);
      var second=creation.createProject(owner.id(),new CreateProjectRequest("Other",null,null,null,null,null,null,null));
      mvc.perform(get("/api/v1/projects/"+second.id()+"/preferences/me").header("Authorization",token(member))).andExpect(status().isNotFound());
      teams.addMember(second.id(),owner.id(),new AddProjectMemberRequest(member.id(),ProjectRole.MEMBER,ProjectResponsibility.QA_TESTER));
      assertThat(preferences.get(second.id(),member.id()).preferences().groupBy()).isEqualTo(PreferenceGroup.NONE);
    }
    @Test void rolesAndMembershipDeletionRetainOrRemoveSavedPreferences() throws Exception {
      update(member,"{\"landingPage\":\"DEVELOPMENT_OVERVIEW\"}").andExpect(status().isOk());
      jdbc.update("UPDATE project_members SET responsibility='QA_TESTER' WHERE project_id=? AND user_id=?",project,member.id());
      assertThat(preferences.get(project,member.id()).effectiveLandingPage()).isEqualTo(PreferenceLandingPage.PLANNING);
      jdbc.update("UPDATE project_members SET role='MANAGER',responsibility=null WHERE project_id=? AND user_id=?",project,member.id());
      mvc.perform(get(path()).header("Authorization",token(member))).andExpect(status().isForbidden());assertThat(count()).isEqualTo(1);
      jdbc.update("DELETE FROM project_members WHERE project_id=? AND user_id=?",project,member.id());assertThat(count()).isZero();
    }
    @Test void rollbackDoesNotLeaveFirstPreferenceRecord(){
      assertThatThrownBy(()->tx().executeWithoutResult(t->{preferences.update(project,member.id(),new UpdateProjectPreferenceRequest(PreferenceView.BOARD,null,null,null,null));throw new IllegalStateException("rollback");})).isInstanceOf(IllegalStateException.class);
      assertThat(count()).isZero();
    }
    @Test void concurrentFirstWritesSerializeAndPreserveOmittedFields() throws Exception {
      var locked=new CountDownLatch(1);var release=new CountDownLatch(1);var attempting=new CountDownLatch(1);var pid=new java.util.concurrent.atomic.AtomicInteger();var pool=Executors.newFixedThreadPool(2);
      try{
       var first=pool.submit(()->tx().executeWithoutResult(t->{preferences.update(project,member.id(),new UpdateProjectPreferenceRequest(PreferenceView.BOARD,null,null,null,null));locked.countDown();await(release);}));
       await(locked);
       var second=pool.submit(()->tx().executeWithoutResult(t->{pid.set(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));attempting.countDown();preferences.update(project,member.id(),new UpdateProjectPreferenceRequest(null,null,null,PreferenceSort.PRIORITY_DESC,null));}));
       await(attempting);assertBlocked(pid.get());release.countDown();first.get(15,TimeUnit.SECONDS);second.get(15,TimeUnit.SECONDS);
       var saved=preferences.get(project,member.id()).preferences();assertThat(saved.preferredView()).isEqualTo(PreferenceView.BOARD);assertThat(saved.sort()).isEqualTo(PreferenceSort.PRIORITY_DESC);assertThat(count()).isEqualTo(1);
      }finally{release.countDown();pool.shutdownNow();}
    }

    @ParameterizedTest @EnumSource(value=AccountStatus.class,names="ACTIVE",mode=EnumSource.Mode.EXCLUDE)
    void inactiveMembershipNeverGrantsAccess(AccountStatus state) throws Exception {
      String bearer=token(member);jdbc.update("UPDATE users SET status=? WHERE id=?",state.name(),member.id());
      int expected=state==AccountStatus.PENDING_APPROVAL?403:401;
      mvc.perform(get(path()).header("Authorization",bearer)).andExpect(status().is(expected));
      assertThatThrownBy(()->preferences.get(project,member.id())).isInstanceOf(ProjectAccessDeniedException.class);
      assertThat(count()).isZero();
    }
    @ParameterizedTest @ValueSource(strings={"LIST","BOARD","PLANNING"})
    void savedViewNeverEnablesFeatures(String view) throws Exception {
      update(member,"{\"preferredView\":\""+view+"\"}").andExpect(status().isOk()).andExpect(jsonPath("$.effectiveView").value("PLANNING"));
      jdbc.update("INSERT INTO project_enabled_views(project_id,view) VALUES (?,'BOARD')",project);
      assertThat(preferences.get(project,member.id()).effectiveView()).isEqualTo(view.equals("BOARD")?PreferenceView.BOARD:PreferenceView.PLANNING);
      assertThat(preferences.get(project,member.id()).preferences().preferredView().name()).isEqualTo(view);
    }
    @Test void safeShapeAndValidBugFilterPersistAcrossFreshContexts() throws Exception {
      String json=update(member,"{\"filters\":{\"type\":\"BUG\",\"bugStatus\":\"IN_PROGRESS\",\"assignedToMe\":false}}").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
      var map=tools.jackson.databind.json.JsonMapper.builder().build().readValue(json,Map.class);
      assertThat(map.keySet()).containsExactlyInAnyOrder("projectId","userId","preferences","effectiveView","effectiveLandingPage");
      var separate=entityManager.getEntityManagerFactory().createEntityManager();
      try{var saved=separate.find(ProjectWorkspacePreference.class,new ProjectPreferenceId(project,member.id()));assertThat(saved.fields().filters().bugStatus()).isEqualTo(PreferenceBugStatus.IN_PROGRESS);assertThat(saved.fields().filters().assignedToMe()).isFalse();}finally{separate.close();}
    }
    @Test void cachedMemberCannotAuthorizeAfterRoleChanged(){
      tx().executeWithoutResult(t->{
       var managed=entityManager.createQuery("select m from ProjectMember m where m.projectId=:p and m.userId=:u",ProjectMember.class).setParameter("p",project).setParameter("u",member.id()).getSingleResult();
       jdbc.update("UPDATE project_members SET role='VIEWER',responsibility=null WHERE project_id=? AND user_id=?",project,member.id());
       assertThat(managed.getRole()).isEqualTo(ProjectRole.MEMBER);
       assertThatThrownBy(()->preferences.update(project,member.id(),new UpdateProjectPreferenceRequest(PreferenceView.BOARD,null,null,null,null))).isInstanceOf(ProjectAccessDeniedException.class);
       t.setRollbackOnly();
      });assertThat(count()).isZero();
    }
    @Test void migrationFromV10PreservesExistingDomainRecords() throws Exception {
      String schema="preferences_migration_"+UUID.randomUUID().toString().replace("-","");
      try{
       org.flywaydb.core.Flyway.configure().dataSource(dbUrl,dbUser,dbPassword).schemas(schema).defaultSchema(schema).target("10").load().migrate();
       try(var c=dataSource.getConnection();var q=c.createStatement()){
        c.setAutoCommit(false);q.execute("SET LOCAL search_path TO "+schema);
        q.execute("INSERT INTO users(id,first_name,last_name,email,phone_number,password_hash) VALUES ('"+owner.id()+"','Old','Owner','old@example.com','+254712345678','fixture-hash')");
        q.execute("INSERT INTO projects(id,creator_user_id,owner_user_id,name) VALUES ('"+project+"','"+owner.id()+"','"+owner.id()+"','Existing')");
        q.execute("INSERT INTO project_members(project_id,user_id,role) VALUES ('"+project+"','"+owner.id()+"','MANAGER')");
        q.execute("INSERT INTO project_enabled_views VALUES ('"+project+"','LIST')");
        q.execute("INSERT INTO project_milestones(project_id,title,due_date) VALUES ('"+project+"','Preserved milestone','2026-12-31')");
        UUID work=UUID.randomUUID();
        q.execute("INSERT INTO work_items(id,project_id,type,title,status,creator_id) VALUES ('"+work+"','"+project+"','BUG','Preserved bug','REPORTED','"+owner.id()+"')");
        q.execute("INSERT INTO work_item_history(project_id,work_item_id,actor_id,action,details) VALUES ('"+project+"','"+work+"','"+owner.id()+"','REPORTED','Preserved history')");
        c.commit();
       }
       var result=org.flywaydb.core.Flyway.configure().dataSource(dbUrl,dbUser,dbPassword).schemas(schema).defaultSchema(schema).target("11").load().migrate();
       assertThat(result.migrationsExecuted).isEqualTo(1);
       assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".users",Integer.class)).isEqualTo(1);
       assertThat(jdbc.queryForObject("SELECT view FROM "+schema+".project_enabled_views",String.class)).isEqualTo("LIST");
       assertThat(jdbc.queryForObject("SELECT title FROM "+schema+".project_milestones",String.class)).isEqualTo("Preserved milestone");
       assertThat(jdbc.queryForObject("SELECT title FROM "+schema+".work_items",String.class)).isEqualTo("Preserved bug");
       assertThat(jdbc.queryForObject("SELECT details FROM "+schema+".work_item_history",String.class)).isEqualTo("Preserved history");
       assertThat(jdbc.queryForObject("SELECT name FROM "+schema+".projects WHERE id=?",String.class,project)).isEqualTo("Existing");
       assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".project_members",Integer.class)).isEqualTo(1);
       assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".project_workspace_preferences",Integer.class)).isZero();
      }finally{jdbc.execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE");}
    }
    void assertBlocked(int pid){
      long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);boolean blocked=false;
      while(System.nanoTime()<deadline){blocked=Boolean.TRUE.equals(jdbc.queryForObject("SELECT cardinality(pg_blocking_pids(?))>0",Boolean.class,pid));if(blocked)break;Thread.yield();}
      assertThat(blocked).as("PostgreSQL confirms competing preference write waits").isTrue();
    }
    static void await(CountDownLatch latch){try{assertThat(latch.await(15,TimeUnit.SECONDS)).isTrue();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}}

    @ParameterizedTest @EnumSource(ProjectResponsibility.class)
    void appearancePersistsWithoutChangingRoleEntryOrOtherParticipants(ProjectResponsibility responsibility) throws Exception {
      jdbc.update("update project_members set responsibility=? where project_id=? and user_id=?",responsibility.name(),project,member.id());
      update(member,"{\"cardPalette\":\"OCEAN\",\"density\":\"COMFORTABLE\"}").andExpect(status().isOk())
       .andExpect(jsonPath("$.preferences.cardPalette").value("OCEAN")).andExpect(jsonPath("$.preferences.density").value("COMFORTABLE"))
       .andExpect(jsonPath("$.effectiveLandingPage").value(switch(responsibility){case TECHNICAL_LEAD->"TECHNICAL_OVERVIEW";case DEVELOPER->"DEVELOPMENT_OVERVIEW";case QA_TESTER->"TESTING_OVERVIEW";}));
      mvc.perform(get(path()).header("Authorization",token(member))).andExpect(jsonPath("$.preferences.cardPalette").value("OCEAN"));
      var other=participant(ProjectRole.MEMBER);assertThat(preferences.get(project,other.id()).preferences().cardPalette()).isEqualTo(PreferenceCardPalette.DEFAULT);
      update(member,"{\"filters\":{\"type\":\"TASK\"},\"landingPage\":\"BOARD\"}").andExpect(status().isOk());
      update(member,"{\"cardPalette\":\"FOREST\"}").andExpect(status().isOk()).andExpect(jsonPath("$.preferences.landingPage").value("BOARD"))
        .andExpect(jsonPath("$.preferences.filters.type").value("TASK")).andExpect(jsonPath("$.preferences.density").value("COMFORTABLE"));
      assertThat(jdbc.queryForObject("select card_palette from project_workspace_preferences where project_id=? and user_id=?",String.class,project,member.id())).isEqualTo("FOREST");
    }
    @ParameterizedTest @ValueSource(strings={"{\"cardPalette\":null}","{\"cardPalette\":17}","{\"cardPalette\":\"INVALID\"}","{\"density\":true}","{\"density\":null}","{\"density\":\"LARGE\"}","{\"cardPalette\":\"OCEAN\",\"cardPalette\":\"FOREST\"}"})
    void invalidAppearanceCannotInsertOrModify(String body) throws Exception {
      update(member,body).andExpect(status().isBadRequest());assertThat(count()).isZero();
    }
    @ParameterizedTest @ValueSource(strings={"MANAGER","VIEWER"})
    void appearanceRestrictedToMembers(String role) throws Exception {
      update(participant(ProjectRole.valueOf(role)),"{\"cardPalette\":\"OCEAN\"}").andExpect(status().isForbidden());
      update(owner,"{\"density\":\"COMFORTABLE\"}").andExpect(status().isForbidden());assertThat(count()).isZero();
    }
    @Test void archivedAppearanceMutationRejectedWithoutClearingSavedSettings() throws Exception {
      update(member,"{\"cardPalette\":\"SUNSET\"}").andExpect(status().isOk());
      archives.archive(project,owner.id());update(member,"{\"cardPalette\":\"DEFAULT\"}").andExpect(status().isConflict());
      mvc.perform(get(path()).header("Authorization",token(member))).andExpect(status().isOk()).andExpect(jsonPath("$.preferences.cardPalette").value("SUNSET"));
    }

    @Test void plainPalettePersistsWithoutClearingOtherPreferences() throws Exception {
      update(member,"{\"cardPalette\":\"OCEAN\",\"density\":\"COMFORTABLE\",\"filters\":{\"type\":\"TASK\"}}").andExpect(status().isOk());
      update(member,"{\"cardPalette\":\"PLAIN\"}").andExpect(status().isOk()).andExpect(jsonPath("$.preferences.cardPalette").value("PLAIN")).andExpect(jsonPath("$.preferences.density").value("COMFORTABLE")).andExpect(jsonPath("$.preferences.filters.type").value("TASK"));
      mvc.perform(get(path()).header("Authorization",token(member))).andExpect(status().isOk()).andExpect(jsonPath("$.preferences.cardPalette").value("PLAIN"));
    }
}
