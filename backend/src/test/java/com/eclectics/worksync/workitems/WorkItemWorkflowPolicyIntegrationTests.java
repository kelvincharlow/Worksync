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
class WorkItemWorkflowPolicyIntegrationTests {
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
    @Test void onlyAssigneeMayProgressTaskIncludingOwnerManagerLeadAndCreator() throws Exception {
        String id=id(create("TASK",developer.id()));var before=jdbc.queryForMap("SELECT * FROM work_items WHERE id=?",UUID.fromString(id));
        for(var actor:List.of(owner,manager,lead,other)) {
            mvc.perform(patch(path()+"/"+id).header("Authorization",token(actor)).contentType("application/json").content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isForbidden());
            assertThat(jdbc.queryForMap("SELECT * FROM work_items WHERE id=?",UUID.fromString(id))).isEqualTo(before);
        }
        for(String next:List.of("IN_PROGRESS","IN_REVIEW","DONE")) mvc.perform(patch(path()+"/"+id).header("Authorization",token(developer)).contentType("application/json").content("{\"status\":\""+next+"\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value(next));
    }
    @Test void managementMayEditContentWithoutChangingOthersTaskStatus() throws Exception {
        String id=id(create("TASK",developer.id()));mvc.perform(patch(path()+"/"+id).header("Authorization",token(owner)).contentType("application/json").content("{\"title\":\"Planning update\",\"status\":\"TODO\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Planning update")).andExpect(jsonPath("$.status").value("TODO"));
    }
    @Test void unassignedTaskMustBeAssignedBeforeProgressAndFormerAssigneeLosesAuthority() throws Exception {
        String id=id(create("TASK",null));mvc.perform(patch(path()+"/"+id).header("Authorization",token(owner)).contentType("application/json").content("{\"status\":\"IN_PROGRESS\"}")).andExpect(status().isForbidden());
        mvc.perform(patch(path()+"/"+id+"/assignee").header("Authorization",token(owner)).contentType("application/json").content("{\"assigneeId\":\""+owner.id()+"\"}")).andExpect(status().isOk());
        mvc.perform(patch(path()+"/"+id).header("Authorization",token(owner)).contentType("application/json").content("{\"status\":\"IN_PROGRESS\"}")).andExpect(status().isOk());
        mvc.perform(patch(path()+"/"+id+"/assignee").header("Authorization",token(owner)).contentType("application/json").content("{\"assigneeId\":\""+developer.id()+"\"}")).andExpect(status().isOk());
        mvc.perform(patch(path()+"/"+id).header("Authorization",token(owner)).contentType("application/json").content("{\"status\":\"IN_REVIEW\"}")).andExpect(status().isForbidden());
        mvc.perform(patch(path()+"/"+id).header("Authorization",token(developer)).contentType("application/json").content("{\"status\":\"IN_REVIEW\"}")).andExpect(status().isOk());
    }
    @ParameterizedTest @ValueSource(strings={"EPIC","STORY"})
    void newStructuresAreUnassignedAndCannotBeAssignedWhileLegacyAssignmentsRemain(String type) throws Exception {
        mvc.perform(post(path()).header("Authorization",token(owner)).contentType("application/json").content("{\"type\":\""+type+"\",\"title\":\"Invalid assigned structure\",\"assigneeId\":\""+developer.id()+"\"}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ASSIGNEE"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM work_items",Integer.class)).isZero();
        String id=id(create(type,null));assertThat(jdbc.queryForObject("SELECT assignee_id FROM work_items WHERE id=?",UUID.class,UUID.fromString(id))).isNull();
        jdbc.update("UPDATE work_items SET assignee_id=? WHERE id=?",developer.id(),UUID.fromString(id));var legacy=jdbc.queryForMap("SELECT * FROM work_items WHERE id=?",UUID.fromString(id));
        mvc.perform(patch(path()+"/"+id+"/assignee").header("Authorization",token(owner)).contentType("application/json").content("{\"assigneeId\":\""+other.id()+"\"}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ASSIGNEE"));
        assertThat(jdbc.queryForMap("SELECT * FROM work_items WHERE id=?",UUID.fromString(id))).isEqualTo(legacy);
    }
    @Test void directTodoToReviewStillRejectedAndRollsBackContent() throws Exception {
        String id=id(create("TASK",developer.id()));var before=jdbc.queryForMap("SELECT * FROM work_items WHERE id=?",UUID.fromString(id));
        mvc.perform(patch(path()+"/"+id).header("Authorization",token(developer)).contentType("application/json").content("{\"title\":\"Must rollback\",\"status\":\"IN_REVIEW\"}"))
            .andExpect(status().isBadRequest());assertThat(jdbc.queryForMap("SELECT * FROM work_items WHERE id=?",UUID.fromString(id))).isEqualTo(before);
    }
    @ParameterizedTest @ValueSource(strings={"OWNER","MANAGER","LEAD"})
    void managementRolesProgressOnlyTheirOwnAssignedTasks(String role) throws Exception {
        var actor=role.equals("OWNER")?owner:role.equals("MANAGER")?manager:lead;
        String id=id(create("TASK",actor.id()));
        mvc.perform(patch(path()+"/"+id).header("Authorization",token(actor)).contentType("application/json").content("{\"status\":\"IN_PROGRESS\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.assigneeId").value(actor.id().toString()));
    }
    @Test void waitingProgressRequestRechecksReassignmentAfterProjectLock() throws Exception {
        String id=id(create("TASK",developer.id()));
        var pool=java.util.concurrent.Executors.newSingleThreadExecutor();
        java.util.concurrent.Future<Integer> result=null;
        try(var connection=dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try(var lock=connection.prepareStatement("SELECT id FROM projects WHERE id=? FOR UPDATE")) {lock.setObject(1,project);lock.executeQuery().close();}
            try(var update=connection.prepareStatement("UPDATE work_items SET assignee_id=? WHERE id=?")) {update.setObject(1,other.id());update.setObject(2,UUID.fromString(id));update.executeUpdate();}
            var started=new java.util.concurrent.CountDownLatch(1);
            result=pool.submit(()->{started.countDown();return mvc.perform(patch(path()+"/"+id).header("Authorization",token(developer)).contentType("application/json").content("{\"status\":\"IN_PROGRESS\"}")).andReturn().getResponse().getStatus();});
            assertThat(started.await(5,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10);boolean waiting=false;
            while(System.nanoTime()<deadline) {
                if(jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND wait_event_type='Lock' AND query ILIKE '%projects%'",Integer.class)>0) {waiting=true;break;}
                Thread.onSpinWait();
            }
            assertThat(waiting).as("Progress must wait on the Project row lock").isTrue();assertThat(result.isDone()).isFalse();connection.commit();
            assertThat(result.get(10,java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(403);
            assertThat(jdbc.queryForObject("SELECT status FROM work_items WHERE id=?",String.class,UUID.fromString(id))).isEqualTo("TODO");
        } finally {
            pool.shutdown();if(!pool.awaitTermination(15,java.util.concurrent.TimeUnit.SECONDS)){pool.shutdownNow();assertThat(pool.awaitTermination(5,java.util.concurrent.TimeUnit.SECONDS)).isTrue();}
        }
    }

    @ParameterizedTest @ValueSource(strings={"OMITTED","SELF","OTHER"})
    void developerCannotCreateOfficialTasksOrSubtasks(String assignment) throws Exception {
        String parent=id(create("TASK",developer.id()));
        long count=jdbc.queryForObject("SELECT count(*) FROM work_items",Long.class);
        String assignee=assignment.equals("OMITTED")?"":",\"assigneeId\":\""+(assignment.equals("SELF")?developer.id():owner.id())+"\"";
        for(String endpoint:List.of(path(),path()+"/"+parent+"/subtasks")) {
            String type=endpoint.equals(path())?"\"type\":\"TASK\",":"";
            mvc.perform(post(endpoint).header("Authorization",token(developer)).contentType("application/json")
                .content("{"+type+"\"title\":\"Rejected official work\""+assignee+"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM work_items",Long.class)).isEqualTo(count);
        mvc.perform(get("/api/v1/projects/"+project+"/permissions/me").header("Authorization",token(developer)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.actions").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("CREATE_TASK"))))
            .andExpect(jsonPath("$.actions").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("ASSIGN_WORK"))))
            .andExpect(jsonPath("$.actions").value(org.hamcrest.Matchers.hasItems("UPDATE_ASSIGNED_WORK","REPORT_BUG")));
    }
    @ParameterizedTest @ValueSource(strings={"OWNER","MANAGER","LEAD"})
    void plannersCreateAndAssignTasksAndSubtasksWhileDeveloperCannotReassign(String role) throws Exception {
        var actor=role.equals("OWNER")?owner:role.equals("MANAGER")?manager:lead;
        String json=mvc.perform(post(path()).header("Authorization",token(actor)).contentType("application/json")
            .content("{\"type\":\"TASK\",\"title\":\"Delegated work\",\"assigneeId\":\""+developer.id()+"\"}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.assigneeId").value(developer.id().toString())).andReturn().getResponse().getContentAsString();
        String id=id(json);
        mvc.perform(post(path()+"/"+id+"/subtasks").header("Authorization",token(actor)).contentType("application/json")
            .content("{\"title\":\"Delegated child\",\"assigneeId\":\""+developer.id()+"\"}"))
            .andExpect(status().isCreated());
        var before=jdbc.queryForMap("SELECT * FROM work_items WHERE id=?",UUID.fromString(id));
        mvc.perform(patch(path()+"/"+id+"/assignee").header("Authorization",token(developer)).contentType("application/json")
            .content("{\"assigneeId\":\""+other.id()+"\"}")).andExpect(status().isForbidden());
        assertThat(jdbc.queryForMap("SELECT * FROM work_items WHERE id=?",UUID.fromString(id))).isEqualTo(before);
        mvc.perform(patch(path()+"/"+id).header("Authorization",token(developer)).contentType("application/json")
            .content("{\"status\":\"IN_PROGRESS\"}")).andExpect(status().isOk());
    }

    @Test void legacyDeveloperCreatorCannotEditAnotherAssigneesTask() throws Exception {
        String id=id(create("TASK",other.id()));
        jdbc.update("UPDATE work_items SET creator_id=? WHERE id=?",developer.id(),UUID.fromString(id));
        var before=jdbc.queryForMap("SELECT * FROM work_items WHERE id=?",UUID.fromString(id));
        mvc.perform(patch(path()+"/"+id).header("Authorization",token(developer)).contentType("application/json")
            .content("{\"title\":\"Unauthorized legacy edit\"}")).andExpect(status().isForbidden());
        assertThat(jdbc.queryForMap("SELECT * FROM work_items WHERE id=?",UUID.fromString(id))).isEqualTo(before);
        mvc.perform(patch(path()+"/"+id).header("Authorization",token(other)).contentType("application/json")
            .content("{\"title\":\"Authorized assignee edit\"}")).andExpect(status().isOk());
    }

}
