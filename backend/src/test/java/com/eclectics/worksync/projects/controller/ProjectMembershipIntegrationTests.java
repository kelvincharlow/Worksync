package com.eclectics.worksync.projects.controller;

import com.eclectics.worksync.auth.service.JwtService;
import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.entity.*;
import com.eclectics.worksync.projects.exception.*;
import com.eclectics.worksync.projects.repository.*;
import com.eclectics.worksync.projects.service.*;
import com.eclectics.worksync.users.dto.*;
import com.eclectics.worksync.users.entity.*;
import com.eclectics.worksync.users.service.*;
import com.eclectics.worksync.workitems.dto.CreateWorkItemRequest;
import com.eclectics.worksync.workitems.entity.WorkItemType;
import com.eclectics.worksync.workitems.service.WorkItemService;
import jakarta.persistence.EntityManager;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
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
class ProjectMembershipIntegrationTests {
 @Autowired MockMvc mvc;@Autowired JdbcTemplate jdbc;@Autowired UserService users;@Autowired UserDirectoryService directory;
 @Autowired ProjectService creation;@Autowired ProjectTeamService teams;@Autowired ProjectMembershipService lifecycle;
 @Autowired ProjectAccessService access;@Autowired ProjectRepository projects;@Autowired ProjectMemberRepository members;
 @Autowired WorkItemService work;@Autowired EntityManager entities;@Autowired PlatformTransactionManager manager;@Autowired JwtService jwt;
 @MockitoBean JavaMailSender sender;
 UserResponse owner,target;UUID project;
 TransactionTemplate tx(){var tx=new TransactionTemplate(manager);tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);return tx;}
 @BeforeEach void setup(){cleanup();owner=fixture(SystemRole.USER);var admin=fixture(SystemRole.ADMIN);users.updatePermissions(admin.id(),owner.id(),new UpdatePermissionsRequest(List.of(OrganizationPermission.PROJECT_CREATE)));project=creation.createProject(owner.id(),new CreateProjectRequest("Membership",null,null,null,null,null,null,null)).id();target=fixture(SystemRole.USER);teams.addMember(project,owner.id(),new AddProjectMemberRequest(target.id(),ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER));}
 @AfterEach void cleanup(){jdbc.execute("DROP TRIGGER IF EXISTS membership_failure ON project_members");jdbc.execute("DROP FUNCTION IF EXISTS membership_failure()");tx().executeWithoutResult(t->{for(String table:List.of("project_milestones","work_item_history","bug_verifications","bug_details","work_item_links","work_items","organization_permissions","project_members","projects","refresh_tokens","password_reset_tokens","users"))jdbc.update("DELETE FROM "+table);});}
 UserResponse fixture(SystemRole role){var u=users.createPendingUser(new CreateUserCommand("Fixture","Member",UUID.randomUUID()+"@example.invalid","+254712345678","fixture-hash"));jdbc.update("UPDATE users SET status='ACTIVE',role=? WHERE id=?",role.name(),u.id());return users.getUserById(u.id());}
 String token(UserResponse actor){return "Bearer "+jwt.generateToken(actor.id().toString(),actor.email(),actor.role().name(),"ACTIVE",Set.of("PROJECT_CREATE"));}
 String path(){return path(project,target.id());}String path(UUID project,UUID user){return "/api/v1/projects/"+project+"/members/"+user;}
 String role(){return jdbc.queryForObject("SELECT role FROM project_members WHERE project_id=? AND user_id=?",String.class,project,target.id());}
 UserResponse manager(){var m=fixture(SystemRole.USER);teams.addMember(project,owner.id(),new AddProjectMemberRequest(m.id(),ProjectRole.MANAGER,null));return m;}
 @Test void ownerReplacesRoleAndRetainsPersonalSettings()throws Exception{
  jdbc.update("INSERT INTO project_workspace_preferences(project_id,user_id) VALUES (?,?)",project,target.id());
  mvc.perform(patch(path()).header("Authorization",token(owner)).contentType("application/json").content("{\"role\":\"MEMBER\",\"responsibility\":\"QA_TESTER\"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("MEMBER")).andExpect(jsonPath("$.responsibility").value("QA_TESTER")).andExpect(jsonPath("$.isOwner").value(false));
  assertThat(jdbc.queryForObject("SELECT count(*) FROM project_workspace_preferences",Integer.class)).isEqualTo(1);
  mvc.perform(get("/api/v1/projects/"+project+"/permissions/me").header("Authorization",token(target))).andExpect(status().isOk()).andExpect(jsonPath("$.responsibility").value("QA_TESTER"))
   .andExpect(jsonPath("$.actions").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("UPDATE_ASSIGNED_WORK"))));
 }
 @Test void additionalManagerCanEditAndRemoveOrdinaryMembers()throws Exception{
  var actor=manager();mvc.perform(patch(path()).header("Authorization",token(actor)).contentType("application/json").content("{\"role\":\"VIEWER\",\"responsibility\":null}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("VIEWER"));
  mvc.perform(delete(path()).header("Authorization",token(actor))).andExpect(status().isNoContent());
  mvc.perform(get("/api/v1/projects/"+project).header("Authorization",token(target))).andExpect(status().isNotFound());
 }
 @Test void onlyOwnerCanAppointDemoteOrRemoveManagers()throws Exception{
  var actor=manager();String body="{\"role\":\"MANAGER\"}";
  mvc.perform(patch(path()).header("Authorization",token(actor)).contentType("application/json").content(body)).andExpect(status().isForbidden());
  mvc.perform(patch(path()).header("Authorization",token(owner)).contentType("application/json").content(body)).andExpect(status().isOk());
  mvc.perform(patch(path()).header("Authorization",token(actor)).contentType("application/json").content("{\"role\":\"VIEWER\"}")).andExpect(status().isForbidden());
  mvc.perform(delete(path()).header("Authorization",token(actor))).andExpect(status().isForbidden());
  mvc.perform(patch(path()).header("Authorization",token(owner)).contentType("application/json").content("{\"role\":\"VIEWER\"}")).andExpect(status().isOk());
  mvc.perform(patch(path()).header("Authorization",token(owner)).contentType("application/json").content(body)).andExpect(status().isOk());
  mvc.perform(delete(path()).header("Authorization",token(owner))).andExpect(status().isNoContent());
 }
 @Test void ownerCannotBeRemovedOrDemoted()throws Exception{
  mvc.perform(delete(path(project,owner.id())).header("Authorization",token(owner))).andExpect(status().isConflict());
  mvc.perform(patch(path(project,owner.id())).header("Authorization",token(owner)).contentType("application/json").content("{\"role\":\"VIEWER\"}")).andExpect(status().isConflict());
  assertThat(jdbc.queryForObject("SELECT owner_user_id FROM projects WHERE id=?",UUID.class,project)).isEqualTo(owner.id());
 }
 @ParameterizedTest @EnumSource(ProjectResponsibility.class)
 void ordinaryMembersCannotAdministerMembership(ProjectResponsibility responsibility)throws Exception{
  var actor=fixture(SystemRole.USER);teams.addMember(project,owner.id(),new AddProjectMemberRequest(actor.id(),ProjectRole.MEMBER,responsibility));
  mvc.perform(patch(path()).header("Authorization",token(actor)).contentType("application/json").content("{\"role\":\"VIEWER\"}")).andExpect(status().isForbidden());
  mvc.perform(delete(path()).header("Authorization",token(actor))).andExpect(status().isForbidden());assertThat(role()).isEqualTo("MEMBER");
 }
 @Test void viewerAndAdminOutsiderCannotBypassAuthorization()throws Exception{
  var viewer=fixture(SystemRole.USER);teams.addMember(project,owner.id(),new AddProjectMemberRequest(viewer.id(),ProjectRole.VIEWER,null));
  mvc.perform(delete(path()).header("Authorization",token(viewer))).andExpect(status().isForbidden());
  mvc.perform(delete(path()).header("Authorization",token(fixture(SystemRole.ADMIN)))).andExpect(status().isNotFound());
  var outside=fixture(SystemRole.USER);var admin=fixture(SystemRole.ADMIN);users.updatePermissions(admin.id(),outside.id(),new UpdatePermissionsRequest(List.of(OrganizationPermission.PROJECT_CREATE)));
  mvc.perform(delete(path()).header("Authorization",token(outside))).andExpect(status().isNotFound());
 }
 @Test void ownerNeedsNoOrganizationGrantAndExplicitAdminMembershipWorks()throws Exception{
  var admin=fixture(SystemRole.ADMIN);teams.addMember(project,owner.id(),new AddProjectMemberRequest(admin.id(),ProjectRole.MANAGER,null));
  jdbc.update("DELETE FROM organization_permissions WHERE user_id=?",owner.id());
  mvc.perform(patch(path()).header("Authorization",token(admin)).contentType("application/json").content("{\"role\":\"VIEWER\"}")).andExpect(status().isOk());
  mvc.perform(delete(path()).header("Authorization",token(owner))).andExpect(status().isNoContent());
 }
 @Test void crossProjectAndMissingIdsAreNotDisclosed()throws Exception{
  var other=creation.createProject(owner.id(),new CreateProjectRequest("Other",null,null,null,null,null,null,null)).id();var actor=fixture(SystemRole.USER);teams.addMember(other,owner.id(),new AddProjectMemberRequest(actor.id(),ProjectRole.MANAGER,null));
  mvc.perform(delete(path(project,actor.id())).header("Authorization",token(owner))).andExpect(status().isNotFound());
  mvc.perform(delete(path(UUID.randomUUID(),target.id())).header("Authorization",token(owner))).andExpect(status().isNotFound());assertThat(role()).isEqualTo("MEMBER");
 }
 @ParameterizedTest @EnumSource(value=AccountStatus.class,names={"PENDING_APPROVAL","BLOCKED","REJECTED"})
 void inactiveActorCannotMutate(AccountStatus state)throws Exception{
  String bearer=token(owner);jdbc.update("UPDATE users SET status=? WHERE id=?",state.name(),owner.id());
  mvc.perform(delete(path()).header("Authorization",bearer)).andExpect(status().is4xxClientError());assertThat(role()).isEqualTo("MEMBER");
 }
 @Test void inactiveTargetCannotChangeRoleButCanBeRemoved()throws Exception{
  jdbc.update("UPDATE users SET status='BLOCKED' WHERE id=?",target.id());
  mvc.perform(patch(path()).header("Authorization",token(owner)).contentType("application/json").content("{\"role\":\"VIEWER\"}")).andExpect(status().isConflict());
  mvc.perform(delete(path()).header("Authorization",token(owner))).andExpect(status().isNoContent());
 }
 @Test void archivedProjectRejectsBothMutations()throws Exception{
  jdbc.update("UPDATE projects SET status='ARCHIVED' WHERE id=?",project);
  mvc.perform(patch(path()).header("Authorization",token(owner)).contentType("application/json").content("{\"role\":\"VIEWER\"}")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_ARCHIVED"));
  mvc.perform(delete(path()).header("Authorization",token(owner))).andExpect(status().isConflict());assertThat(role()).isEqualTo("MEMBER");
 }
 @ParameterizedTest @ValueSource(strings={"{}","null","[]","{\"role\":null}","{\"role\":1}","{\"role\":true}","{\"role\":[]}","{\"role\":{}}","{\"role\":\"ADMIN\"}","{\"role\":\"MEMBER\"}","{\"role\":\"MEMBER\",\"responsibility\":null}","{\"role\":\"MEMBER\",\"responsibility\":1}","{\"role\":\"MEMBER\",\"responsibility\":true}","{\"role\":\"MEMBER\",\"responsibility\":[]}","{\"role\":\"VIEWER\",\"responsibility\":\"DEVELOPER\"}","{\"role\":\"VIEWER\",\"extra\":true}","{\"role\":\"VIEWER\",\"role\":\"MEMBER\"}","{\"role\":\"MEMBER\",\"responsibility\":\"DEVELOPER\",\"responsibility\":\"QA_TESTER\"}"})
 void invalidBodiesNeverChangeMembership(String body)throws Exception{
  String response=mvc.perform(patch(path()).header("Authorization",token(owner)).contentType("application/json").content(body)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Invalid project request")).andReturn().getResponse().getContentAsString();
  assertThat(response).doesNotContain("Exception","SELECT","fixture-hash");assertThat(role()).isEqualTo("MEMBER");
 }
 @Test void invalidPathsAndDeleteBodiesFailSafely()throws Exception{
  for(String id:List.of("1-1-1-1-1","AAAAAAAAAAAAAAAAAAAAAA==","invalid")){
   mvc.perform(delete(path(project,target.id()).replace(project.toString(),id)).header("Authorization",token(owner))).andExpect(status().isBadRequest());
   mvc.perform(delete(path(project,target.id()).replace(target.id().toString(),id)).header("Authorization",token(owner))).andExpect(status().isBadRequest());
  }
  mvc.perform(delete(path()).header("Authorization",token(owner)).contentType("application/json").content("{}")).andExpect(status().isBadRequest());
  mvc.perform(patch(path()).header("Authorization",token(owner)).contentType("application/json")).andExpect(status().isBadRequest());
  mvc.perform(delete(path())).andExpect(status().isUnauthorized());
  mvc.perform(patch(path().toUpperCase().replace("/API/V1/PROJECTS/","/api/v1/projects/").replace("/MEMBERS/","/members/")).header("Authorization",token(owner)).contentType("application/json").content("{\"role\":\"VIEWER\"}")).andExpect(status().isOk());
 }
 UUID item(String type,String status,UUID assignee){UUID id=UUID.randomUUID();jdbc.update("INSERT INTO work_items(id,project_id,type,title,status,creator_id,assignee_id) VALUES (?,?,?,'Fixture',?,?,?)",id,project,type,status,owner.id(),assignee);return id;}
 UUID bug(String status,UUID fixer,UUID verifier){var id=item("BUG",status,fixer);jdbc.update("INSERT INTO bug_details(work_item_id,severity,affected_area,reproduction_steps,expected_result,actual_result,fixer_id,verifier_id) VALUES (?,'MEDIUM','Area','Steps','Expected','Actual',?,?)",id,fixer,verifier);return id;}
 @ParameterizedTest @ValueSource(strings={"TODO","IN_PROGRESS","IN_REVIEW"})
 void unfinishedTasksBlockRemovalAndLossOfExecution(String state)throws Exception{
  item("TASK",state,target.id());
  mvc.perform(delete(path()).header("Authorization",token(owner))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_MEMBERSHIP_HAS_UNRESOLVED_WORK"));
  mvc.perform(patch(path()).header("Authorization",token(owner)).contentType("application/json").content("{\"role\":\"MEMBER\",\"responsibility\":\"QA_TESTER\"}")).andExpect(status().isConflict());assertThat(role()).isEqualTo("MEMBER");
 }
 @ParameterizedTest @ValueSource(strings={"ASSIGNED","IN_PROGRESS","READY_FOR_VERIFICATION","REOPENED"})
 void unresolvedFixerAndVerifierReferencesBlockRemoval(String state)throws Exception{
  bug(state,target.id(),owner.id());mvc.perform(delete(path()).header("Authorization",token(owner))).andExpect(status().isConflict());
  jdbc.update("UPDATE bug_details SET fixer_id=?,verifier_id=?",owner.id(),target.id());jdbc.update("UPDATE work_items SET assignee_id=? WHERE type='BUG'",owner.id());
  mvc.perform(delete(path()).header("Authorization",token(owner))).andExpect(status().isConflict());
 }
 @Test void compatibleRoleChangeAndNoOpPreserveAssignmentsAndVerificationRules()throws Exception{
  item("TASK","IN_PROGRESS",target.id());bug("READY_FOR_VERIFICATION",owner.id(),target.id());
  mvc.perform(patch(path()).header("Authorization",token(owner)).contentType("application/json").content("{\"role\":\"MEMBER\",\"responsibility\":\"TECHNICAL_LEAD\"}")).andExpect(status().isOk());
  mvc.perform(patch(path()).header("Authorization",token(owner)).contentType("application/json").content("{\"role\":\"MEMBER\",\"responsibility\":\"TECHNICAL_LEAD\"}")).andExpect(status().isOk());
  assertThat(jdbc.queryForObject("SELECT assignee_id FROM work_items WHERE type='TASK'",UUID.class)).isEqualTo(target.id());
 }
 @Test void legacyAssignedStructuresBlockLossOfManagerLeadEligibility()throws Exception{
  jdbc.update("UPDATE project_members SET responsibility='TECHNICAL_LEAD' WHERE user_id=?",target.id());item("STORY","TODO",target.id());
  mvc.perform(patch(path()).header("Authorization",token(owner)).contentType("application/json").content("{\"role\":\"MEMBER\",\"responsibility\":\"DEVELOPER\"}")).andExpect(status().isConflict());
 }
 @Test void completedWorkHistoryAndUnrelatedMembershipPreferencesArePreserved()throws Exception{
  var done=item("TASK","DONE",target.id());var closed=bug("CLOSED",owner.id(),target.id());
  jdbc.update("UPDATE work_items SET creator_id=? WHERE id=?",target.id(),done);
  jdbc.update("INSERT INTO work_item_history(project_id,work_item_id,actor_id,action) VALUES (?,?,?,'FIXTURE')",project,done,target.id());
  jdbc.update("INSERT INTO bug_verifications(bug_id,verifier_id,result) VALUES (?,?,'PASS')",closed,target.id());
  var other=creation.createProject(owner.id(),new CreateProjectRequest("Other",null,null,null,null,null,null,null)).id();teams.addMember(other,owner.id(),new AddProjectMemberRequest(target.id(),ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER));
  jdbc.update("INSERT INTO project_workspace_preferences(project_id,user_id) VALUES (?,?),(?,?)",project,target.id(),other,target.id());
  mvc.perform(delete(path()).header("Authorization",token(owner))).andExpect(status().isNoContent());
  assertThat(jdbc.queryForObject("SELECT count(*) FROM work_items",Integer.class)).isEqualTo(2);assertThat(jdbc.queryForObject("SELECT count(*) FROM work_item_history",Integer.class)).isEqualTo(1);assertThat(jdbc.queryForObject("SELECT count(*) FROM bug_verifications",Integer.class)).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT project_id FROM project_workspace_preferences",UUID.class)).isEqualTo(other);
 }
 @Test void cachedRoleCannotAuthorizeAfterConcurrentDemotion(){
  var actor=manager();tx().executeWithoutResult(t->{members.findByProjectIdAndUserId(project,actor.id()).orElseThrow();var inner=tx();inner.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);inner.executeWithoutResult(x->jdbc.update("UPDATE project_members SET role='VIEWER' WHERE user_id=?",actor.id()));
   assertThat(access.getMemberAccess(project,actor.id()).role()).isEqualTo(ProjectRole.VIEWER);assertThatThrownBy(()->lifecycle.remove(project,actor.id(),target.id())).isInstanceOf(ProjectAccessDeniedException.class);t.setRollbackOnly();});
 }
 @Test void actualDeferredConstraintFailureRollsBackRoleChange()throws Exception{
  jdbc.execute("CREATE FUNCTION membership_failure() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'fixture failure' USING ERRCODE='23514'; RETURN NEW; END $$");
  jdbc.execute("CREATE CONSTRAINT TRIGGER membership_failure AFTER UPDATE ON project_members DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION membership_failure()");
  mvc.perform(patch(path()).header("Authorization",token(owner)).contentType("application/json").content("{\"role\":\"VIEWER\"}")).andExpect(status().isConflict());assertThat(role()).isEqualTo("MEMBER");
 }
 @Test void deleteCorsKeepsConfiguredOriginAndRejectsOthers()throws Exception{
  mvc.perform(options(path()).header("Origin","http://localhost:5000").header("Access-Control-Request-Method","DELETE").header("Access-Control-Request-Headers","authorization")).andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin","http://localhost:5000"));
  mvc.perform(options(path()).header("Origin","https://not-allowed.invalid").header("Access-Control-Request-Method","DELETE")).andExpect(status().isForbidden());
 }
 @Test void assignmentWinningProjectLockBlocksRemoval()throws Exception{race(false);}
 @Test void removalWinningProjectLockBlocksEvenCachedTargetAssignment()throws Exception{race(true);}
 void race(boolean removalFirst)throws Exception{
  var pool=Executors.newFixedThreadPool(2);var locked=new CountDownLatch(1);var release=new CountDownLatch(1);var pid=new AtomicInteger();
  try{
   var first=pool.submit(()->tx().execute(t->{if(removalFirst)lifecycle.remove(project,owner.id(),target.id());else work.createWorkItem(project,owner.id(),new CreateWorkItemRequest(WorkItemType.TASK,"Racing task",null,null,target.id(),null,null));locked.countDown();try{if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("Timed out");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}return true;}));
   assertThat(locked.await(10,TimeUnit.SECONDS)).isTrue();
   var second=pool.submit(()->tx().execute(t->{members.findByProjectIdAndUserId(project,target.id());pid.set(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));if(removalFirst)work.createWorkItem(project,owner.id(),new CreateWorkItemRequest(WorkItemType.TASK,"Denied assignment",null,null,target.id(),null,null));else lifecycle.remove(project,owner.id(),target.id());return true;}));
   long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);boolean waiting=false;
   while(System.nanoTime()<deadline){if(pid.get()>0 && Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM pg_stat_activity WHERE pid=? AND wait_event_type='Lock')",Boolean.class,pid.get()))){waiting=true;break;}java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));}
   assertThat(waiting).as("Competing writer waits for the shared transaction lock").isTrue();release.countDown();assertThat(first.get(10,TimeUnit.SECONDS)).isTrue();
   try{second.get(10,TimeUnit.SECONDS);fail("Competing incompatible operation succeeded");}catch(ExecutionException failed){assertThat(failed.getCause()).isInstanceOf(removalFirst?ProjectAccessDeniedException.class:ProjectMembershipImpactException.class);}
   assertThat(jdbc.queryForObject("SELECT count(*) FROM work_items",Integer.class)).isEqualTo(removalFirst?0:1);
   assertThat(jdbc.queryForObject("SELECT count(*) FROM project_members WHERE project_id=? AND user_id=?",Integer.class,project,target.id())).isEqualTo(removalFirst?0:1);
  }finally{release.countDown();pool.shutdown();assertThat(pool.awaitTermination(15,TimeUnit.SECONDS)).as("Workers complete before cleanup").isTrue();}
 }
}
