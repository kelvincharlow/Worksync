package com.eclectics.worksync.projects.controller;

import com.eclectics.worksync.projects.authorization.*;
import com.eclectics.worksync.projects.authorization.AuthorizationPolicyStore.Policy;
import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.entity.*;
import com.eclectics.worksync.projects.exception.*;
import com.eclectics.worksync.projects.service.*;
import com.eclectics.worksync.users.dto.*;
import com.eclectics.worksync.users.entity.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Inherits the unchanged P1 HTTP compatibility matrix on real PostgreSQL, plus P2 cases. */
class DynamicAuthorizationIntegrationTests extends ProjectPermissionIntegrationTests {
    @Autowired DynamicAuthorizationService policy;
    @Autowired ProjectAccessService access;
    @Autowired AuthorizationPolicyStore store;
    ProjectPermissionGrant grant(ProjectAction action){return new ProjectPermissionGrant(action,ProjectAuthorization.scope(action),PermissionAuthority.EXERCISE);}
    Set<ProjectPermissionGrant> grants(ProjectAction...actions){var result=new HashSet<ProjectPermissionGrant>();for(var a:actions)result.add(grant(a));return Set.copyOf(result);}
    UserResponse participant(ProjectRole role,ProjectResponsibility responsibility){var u=fixture(SystemRole.USER,AccountStatus.ACTIVE);teams.addMember(project,owner.id(),new AddProjectMemberRequest(u.id(),role,responsibility));return u;}
    Policy bundle(String name,ProjectAction...actions){return policy.bundle(project,owner.id(),null,name,"ENABLED",0,grants(actions),"test policy");}
    @AfterEach void resetPolicy(){jdbc.execute("TRUNCATE authorization_bundle_assignments,authorization_administration_grants,authorization_policy_grants,authorization_policies,authorization_governance_audit RESTART IDENTITY CASCADE");}

    @Test void defaultProfileAndExplicitOverrideHaveCorrectInheritance(){
        var dev=participant(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);var admin=fixture(SystemRole.ADMIN,AccountStatus.ACTIVE);
        var defaults=new HashSet<>(PermissionCatalog.defaults("DEVELOPER"));defaults.add(grant(ProjectAction.TRIAGE_BUG));
        policy.defaultProfile(admin.id(),"DEVELOPER",0,defaults,"organization default");
        assertThatCode(()->access.requireAction(project,dev.id(),ProjectAction.TRIAGE_BUG)).doesNotThrowAnyException();
        policy.profile(project,owner.id(),"DEVELOPER",0,false,PermissionCatalog.defaults("DEVELOPER"),"override",false);
        assertThatThrownBy(()->access.requireAction(project,dev.id(),ProjectAction.TRIAGE_BUG)).isInstanceOf(ProjectAccessDeniedException.class);
        policy.profile(project,owner.id(),"DEVELOPER",1,true,Set.of(),"inherit",false);
        assertThatCode(()->access.requireAction(project,dev.id(),ProjectAction.TRIAGE_BUG)).doesNotThrowAnyException();
    }
    @Test void supplementalExceptionAffectsOnlyAssignedMemberAndHttpActions() throws Exception {
        var a=participant(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);var b=participant(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);
        var bundle=bundle("Triage support",ProjectAction.TRIAGE_BUG);policy.assign(project,owner.id(),a.id(),bundle.id(),true,"support");
        assertThatCode(()->access.requireAction(project,a.id(),ProjectAction.TRIAGE_BUG)).doesNotThrowAnyException();
        assertThatThrownBy(()->access.requireAction(project,b.id(),ProjectAction.TRIAGE_BUG)).isInstanceOf(ProjectAccessDeniedException.class);
        mvc.perform(get(path()).header("Authorization",token(a))).andExpect(status().isOk()).andExpect(jsonPath("$.actions").value(org.hamcrest.Matchers.hasItem("TRIAGE_BUG")));
    }
    @Test void disableRetireReactivateAndAssignmentRules(){
        var a=participant(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);var b=participant(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);
        var p=bundle("Triage",ProjectAction.TRIAGE_BUG);policy.assign(project,owner.id(),a.id(),p.id(),true,"assign");
        p=policy.bundle(project,owner.id(),p.id(),p.key(),"RETIRED",1,p.grants(),"retire");
        assertThatCode(()->access.requireAction(project,a.id(),ProjectAction.TRIAGE_BUG)).doesNotThrowAnyException();
        var id=p.id();assertThatThrownBy(()->policy.assign(project,owner.id(),b.id(),id,true,"retired")).isInstanceOf(PolicyConflictException.class);
        p=policy.bundle(project,owner.id(),p.id(),p.key(),"DISABLED",2,p.grants(),"disable");
        assertThatThrownBy(()->access.requireAction(project,a.id(),ProjectAction.TRIAGE_BUG)).isInstanceOf(ProjectAccessDeniedException.class);
        policy.bundle(project,owner.id(),p.id(),p.key(),"ENABLED",3,p.grants(),"enable");
        assertThatCode(()->access.requireAction(project,a.id(),ProjectAction.TRIAGE_BUG)).doesNotThrowAnyException();
    }
    @Test void exerciseGrantAndManageAreIndependentAndSelfPromotionIsDenied(){
        var manager=participant(ProjectRole.MANAGER,null);var dev=participant(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);
        var p=bundle("Triage",ProjectAction.TRIAGE_BUG);
        assertThatThrownBy(()->policy.assign(project,manager.id(),dev.id(),p.id(),true,"no delegation")).isInstanceOf(ProjectAccessDeniedException.class);
        policy.delegate(project,owner.id(),manager.id(),Set.of(new ProjectPermissionGrant(ProjectAction.TRIAGE_BUG,PermissionScope.PROJECT,PermissionAuthority.GRANT)),"bounded grant");
        policy.assign(project,manager.id(),dev.id(),p.id(),true,"delegated");
        assertThatThrownBy(()->policy.bundle(project,manager.id(),p.id(),p.key(),"DISABLED",1,p.grants(),"not manage")).isInstanceOf(ProjectAccessDeniedException.class);
        assertThatThrownBy(()->policy.assign(project,manager.id(),manager.id(),p.id(),true,"self")).isInstanceOf(ProjectAccessDeniedException.class);
        assertThatThrownBy(()->policy.delegate(project,manager.id(),dev.id(),Set.of(),"recursive")).isInstanceOf(ProjectAccessDeniedException.class);
    }
    @Test void liveCeilingClipsExistingBundleAndBlocksReactivationAboveLimit(){
        var dev=participant(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);var admin=fixture(SystemRole.ADMIN,AccountStatus.ACTIVE);
        var p=bundle("Triage",ProjectAction.TRIAGE_BUG);policy.assign(project,owner.id(),dev.id(),p.id(),true,"assign");
        var limits=new HashSet<>(PermissionCatalog.ceiling());limits.remove(grant(ProjectAction.TRIAGE_BUG));policy.limit(null,admin.id(),0,limits,"emergency restriction");
        assertThatThrownBy(()->access.requireAction(project,dev.id(),ProjectAction.TRIAGE_BUG)).isInstanceOf(ProjectAccessDeniedException.class);
        assertThatThrownBy(()->policy.bundle(project,owner.id(),p.id(),p.key(),"ENABLED",1,p.grants(),"above ceiling")).isInstanceOf(ProjectAccessDeniedException.class);
        policy.assign(project,owner.id(),dev.id(),p.id(),false,"revoke stale grant");
    }
    @Test void viewerProtectedActionsAndUnsupportedScopesCannotBeGranted() throws Exception {
        var viewer=participant(ProjectRole.VIEWER,null);var p=bundle("Triage",ProjectAction.TRIAGE_BUG);
        assertThatThrownBy(()->policy.assign(project,owner.id(),viewer.id(),p.id(),true,"viewer")).isInstanceOf(ProjectAccessDeniedException.class);
        assertThatThrownBy(()->bundle("Archive",ProjectAction.ARCHIVE_PROJECT)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->policy.profile(project,owner.id(),"VIEWER",0,false,grants(ProjectAction.VIEW_INTERNAL_WORK),"unsafe",false)).isInstanceOf(IllegalArgumentException.class);
        mvc.perform(get("/api/v1/projects/"+project+"/permission-authority/me").header("Authorization",token(viewer))).andExpect(status().isForbidden());
    }
    @Test void crossProjectAndInactiveMembershipNeverBorrowAuthority(){
        var dev=participant(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);var p=bundle("Triage",ProjectAction.TRIAGE_BUG);
        var other=creation.createProject(owner.id(),new CreateProjectRequest("Other",null,null,null,null,null,null,null)).id();
        teams.addMember(other,owner.id(),new AddProjectMemberRequest(dev.id(),ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER));
        assertThatThrownBy(()->policy.assign(other,owner.id(),dev.id(),p.id(),true,"cross project")).isInstanceOf(ProjectNotFoundException.class);
        policy.assign(project,owner.id(),dev.id(),p.id(),true,"assign");jdbc.update("UPDATE users SET status='BLOCKED' WHERE id=?",dev.id());
        assertThatThrownBy(()->access.requireAction(project,dev.id(),ProjectAction.TRIAGE_BUG)).isInstanceOf(ProjectAccessDeniedException.class);
    }
    @Test void strictHttpValidationAndCurrentDatabaseAdminCheck() throws Exception {
        String root="/api/v1/projects/"+project+"/permission-profiles/DEVELOPER";
        for(String body:List.of("{}","{\"expectedRevision\":\"0\",\"grants\":[],\"reason\":\"x\"}","{\"expectedRevision\":0,\"grants\":null,\"reason\":\"x\"}","{\"expectedRevision\":0,\"grants\":[],\"reason\":\"x\",\"reason\":\"y\"}","{\"expectedRevision\":0,\"grants\":[],\"reason\":\"x\",\"unknown\":true}"))
            mvc.perform(put(root).header("Authorization",token(owner)).contentType("application/json").content(body)).andExpect(status().isBadRequest()).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Exception"))));
        mvc.perform(get("/api/v1/admin/authorization/default-profiles").header("Authorization",token(owner))).andExpect(status().isForbidden());
        assertThat(store.list(project,"PROFILE")).isEmpty();
    }
    @Test void archiveRejectsPolicyMutationButOwnerCanReadAudit(){
        jdbc.update("UPDATE projects SET status='ARCHIVED' WHERE id=?",project);
        assertThatThrownBy(()->bundle("Triage",ProjectAction.TRIAGE_BUG)).isInstanceOf(ProjectArchivedException.class);
        assertThat(policy.audit(project,owner.id(),0,20)).isEmpty();
    }
    @Test void auditIsAtomicAppendOnlyRedactedAndOwnerOrAdminOnly(){
        var p=bundle("Triage",ProjectAction.TRIAGE_BUG);var dev=participant(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);
        assertThat(policy.audit(project,owner.id(),0,20)).hasSize(1);
        assertThatThrownBy(()->policy.audit(project,dev.id(),0,20)).isInstanceOf(ProjectAccessDeniedException.class);
        assertThatThrownBy(()->jdbc.update("DELETE FROM authorization_governance_audit")).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(()->policy.bundle(project,owner.id(),p.id(),p.key(),"DISABLED",99,p.grants(),"stale")).isInstanceOf(PolicyRevisionException.class);
        assertThat(policy.audit(project,owner.id(),0,20)).hasSize(1);
    }
    @Test void concurrentDefinitionWritesHaveOneWinnerAndOneAudit() throws Exception {
        var pool=Executors.newFixedThreadPool(2);var start=new CyclicBarrier(2);
        Callable<String> worker=()->{start.await(5,TimeUnit.SECONDS);try{policy.profile(project,owner.id(),"DEVELOPER",0,false,PermissionCatalog.defaults("DEVELOPER"),"concurrent",false);return "ok";}catch(PolicyRevisionException conflict){return "stale";}};
        try{var a=pool.submit(worker);var b=pool.submit(worker);assertThat(List.of(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS))).containsExactlyInAnyOrder("ok","stale");}
        finally{pool.shutdown();assertThat(pool.awaitTermination(20,TimeUnit.SECONDS)).isTrue();}
        assertThat(policy.audit(project,owner.id(),0,20)).hasSize(1);
    }
    @Test void operationalImpactPreviewAndRollbackPreserveAssignedWork(){
        var dev=participant(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);
        jdbc.update("INSERT INTO work_items(project_id,type,title,status,creator_id,assignee_id) VALUES(?,'TASK','Assigned','IN_PROGRESS',?,?)",project,owner.id(),dev.id());
        var next=new HashSet<>(PermissionCatalog.defaults("DEVELOPER"));next.remove(grant(ProjectAction.UPDATE_ASSIGNED_WORK));
        var preview=(Map<?,?>)policy.profile(project,owner.id(),"DEVELOPER",0,false,next,"preview",true);
        assertThat(preview.get("blockedMemberIds")).isEqualTo(List.of(dev.id()));
        assertThatThrownBy(()->policy.profile(project,owner.id(),"DEVELOPER",0,false,next,"reduce",false)).isInstanceOf(ProjectMembershipImpactException.class);
        assertThat(store.find(project,"PROFILE","DEVELOPER")).isEmpty();
        assertThatCode(()->access.requireAction(project,dev.id(),ProjectAction.UPDATE_ASSIGNED_WORK)).doesNotThrowAnyException();
    }
    @Test void delegatedManagerCannotExpandOwnSharedProfileOrBundle(){
        var manager=participant(ProjectRole.MANAGER,null);var defaults=new HashSet<>(PermissionCatalog.defaults("MANAGER"));defaults.remove(grant(ProjectAction.TRIAGE_BUG));
        policy.profile(project,owner.id(),"MANAGER",0,false,defaults,"remove",false);
        policy.delegate(project,owner.id(),manager.id(),Set.of(new ProjectPermissionGrant(ProjectAction.TRIAGE_BUG,PermissionScope.PROJECT,PermissionAuthority.MANAGE_REVOKE)),"bounded");
        var bundle=bundle("Triage",ProjectAction.TRIAGE_BUG);
        policy.assign(project,owner.id(),manager.id(),bundle.id(),true,"owner assigns");
        policy.bundle(project,owner.id(),bundle.id(),bundle.key(),"DISABLED",1,bundle.grants(),"owner disables");
        assertThatThrownBy(()->policy.bundle(project,manager.id(),bundle.id(),bundle.key(),"ENABLED",2,bundle.grants(),"indirect self expansion")).isInstanceOf(ProjectAccessDeniedException.class);
    }
    @Test void databaseConstraintRejectsProfileAsBundleAndForeignProjectBundle(){
        var dev=participant(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);
        var profile=(Policy)policy.profile(project,owner.id(),"DEVELOPER",0,false,PermissionCatalog.defaults("DEVELOPER"),"profile",false);
        assertThatThrownBy(()->jdbc.update("INSERT INTO authorization_bundle_assignments(project_id,user_id,bundle_id) VALUES(?,?,?)",project,dev.id(),profile.id())).isInstanceOf(org.springframework.dao.DataAccessException.class);
    }
    @Test void assignedOnlyProfileCannotEditAnotherPersonsTask() throws Exception {
        var manager=participant(ProjectRole.MANAGER,null);var dev=participant(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);
        UUID task=UUID.randomUUID();jdbc.update("INSERT INTO work_items(id,project_id,type,title,status,creator_id,assignee_id) VALUES(?,?,'TASK','Original','TODO',?,?)",task,project,owner.id(),dev.id());
        var next=new HashSet<>(PermissionCatalog.defaults("MANAGER"));next.remove(new ProjectPermissionGrant(ProjectAction.UPDATE_ASSIGNED_WORK,PermissionScope.PROJECT,PermissionAuthority.EXERCISE));
        policy.profile(project,owner.id(),"MANAGER",0,false,next,"assigned only",false);
        mvc.perform(patch("/api/v1/projects/"+project+"/work-items/"+task).header("Authorization",token(manager)).contentType("application/json").content("{\"title\":\"Forbidden\"}"))
            .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT title FROM work_items WHERE id=?",String.class,task)).isEqualTo("Original");
    }
    @Test void assignedOnlyMembersCannotCreateOrDeleteLinksOutsideTheirAssignments() throws Exception {
        var dev=participant(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);
        var qa=participant(ProjectRole.MEMBER,ProjectResponsibility.QA_TESTER);
        UUID devSource=UUID.randomUUID(),devTarget=UUID.randomUUID(),qaTarget=UUID.randomUUID();
        for(var item:List.of(new Object[]{devSource,"Developer source",dev.id()},
                             new Object[]{devTarget,"Developer target",dev.id()},
                             new Object[]{qaTarget,"QA target",qa.id()}))
            jdbc.update("INSERT INTO work_items(id,project_id,type,title,status,creator_id,assignee_id) VALUES(?,?,'TASK',?,'TODO',?,?)",
                    item[0],project,item[1],owner.id(),item[2]);

        String links="/api/v1/projects/"+project+"/work-items/"+devSource+"/links";
        mvc.perform(post(links).header("Authorization",token(dev)).contentType("application/json")
                .content("{\"targetId\":\""+qaTarget+"\",\"linkType\":\"RELATES_TO\"}"))
            .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM work_item_links",Integer.class)).isZero();

        mvc.perform(post(links).header("Authorization",token(dev)).contentType("application/json")
                .content("{\"targetId\":\""+devTarget+"\",\"linkType\":\"RELATES_TO\"}"))
            .andExpect(status().isCreated());

        jdbc.update("INSERT INTO work_item_links(project_id,source_id,target_id,link_type) VALUES(?,?,?,'RELATES_TO')",
                project,devSource,qaTarget);
        UUID linkId=jdbc.queryForObject("SELECT id FROM work_item_links WHERE source_id=? AND target_id=?",
                UUID.class,devSource,qaTarget);
        mvc.perform(delete(links+"/"+linkId).header("Authorization",token(dev)))
            .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM work_item_links WHERE id=?",Integer.class,linkId)).isEqualTo(1);
    }
    @Test void reducingManagerToAssignedScopeCannotMutateOtherMembersLinks() throws Exception {
        var manager=participant(ProjectRole.MANAGER,null);
        var dev=participant(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);
        UUID managersTask=UUID.randomUUID(),devsTask=UUID.randomUUID();
        jdbc.update("INSERT INTO work_items(id,project_id,type,title,status,creator_id,assignee_id) VALUES(?,?,'TASK','Manager task','TODO',?,?)",
                managersTask,project,owner.id(),manager.id());
        jdbc.update("INSERT INTO work_items(id,project_id,type,title,status,creator_id,assignee_id) VALUES(?,?,'TASK','Developer task','TODO',?,?)",
                devsTask,project,owner.id(),dev.id());
        var narrowed=new HashSet<>(PermissionCatalog.defaults("MANAGER"));
        narrowed.remove(new ProjectPermissionGrant(ProjectAction.UPDATE_ASSIGNED_WORK,PermissionScope.PROJECT,PermissionAuthority.EXERCISE));
        policy.profile(project,owner.id(),"MANAGER",0,false,narrowed,"reduce to assigned scope",false);
        String links="/api/v1/projects/"+project+"/work-items/"+managersTask+"/links";
        mvc.perform(post(links).header("Authorization",token(manager)).contentType("application/json")
                .content("{\"targetId\":\""+devsTask+"\",\"linkType\":\"RELATES_TO\"}"))
            .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM work_item_links",Integer.class)).isZero();
    }
    @Test void projectScopeManagerCanManageLinksAcrossAssignments() throws Exception {
        var manager=participant(ProjectRole.MANAGER,null);
        var dev=participant(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);
        UUID managersTask=UUID.randomUUID(),devsTask=UUID.randomUUID();
        jdbc.update("INSERT INTO work_items(id,project_id,type,title,status,creator_id,assignee_id) VALUES(?,?,'TASK','Manager task','TODO',?,?)",
                managersTask,project,owner.id(),manager.id());
        jdbc.update("INSERT INTO work_items(id,project_id,type,title,status,creator_id,assignee_id) VALUES(?,?,'TASK','Developer task','TODO',?,?)",
                devsTask,project,owner.id(),dev.id());
        String links="/api/v1/projects/"+project+"/work-items/"+managersTask+"/links";
        mvc.perform(post(links).header("Authorization",token(manager)).contentType("application/json")
                .content("{\"targetId\":\""+devsTask+"\",\"linkType\":\"RELATES_TO\"}"))
            .andExpect(status().isCreated());
        UUID linkId=jdbc.queryForObject("SELECT id FROM work_item_links WHERE source_id=? AND target_id=?",
                UUID.class,managersTask,devsTask);
        mvc.perform(delete(links+"/"+linkId).header("Authorization",token(manager)))
            .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM work_item_links WHERE id=?",Integer.class,linkId)).isZero();
    }
    @Test void supplementalMembershipAuthorityCannotPromoteItsOwnResponsibility() throws Exception {
        var dev=participant(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);
        var p=bundle("Membership support",ProjectAction.UPDATE_PROJECT_MEMBER);policy.assign(project,owner.id(),dev.id(),p.id(),true,"support");
        mvc.perform(patch("/api/v1/projects/"+project+"/members/"+dev.id()).header("Authorization",token(dev)).contentType("application/json").content("{\"role\":\"MEMBER\",\"responsibility\":\"TECHNICAL_LEAD\"}"))
            .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT responsibility FROM project_members WHERE project_id=? AND user_id=?",String.class,project,dev.id())).isEqualTo("DEVELOPER");
    }
    @Test void auditReadRequiresExplicitInternalPermissionAndCannotCrossProjects(){
        var dev=participant(ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER);
        assertThatThrownBy(()->policy.audit(project,dev.id(),0,20)).isInstanceOf(ProjectAccessDeniedException.class);
        var p=bundle("Audit reader",ProjectAction.VIEW_GOVERNANCE_AUDIT);policy.assign(project,owner.id(),dev.id(),p.id(),true,"audit access");
        assertThat(policy.audit(project,dev.id(),0,20)).isNotEmpty();
        policy.assign(project,owner.id(),dev.id(),p.id(),false,"revoke");
        assertThatThrownBy(()->policy.audit(project,dev.id(),0,20)).isInstanceOf(ProjectAccessDeniedException.class);
    }
}
