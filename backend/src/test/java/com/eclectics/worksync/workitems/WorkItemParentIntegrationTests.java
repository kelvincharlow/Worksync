package com.eclectics.worksync.workitems;

import com.eclectics.worksync.auth.service.JwtService;
import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.entity.*;
import com.eclectics.worksync.projects.service.*;
import com.eclectics.worksync.users.dto.*;
import com.eclectics.worksync.users.entity.*;
import com.eclectics.worksync.users.service.UserService;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"debug=false","logging.level.org.springframework=WARN"})
@AutoConfigureMockMvc @ActiveProfiles("test")
class WorkItemParentIntegrationTests {
    @Autowired MockMvc mvc; @Autowired JdbcTemplate jdbc; @Autowired UserService users;
    @Autowired ProjectService projects; @Autowired ProjectTeamService team;
    @Autowired ProjectConfigurationService configuration; @Autowired JwtService jwt;
    @Autowired javax.sql.DataSource dataSource;
    @Autowired PlatformTransactionManager transactions; @MockitoBean JavaMailSender mail;
    UserResponse owner,manager,lead,developer,other; UUID project;
    @BeforeEach void setup() {
        cleanup(); owner=user(); var admin=user(); jdbc.update("UPDATE users SET role='ADMIN' WHERE id=?",admin.id());
        users.updatePermissions(admin.id(),owner.id(),new UpdatePermissionsRequest(List.of(OrganizationPermission.PROJECT_CREATE)));
        project=projects.createProject(owner.id(),new CreateProjectRequest("Workflow policy",null,null,null,null,null,null,null)).id();
        manager=member(ProjectRole.MANAGER,null);lead=member(ProjectRole.MEMBER,ProjectResponsibility.TECHNICAL_LEAD);
        developer=member(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);other=member(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);
        var patch=new UpdateProjectConfigurationRequest();patch.setEnabledWorkTypes(tools.jackson.databind.json.JsonMapper.builder().build().readTree(new java.io.StringReader("[\"TASK\",\"BUG\",\"EPIC\",\"STORY\"]")));configuration.update(project,owner.id(),patch);
    }
    @AfterEach void cleanup() {new TransactionTemplate(transactions).executeWithoutResult(t->{for(String table:List.of("work_item_history","bug_verifications","bug_details","work_item_links","work_items","organization_permissions","project_members","projects","refresh_tokens","password_reset_tokens","users"))jdbc.update("DELETE FROM "+table);});}
    UserResponse user(){var u=users.createPendingUser(new CreateUserCommand("Workflow","Fixture",UUID.randomUUID()+"@example.invalid","+254712345678","fixture-hash"));jdbc.update("UPDATE users SET status='ACTIVE' WHERE id=?",u.id());return users.getUserById(u.id());}
    UserResponse member(ProjectRole role,ProjectResponsibility responsibility){var u=user();team.addMember(project,owner.id(),new AddProjectMemberRequest(u.id(),role,responsibility));return u;}
    String token(UserResponse u){return "Bearer "+jwt.generateToken(u.id().toString(),u.email(),"USER","ACTIVE",Set.of());}
    String path(){return "/api/v1/projects/"+project+"/work-items";}
    String create(String type,UUID assignee) throws Exception {String payload="{\"type\":\""+type+"\",\"title\":\"Real workflow record\""+(assignee==null?"":",\"assigneeId\":\""+assignee+"\"")+"}";return mvc.perform(post(path()).header("Authorization",token(owner)).contentType("application/json").content(payload)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();}
    String id(String json){return tools.jackson.databind.json.JsonMapper.builder().build().readTree(new java.io.StringReader(json)).get("id").asString();}
    @Autowired com.eclectics.worksync.workitems.service.WorkItemService work;
    @Autowired jakarta.persistence.EntityManager em;
    String body(String parent) { return "{\"parentId\":"+(parent==null?"null":"\""+parent+"\"")+"}"; }
    org.springframework.test.web.servlet.ResultActions parent(String item, UserResponse actor, String body) throws Exception {
        return mvc.perform(patch(path()+"/"+item+"/parent").header("Authorization",token(actor)).contentType("application/json").content(body));
    }
    Map<String,Object> stored(String id) { return jdbc.queryForMap("SELECT * FROM work_items WHERE id=?",UUID.fromString(id)); }
    @ParameterizedTest @ValueSource(strings={"OWNER","MANAGER","LEAD"})
    void plannersLinkRelinkAndClearWithoutChangingContentOrAssignment(String role) throws Exception {
        var actor=role.equals("OWNER")?owner:role.equals("MANAGER")?manager:lead;
        String epic=id(create("EPIC",null)),story=id(create("STORY",null)),story2=id(create("STORY",null)),task=id(create("TASK",developer.id()));
        parent(story,actor,body(epic)).andExpect(status().isOk()).andExpect(jsonPath("$.parentId").value(epic));
        var before=stored(task);
        parent(task,actor,body(story)).andExpect(status().isOk()).andExpect(jsonPath("$.parentId").value(story));
        parent(task,actor,body(story2)).andExpect(status().isOk()).andExpect(jsonPath("$.parentId").value(story2));
        parent(task,actor,body(null)).andExpect(status().isOk()).andExpect(jsonPath("$.parentId").isEmpty());
        var after=stored(task);before.remove("updated_at");after.remove("updated_at");assertThat(after).isEqualTo(before);
        var unchanged=stored(task);parent(task,actor,body(null)).andExpect(status().isOk());assertThat(stored(task)).isEqualTo(unchanged);
    }
    @ParameterizedTest @ValueSource(strings={"{}","{\"parentId\":1}","{\"parentId\":false}","{\"parentId\":[]}","{\"parentId\":{}}","{\"parentId\":\"1-1-1-1-1\"}","{\"parentId\":\"AAAAAAAAAAAAAAAAAAAAAA==\"}","{\"parentId\":null,\"extra\":true}","{\"parentId\":null,\"parentId\":null}"})
    void strictRequestRejectsMalformedPayloadWithoutWrites(String payload) throws Exception {
        String task=id(create("TASK",developer.id()));var before=stored(task);
        parent(task,owner,payload).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").exists());assertThat(stored(task)).isEqualTo(before);
    }
    @Test void rolesAndAccountStateCannotBypassPlannerAuthorization() throws Exception {
        String task=id(create("TASK",developer.id())),story=id(create("STORY",null));
        var qa=member(ProjectRole.MEMBER,ProjectResponsibility.QA_TESTER);var viewer=member(ProjectRole.VIEWER,null);var admin=user();jdbc.update("UPDATE users SET role='ADMIN' WHERE id=?",admin.id());
        for(var actor:List.of(developer,qa,viewer))parent(task,actor,body(story)).andExpect(status().isForbidden());
        parent(task,admin,body(story)).andExpect(status().isNotFound());
        jdbc.update("UPDATE users SET status='BLOCKED' WHERE id=?",lead.id());parent(task,lead,body(story)).andExpect(status().isUnauthorized());assertThat(stored(task).get("parent_id")).isNull();
    }
    @Test void invalidTypesCyclesDepthAndCrossProjectTargetsLeaveOriginalState() throws Exception {
        String epic=id(create("EPIC",null)),story=id(create("STORY",null)),task=id(create("TASK",null)),child=id(create("TASK",null));
        parent(task,owner,body(story)).andExpect(status().isOk());var before=stored(task);
        parent(task,owner,body(epic)).andExpect(status().isBadRequest());parent(story,owner,body(task)).andExpect(status().isBadRequest());parent(task,owner,body(task)).andExpect(status().isBadRequest());
        parent(child,owner,body(task)).andExpect(status().isOk());parent(task,owner,body(child)).andExpect(status().isBadRequest());
        String grandchild=id(create("TASK",null));parent(grandchild,owner,body(child)).andExpect(status().isBadRequest());
        parent(epic,owner,body(null)).andExpect(status().isBadRequest());
        UUID otherProject=projects.createProject(owner.id(),new CreateProjectRequest("Other",null,null,null,null,null,null,null)).id();
        jdbc.update("UPDATE work_items SET project_id=? WHERE id=?",otherProject,UUID.fromString(epic));
        parent(task,owner,body(epic)).andExpect(status().isNotFound());assertThat(stored(task)).isEqualTo(before);
    }
    @Test void canonicalPathsMissingBodiesAndUppercaseAreHandledLocally() throws Exception {
        String task=id(create("TASK",null)),story=id(create("STORY",null));
        mvc.perform(patch(path()+"/"+task+"/parent").header("Authorization",token(owner))).andExpect(status().isBadRequest());
        mvc.perform(patch("/api/v1/projects/1-1-1-1-1/work-items/"+task+"/parent").header("Authorization",token(owner)).contentType("application/json").content(body(story))).andExpect(status().isBadRequest());
        parent("1-1-1-1-1",owner,body(story)).andExpect(status().isBadRequest());
        parent(task.toUpperCase(),owner,body(story.toUpperCase())).andExpect(status().isOk()).andExpect(jsonPath("$.parentId").value(story));
    }
    @Test void cachedAncestorAndRollbackDoNotCorruptHierarchy() throws Exception {
        String task=id(create("TASK",null)),parent=id(create("TASK",null)),root=id(create("TASK",null));
        var tx=new TransactionTemplate(transactions);tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.executeWithoutResult(t->{em.find(com.eclectics.worksync.workitems.entity.WorkItem.class,UUID.fromString(parent));jdbc.update("UPDATE work_items SET parent_id=? WHERE id=?",UUID.fromString(root),UUID.fromString(parent));
            assertThatThrownBy(()->work.updateParent(project,UUID.fromString(task),owner.id(),UUID.fromString(parent))).isInstanceOf(com.eclectics.worksync.workitems.exception.InvalidWorkItemRelationshipException.class);t.setRollbackOnly();});
        assertThat(stored(task).get("parent_id")).isNull();assertThat(stored(parent).get("parent_id")).isNull();
        tx.executeWithoutResult(t->{work.updateParent(project,UUID.fromString(task),owner.id(),UUID.fromString(parent));t.setRollbackOnly();});assertThat(stored(task).get("parent_id")).isNull();
    }
    @Test void archiveRaceWaitsForProjectLockThenRejectsWithoutMutation() throws Exception {
        String task=id(create("TASK",null)),story=id(create("STORY",null));var before=stored(task);
        var pool=java.util.concurrent.Executors.newSingleThreadExecutor();
        try(var connection=dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try(var lock=connection.prepareStatement("SELECT id FROM projects WHERE id=? FOR UPDATE")){lock.setObject(1,project);lock.executeQuery().close();}
            var start=new java.util.concurrent.CountDownLatch(1);
            var result=pool.submit(()->{start.countDown();return parent(task,owner,body(story)).andReturn().getResponse().getStatus();});
            assertThat(start.await(5,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10);boolean waiting=false;
            while(System.nanoTime()<deadline){if(jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND wait_event_type='Lock' AND query ILIKE '%projects%'",Integer.class)>0){waiting=true;break;}Thread.onSpinWait();}
            assertThat(waiting).isTrue();assertThat(result.isDone()).isFalse();
            try(var update=connection.prepareStatement("UPDATE projects SET status='ARCHIVED' WHERE id=?")){update.setObject(1,project);update.executeUpdate();}connection.commit();
            assertThat(result.get(10,java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(409);assertThat(stored(task)).isEqualTo(before);
        } finally {pool.shutdown();if(!pool.awaitTermination(15,java.util.concurrent.TimeUnit.SECONDS)){pool.shutdownNow();assertThat(pool.awaitTermination(5,java.util.concurrent.TimeUnit.SECONDS)).isTrue();}}
    }
    @Test void concurrentOpposingParentsCannotCommitACycle() throws Exception {
        String first=id(create("TASK",null)),second=id(create("TASK",null));
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);var start=new java.util.concurrent.CountDownLatch(1);
        try {
            var a=pool.submit(()->{start.await();return parent(first,owner,body(second)).andReturn().getResponse().getStatus();});
            var b=pool.submit(()->{start.await();return parent(second,owner,body(first)).andReturn().getResponse().getStatus();});
            start.countDown();assertThat(List.of(a.get(15,java.util.concurrent.TimeUnit.SECONDS),b.get(15,java.util.concurrent.TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,400);
            UUID firstParent=(UUID)stored(first).get("parent_id"),secondParent=(UUID)stored(second).get("parent_id");
            assertThat((firstParent==null) != (secondParent==null)).isTrue();
        } finally {pool.shutdown();if(!pool.awaitTermination(15,java.util.concurrent.TimeUnit.SECONDS)){pool.shutdownNow();assertThat(pool.awaitTermination(5,java.util.concurrent.TimeUnit.SECONDS)).isTrue();}}
    }

}
