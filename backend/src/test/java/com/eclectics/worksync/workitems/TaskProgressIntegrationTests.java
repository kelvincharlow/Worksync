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
class TaskProgressIntegrationTests {
    @Autowired MockMvc mvc; @Autowired JdbcTemplate jdbc; @Autowired UserService users;
    @Autowired ProjectService projects; @Autowired ProjectTeamService team; @Autowired JwtService jwt;
    @Autowired PlatformTransactionManager transactions; @MockitoBean JavaMailSender mail;
    UserResponse owner,admin; UUID project; Map<String,UserResponse> actors;
    @BeforeEach void setup(){
        cleanup();owner=user();admin=user();jdbc.update("UPDATE users SET role='ADMIN' WHERE id=?",admin.id());
        users.updatePermissions(admin.id(),owner.id(),new UpdatePermissionsRequest(List.of(OrganizationPermission.PROJECT_CREATE)));
        project=projects.createProject(owner.id(),new CreateProjectRequest("Task progress",null,null,null,null,null,null,null)).id();
        actors=new HashMap<>();actors.put("OWNER",owner);
        for(var spec:List.of("MANAGER","TECHNICAL_LEAD","DEVELOPER","QA_TESTER","VIEWER")){
            var u=user();var role=spec.equals("MANAGER")?ProjectRole.MANAGER:spec.equals("VIEWER")?ProjectRole.VIEWER:ProjectRole.MEMBER;
            team.addMember(project,owner.id(),new AddProjectMemberRequest(u.id(),role,role==ProjectRole.MEMBER?ProjectResponsibility.valueOf(spec):null));actors.put(spec,u);
        }
    }
    @AfterEach void cleanup(){new TransactionTemplate(transactions).executeWithoutResult(t->{for(String table:List.of("work_item_history","bug_verifications","bug_details","work_item_links","work_items","organization_permissions","project_members","projects","refresh_tokens","password_reset_tokens","users"))jdbc.update("DELETE FROM "+table);});}
    UserResponse user(){var u=users.createPendingUser(new CreateUserCommand("Progress","Fixture",UUID.randomUUID()+"@example.invalid","+254712345678","fixture-hash"));jdbc.update("UPDATE users SET status='ACTIVE' WHERE id=?",u.id());return users.getUserById(u.id());}
    String token(UserResponse u){return "Bearer "+jwt.generateToken(u.id().toString(),u.email(),u.id().equals(admin.id())?"ADMIN":"USER","ACTIVE",Set.of());}
    String path(){return "/api/v1/projects/"+project+"/task-progress";}
    UUID item(UUID projectId,String type,String status,UUID parent,UUID creator,UUID assignee){var id=UUID.randomUUID();jdbc.update("INSERT INTO work_items(id,project_id,type,title,status,priority,creator_id,assignee_id,parent_id,created_at,updated_at) VALUES (?,?,?,'Progress fixture',?,'MEDIUM',?,?,?,now(),now())",id,projectId,type,status,creator,assignee,parent);return id;}
    UUID task(String status){return item(project,"TASK",status,null,owner.id(),owner.id());}
    @ParameterizedTest @ValueSource(strings={"OWNER","MANAGER","TECHNICAL_LEAD","DEVELOPER","QA_TESTER"})
    void currentInternalParticipantsMayRead(String actor) throws Exception {task("DONE");mvc.perform(get(path()).header("Authorization",token(actors.get(actor)))).andExpect(status().isOk()).andExpect(jsonPath("$.totalTasks").value(1)).andExpect(jsonPath("$.doneTasks").value(1));}
    @Test void emptyReturnsZeroWithoutInventingCompletion() throws Exception {mvc.perform(get(path()).header("Authorization",token(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.totalTasks").value(0)).andExpect(jsonPath("$.doneTasks").value(0));}
    @Test void excludesStructuresBugsAndSubtasksButIncludesStoryTasksAllCreatorsAndUnassigned() throws Exception {
        var root=task("DONE");var epic=item(project,"EPIC","DONE",null,owner.id(),null);var story=item(project,"STORY","DONE",epic,owner.id(),null);
        item(project,"TASK","IN_REVIEW",story,actors.get("TECHNICAL_LEAD").id(),actors.get("DEVELOPER").id());
        item(project,"TASK","TODO",null,actors.get("MANAGER").id(),null);
        item(project,"TASK","DONE",root,owner.id(),owner.id());item(project,"TASK","TODO",root,owner.id(),null);item(project,"BUG","CLOSED",null,owner.id(),null);
        mvc.perform(get(path()).header("Authorization",token(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.totalTasks").value(3)).andExpect(jsonPath("$.doneTasks").value(1));
    }
    @Test void countIsNotLimitedToFirstPage() throws Exception {for(int i=0;i<105;i++)task(i<21?"DONE":"TODO");mvc.perform(get(path()).header("Authorization",token(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.totalTasks").value(105)).andExpect(jsonPath("$.doneTasks").value(21));}
    @Test void countsCurrentStatusAfterReopen() throws Exception {var id=task("DONE");jdbc.update("UPDATE work_items SET status='IN_PROGRESS' WHERE id=?",id);mvc.perform(get(path()).header("Authorization",token(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.doneTasks").value(0));}
    @Test void anotherProjectsTasksNeverContribute() throws Exception {var other=projects.createProject(owner.id(),new CreateProjectRequest("Other",null,null,null,null,null,null,null)).id();item(other,"TASK","DONE",null,owner.id(),owner.id());task("TODO");mvc.perform(get(path()).header("Authorization",token(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.totalTasks").value(1)).andExpect(jsonPath("$.doneTasks").value(0));}
    @Test void viewerCannotReadInternalCounts() throws Exception {task("DONE");mvc.perform(get(path()).header("Authorization",token(actors.get("VIEWER")))).andExpect(status().isForbidden()).andExpect(jsonPath("$.totalTasks").doesNotExist());}
    @Test void adminAndProjectCreateAloneDoNotGrantMembership() throws Exception {mvc.perform(get(path()).header("Authorization",token(admin))).andExpect(status().isForbidden());var outsider=user();users.updatePermissions(admin.id(),outsider.id(),new UpdatePermissionsRequest(List.of(OrganizationPermission.PROJECT_CREATE)));mvc.perform(get(path()).header("Authorization",token(outsider))).andExpect(status().isForbidden());}
    @Test void currentInactiveStatusOverridesOldJwt() throws Exception {jdbc.update("UPDATE users SET status='BLOCKED' WHERE id=?",owner.id());mvc.perform(get(path()).header("Authorization",token(owner))).andExpect(status().isUnauthorized());}
    @Test void removedMembershipOverridesOldJwt() throws Exception {var actor=actors.get("DEVELOPER");jdbc.update("DELETE FROM project_members WHERE project_id=? AND user_id=?",project,actor.id());mvc.perform(get(path()).header("Authorization",token(actor))).andExpect(status().isForbidden());}
    @Test void archivedIsReadableAndNoDataChanges() throws Exception {task("DONE");jdbc.update("UPDATE projects SET status='ARCHIVED' WHERE id=?",project);var before=jdbc.queryForList("SELECT * FROM work_items ORDER BY id");mvc.perform(get(path()).header("Authorization",token(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.doneTasks").value(1));assertThat(jdbc.queryForList("SELECT * FROM work_items ORDER BY id")).isEqualTo(before);}
    @Test void requiresAuthentication() throws Exception {mvc.perform(get(path())).andExpect(status().isUnauthorized());}
    @Test void canonicalPathAndUnknownProjectUseSafeErrors() throws Exception {mvc.perform(get("/api/v1/projects/1-1-1-1-1/task-progress").header("Authorization",token(owner))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.totalTasks").doesNotExist());mvc.perform(get("/api/v1/projects/"+UUID.randomUUID()+"/task-progress").header("Authorization",token(owner))).andExpect(status().isNotFound());mvc.perform(get(path().replace(project.toString(),project.toString().toUpperCase())).header("Authorization",token(owner))).andExpect(status().isOk());}
}
