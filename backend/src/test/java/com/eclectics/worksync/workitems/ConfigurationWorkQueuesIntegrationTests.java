package com.eclectics.worksync.workitems;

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
class ConfigurationWorkQueuesIntegrationTests {
    @Autowired com.eclectics.worksync.workitems.service.WorkItemService work;
    @Autowired com.eclectics.worksync.projects.service.ProjectAccessService access;
    @Autowired com.eclectics.worksync.projects.service.ProjectArchiveService archives;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserService users;
    @Autowired ProjectService creation;
    @Autowired ProjectTeamService teams;
    @Autowired ProjectConfigurationService configuration;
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
    @AfterEach void cleanup(){tx().executeWithoutResult(t->{for(String table:List.of("work_item_history","bug_verifications","bug_details","work_item_links","work_items","organization_permissions","project_members","projects","refresh_tokens","password_reset_tokens","users"))jdbc.update("DELETE FROM "+table);});}
    UserResponse fixture(SystemRole role,AccountStatus status){
        var u=users.createPendingUser(new CreateUserCommand("Test","Person",UUID.randomUUID()+"@example.com","+254712345678","fixture-hash"));
        jdbc.update("UPDATE users SET role=?,status=? WHERE id=?",role.name(),status.name(),u.id());return users.getUserById(u.id());
    }
    UserResponse participant(ProjectRole role){var u=fixture(SystemRole.USER,AccountStatus.ACTIVE);teams.addMember(project,owner.id(),new AddProjectMemberRequest(u.id(),role,role==ProjectRole.MEMBER?ProjectResponsibility.DEVELOPER:null));return u;}
    String token(UserResponse u){return "Bearer "+jwt.generateToken(u.id().toString(),u.email(),"ADMIN","ACTIVE",Set.of("PROJECT_CREATE"));}
    String path(){return "/api/v1/projects/"+project+"/configuration";}
    String body(UUID target){return "{\"newOwnerUserId\":\""+target+"\"}";}
    UUID currentOwner(){return jdbc.queryForObject("SELECT owner_user_id FROM projects WHERE id=?",UUID.class,project);}


    String workPath(){return "/api/v1/projects/"+project+"/work-items";}
    org.springframework.test.web.servlet.ResultActions create(UserResponse actor,String type) throws Exception {
        return mvc.perform(post(workPath()).header("Authorization",token(actor)).contentType("application/json")
            .content("{\"type\":\""+type+"\",\"title\":\"Real work\"}"));
    }
    void types(String... values){var req=new UpdateProjectConfigurationRequest();req.setEnabledWorkTypes(tools.jackson.databind.json.JsonMapper.builder().build().readTree(new java.io.StringReader("["+java.util.Arrays.stream(values).map(v->"\""+v+"\"").collect(java.util.stream.Collectors.joining(","))+"]")));configuration.update(project,owner.id(),req);}
    @ParameterizedTest @ValueSource(strings={"EPIC","STORY","TASK"})
    void enabledOrdinaryTypesCreateAndDisabledTypesConflict(String type) throws Exception {
        types(type);create(owner,type).andExpect(status().isCreated());
        types();create(owner,type).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_WORK_TYPE_DISABLED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM work_items WHERE project_id=?",Long.class,project)).isEqualTo(1);
    }
    @Test void genericBugCreationIsRejectedAndSpecializedReportingIsGuarded() throws Exception {
        create(owner,"BUG").andExpect(status().isBadRequest());
        String payload="{\"title\":\"Evidence bug\",\"severity\":\"LOW\",\"affectedArea\":\"UI\",\"reproductionSteps\":\"Steps\",\"expectedResult\":\"Expected\",\"actualResult\":\"Actual\"}";
        mvc.perform(post("/api/v1/projects/"+project+"/bugs").header("Authorization",token(owner)).contentType("application/json").content(payload)).andExpect(status().isCreated());
        types();mvc.perform(post("/api/v1/projects/"+project+"/bugs").header("Authorization",token(owner)).contentType("application/json").content(payload)).andExpect(status().isConflict());
    }
    @Test void disabledTypeDoesNotPreventAuthorizedCompletion() throws Exception {
        String json=create(owner,"TASK").andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id=tools.jackson.databind.json.JsonMapper.builder().build().readTree(new java.io.StringReader(json)).get("id").asString();
        types();mvc.perform(patch(workPath()+"/"+id).header("Authorization",token(owner)).contentType("application/json").content("{\"status\":\"IN_PROGRESS\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
    }
    @Test void databasePersonalFilteringCountsAllPagesAndSeparatesUsers() throws Exception {
        var dev=participant(ProjectRole.MEMBER);var other=participant(ProjectRole.MEMBER);
        for(int i=0;i<23;i++)create(dev,"TASK").andExpect(status().isCreated());
        for(int i=0;i<4;i++)create(other,"TASK").andExpect(status().isCreated());
        mvc.perform(get(workPath()).param("assignedToMe","true").param("size","10").param("page","1").header("Authorization",token(dev)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(23)).andExpect(jsonPath("$.content.length()").value(10))
            .andExpect(jsonPath("$.content[*].assigneeId").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is(dev.id().toString()))));
        mvc.perform(get("/api/v1/projects/"+project+"/work-summary/me").header("Authorization",token(dev)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.assignedWork").value(23));
        mvc.perform(get(workPath()).param("assignedToMe","true").param("unassigned","true").header("Authorization",token(dev))).andExpect(status().isBadRequest());
        mvc.perform(get(workPath()).param("page","2147483647").param("size","100").header("Authorization",token(dev))).andExpect(status().isBadRequest());
    }
    @Test void enabledTypesNeverGrantQaCreationOrViewerInternalAccess() throws Exception {
        var qa=fixture(SystemRole.USER,AccountStatus.ACTIVE);teams.addMember(project,owner.id(),new AddProjectMemberRequest(qa.id(),ProjectRole.MEMBER,ProjectResponsibility.QA_TESTER));
        var viewer=participant(ProjectRole.VIEWER);types("EPIC","STORY","TASK","BUG");
        create(qa,"TASK").andExpect(status().isForbidden());
        mvc.perform(get(workPath()).param("assignedToMe","true").header("Authorization",token(viewer))).andExpect(status().isForbidden());
    }
    @Test void unpublishedDeliveryNeverQueriesOrExposesInternalTotals() throws Exception {
        create(owner,"TASK").andExpect(status().isCreated());var viewer=participant(ProjectRole.VIEWER);
        mvc.perform(get("/api/v1/projects/"+project+"/delivery-progress").header("Authorization",token(viewer)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.publicationStatus").value("UNPUBLISHED"))
            .andExpect(jsonPath("$.totalDeliverables").isEmpty()).andExpect(jsonPath("$.progressPercentage").isEmpty());
    }
    @Test void archivedProjectBlocksExistingAndNewWrites() throws Exception {
        archives.archive(project,owner.id());create(owner,"TASK").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_ARCHIVED"));
    }
    @Test void guardRequiresWritableReadCommittedTransaction(){
        assertThatThrownBy(()->access.lockForMutation(project,owner.id(),ProjectAction.CREATE_TASK,"TASK")).isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
        assertThatThrownBy(()->{var wrong=tx();wrong.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);wrong.executeWithoutResult(t->access.lockForMutation(project,owner.id(),ProjectAction.CREATE_TASK,"TASK"));}).isInstanceOf(RuntimeException.class);
    }
    @ParameterizedTest @ValueSource(booleans={false,true}) void competingCreationWaitsThenRechecksChangedProject(boolean archive) throws Exception {
        var locked=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try {
            var holder=pool.submit(()->tx().executeWithoutResult(t->{access.lockForMutation(project,owner.id(),ProjectAction.VIEW_INTERNAL_WORK,null);locked.countDown();try{if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("Test latch timeout");}catch(InterruptedException e){throw new RuntimeException(e);}if(archive)archives.archive(project,owner.id());else types();}));
            assertThat(locked.await(10,TimeUnit.SECONDS)).isTrue();
            var creator=pool.submit(()->work.createWorkItem(project,owner.id(),new com.eclectics.worksync.workitems.dto.CreateWorkItemRequest(com.eclectics.worksync.workitems.entity.WorkItemType.TASK,"Racing task",null,null,null,null,null)));
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);boolean blocked=false;
            while(System.nanoTime()<deadline){if(jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND wait_event_type='Lock' AND pid<>pg_backend_pid()",Integer.class)>0){blocked=true;break;}Thread.onSpinWait();}
            assertThat(blocked).isTrue();assertThat(creator.isDone()).isFalse();release.countDown();holder.get(10,TimeUnit.SECONDS);
            assertThatThrownBy(()->creator.get(10,TimeUnit.SECONDS)).hasCauseInstanceOf(archive?ProjectArchivedException.class:ProjectFeatureDisabledException.class);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM work_items WHERE project_id=?",Long.class,project)).isZero();
        }finally{release.countDown();pool.shutdownNow();}
    }
    @Test void personalBugQueriesUseActualFixerReporterAndDesignatedVerifier() throws Exception {
        var dev=participant(ProjectRole.MEMBER);var qa=fixture(SystemRole.USER,AccountStatus.ACTIVE);
        teams.addMember(project,owner.id(),new AddProjectMemberRequest(qa.id(),ProjectRole.MEMBER,ProjectResponsibility.QA_TESTER));
        String bugs="/api/v1/projects/"+project+"/bugs";
        for(int n=0;n<3;n++){
            String reported=mvc.perform(post(bugs).header("Authorization",token(owner)).contentType("application/json").content("{\"title\":\"Queue bug\",\"severity\":\"LOW\",\"affectedArea\":\"UI\",\"reproductionSteps\":\"Steps\",\"expectedResult\":\"Expected\",\"actualResult\":\"Actual\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            String id=tools.jackson.databind.json.JsonMapper.builder().build().readTree(new java.io.StringReader(reported)).get("id").asString();
            mvc.perform(post(bugs+"/"+id+"/triage").header("Authorization",token(owner)).contentType("application/json").content("{\"outcome\":\"ACCEPTED\"}")).andExpect(status().isOk());
            mvc.perform(patch(bugs+"/"+id+"/assignee").header("Authorization",token(owner)).contentType("application/json").content("{\"assigneeId\":\""+dev.id()+"\"}")).andExpect(status().isOk());
            mvc.perform(patch(bugs+"/"+id+"/verifier").header("Authorization",token(owner)).contentType("application/json").content("{\"verifierId\":\""+qa.id()+"\"}")).andExpect(status().isOk());
            mvc.perform(post(bugs+"/"+id+"/start").header("Authorization",token(dev))).andExpect(status().isOk());
            mvc.perform(post(bugs+"/"+id+"/submit-fix").header("Authorization",token(dev)).contentType("application/json").content("{\"fixSummary\":\"Synthetic fix\"}")).andExpect(status().isOk());
        }
        mvc.perform(get(bugs).param("verificationAssignedToMe","true").param("size","1").param("page","1").header("Authorization",token(qa)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3)).andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].verifierId").value(qa.id().toString()));
        mvc.perform(get(bugs).param("verificationAssignedToMe","true").header("Authorization",token(dev))).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(bugs).param("reportedByMe","true").header("Authorization",token(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3));
        mvc.perform(get(bugs).param("assignedToMe","true").header("Authorization",token(dev))).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3));
        mvc.perform(get("/api/v1/projects/"+project+"/work-summary/me").header("Authorization",token(qa))).andExpect(status().isOk()).andExpect(jsonPath("$.fixesToVerify").value(3));
    }

}
