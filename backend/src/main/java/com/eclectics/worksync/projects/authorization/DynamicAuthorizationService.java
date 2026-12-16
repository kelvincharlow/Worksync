package com.eclectics.worksync.projects.authorization;

import com.eclectics.worksync.projects.authorization.AuthorizationPolicyStore.Policy;
import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.entity.*;
import com.eclectics.worksync.projects.exception.*;
import com.eclectics.worksync.projects.repository.*;
import com.eclectics.worksync.users.entity.*;
import com.eclectics.worksync.users.service.*;
import com.eclectics.worksync.workitems.service.MembershipImpactService;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import jakarta.persistence.EntityManager;

/** Current DB policy, no JWT/permission cache. All writes share V7 lifecycle -> Project order. */
@Service @Transactional(readOnly=true)
public class DynamicAuthorizationService {
    private final AuthorizationPolicyStore store;
    private final UserDirectoryService directory;
    private final UserService users;
    private final ProjectRepository projects;
    private final ProjectMemberRepository members;
    private final MembershipImpactService impact;
    private final EntityManager em;
    public DynamicAuthorizationService(AuthorizationPolicyStore store,UserDirectoryService directory,UserService users,
            ProjectRepository projects,ProjectMemberRepository members,MembershipImpactService impact,EntityManager em){
        this.store=store;this.directory=directory;this.users=users;this.projects=projects;this.members=members;this.impact=impact;this.em=em;
    }
    private void active(UUID actor){if(directory.findActive(actor).isEmpty())throw new ProjectAccessDeniedException();}
    private void admin(UUID actor){active(actor);if(!users.isCurrentActiveAdministrator(actor))throw new ProjectAccessDeniedException();}
    private ProjectMemberAccess member(UUID project,UUID actor){active(actor);return members.findCurrentAccess(project,actor).orElseThrow(ProjectNotFoundException::new);}
    private ProjectMemberAccess lock(UUID project,UUID actor){
        try{directory.lockActiveActorForMembershipWrite(actor);}catch(com.eclectics.worksync.users.exception.UserNotFoundException e){throw new ProjectAccessDeniedException();}
        var p=projects.lockById(project).orElseThrow(ProjectNotFoundException::new);em.refresh(p);
        var m=member(project,actor);if(m.role()==ProjectRole.VIEWER)throw new ProjectAccessDeniedException();
        if(p.getStatus()==ProjectStatus.ARCHIVED)throw new ProjectArchivedException();
        if(p.getStatus()!=ProjectStatus.ACTIVE)throw new ProjectNotActiveException();return m;
    }
    private void lockAdmin(UUID project,UUID actor){
        try{directory.lockActiveActorForMembershipWrite(actor);}catch(com.eclectics.worksync.users.exception.UserNotFoundException e){throw new ProjectAccessDeniedException();}
        try{users.requireAdministratorForWrite(actor);}catch(com.eclectics.worksync.users.exception.AdministratorAccessDeniedException e){throw new ProjectAccessDeniedException();}
        if(project!=null){var p=projects.lockById(project).orElseThrow(ProjectNotFoundException::new);em.refresh(p);
            if(p.getStatus()==ProjectStatus.ARCHIVED)throw new ProjectArchivedException();
            if(p.getStatus()!=ProjectStatus.ACTIVE)throw new ProjectNotActiveException();}
    }
    public Set<ProjectPermissionGrant> ceiling(UUID project){
        Set<ProjectPermissionGrant> result=new HashSet<>(store.find(null,"CEILING","ALL").map(Policy::grants).orElseGet(PermissionCatalog::ceiling));
        if(project!=null)store.find(project,"CEILING","ALL").ifPresent(p->result.retainAll(p.grants()));return Set.copyOf(result);
    }
    private boolean audience(ProjectMemberAccess m,ProjectPermissionGrant g){
        if(m.role()==ProjectRole.VIEWER)return false;
        if(g.scope()==PermissionScope.OWN)return m.role()==ProjectRole.MEMBER;
        if(Set.of(ProjectAction.CREATE_TASK,ProjectAction.CREATE_STORY,ProjectAction.CREATE_EPIC).contains(g.action()))
            return m.role()==ProjectRole.MANAGER||m.responsibility()==ProjectResponsibility.TECHNICAL_LEAD;
        if(g.action()==ProjectAction.UPDATE_ASSIGNED_WORK){
            boolean planner=m.role()==ProjectRole.MANAGER||m.responsibility()==ProjectResponsibility.TECHNICAL_LEAD;
            return g.scope()==PermissionScope.PROJECT?planner:planner||m.responsibility()==ProjectResponsibility.DEVELOPER;
        }
        return true;
    }
    public Set<ProjectPermissionGrant> effective(ProjectMemberAccess m){return effective(m,null);}
    private Set<ProjectPermissionGrant> effective(ProjectMemberAccess m,Policy override){
        active(m.userId());
        Set<ProjectPermissionGrant> result=new HashSet<>();
        for(var g:ProjectAuthorization.exerciseGrants(m))if(PermissionCatalog.PROTECTED.contains(g.action()))result.add(g);
        if(m.isOwner())result.add(new ProjectPermissionGrant(ProjectAction.VIEW_GOVERNANCE_AUDIT,PermissionScope.PROJECT,PermissionAuthority.EXERCISE));
        String key=PermissionCatalog.profile(m);
        Set<ProjectPermissionGrant> defaults=store.find(null,"PROFILE",key).map(Policy::grants).orElseGet(()->PermissionCatalog.defaults(key));
        Policy profile=override!=null&&override.kind().equals("PROFILE")&&override.key().equals(key)?override:store.find(m.projectId(),"PROFILE",key).orElse(null);
        Set<ProjectPermissionGrant> configurable=new HashSet<>(profile==null||profile.inherit()?defaults:profile.grants());
        for(var bundle:store.assignedPolicies(m.projectId(),m.userId())){
            if(override!=null&&override.id().equals(bundle.id()))bundle=override;
            if(!bundle.state().equals("DISABLED"))configurable.addAll(bundle.grants());
        }
        configurable.retainAll(ceiling(m.projectId()));
        configurable.removeIf(g->!PermissionCatalog.configurable(g.action())||g.authority()!=PermissionAuthority.EXERCISE||!audience(m,g)
                ||!ProjectAuthorization.allowsForStatus(m.projectStatus(),g.action()));
        result.addAll(configurable);return Set.copyOf(result);
    }
    public boolean eligible(ProjectMemberAccess m,ProjectAction action){
        // Evaluate ACTIVE profile for legacy archived-vs-denied exception ordering in requireAction.
        if(m.projectStatus()==ProjectStatus.PENDING_SETUP||m.projectStatus()==ProjectStatus.CANCELLED)
            return effective(m).stream().anyMatch(g->g.action()==action);
        var current=new ProjectMemberAccess(m.projectId(),m.userId(),m.role(),m.responsibility(),m.isOwner(),ProjectStatus.ACTIVE);
        return effective(current).stream().anyMatch(g->g.action()==action);
    }
    public boolean permits(ProjectMemberAccess m,ProjectAction action,PermissionScope scope,PermissionAuthority authority,ProjectPermissionContext context){
        if(context==null||!m.projectId().equals(context.projectId())||scope==null||authority!=PermissionAuthority.EXERCISE)return false;
        if(scope!=PermissionScope.PROJECT&&!m.userId().equals(context.subjectUserId()))return false;
        var grants=effective(m);
        return grants.contains(new ProjectPermissionGrant(action,scope,authority))
            ||(action==ProjectAction.UPDATE_ASSIGNED_WORK&&scope==PermissionScope.ASSIGNED
               &&grants.contains(new ProjectPermissionGrant(action,PermissionScope.PROJECT,authority)));
    }
    public Set<ProjectAction> advertised(ProjectMemberAccess m,Set<ProjectWorkType> types){
        Set<ProjectAction> result=EnumSet.noneOf(ProjectAction.class);
        for(var g:effective(m))result.add(g.action());result.remove(ProjectAction.VIEW_DELIVERY);result.remove(ProjectAction.VIEW_GOVERNANCE_AUDIT);
        if(!types.contains(ProjectWorkType.EPIC))result.remove(ProjectAction.CREATE_EPIC);
        if(!types.contains(ProjectWorkType.STORY))result.remove(ProjectAction.CREATE_STORY);
        if(!types.contains(ProjectWorkType.TASK))result.remove(ProjectAction.CREATE_TASK);
        if(!types.contains(ProjectWorkType.BUG))result.remove(ProjectAction.REPORT_BUG);return Set.copyOf(result);
    }
    private void validate(Set<ProjectPermissionGrant> grants,boolean administration){
        if(grants==null||grants.size()>100)throw new IllegalArgumentException("Invalid grants");
        grants.forEach(g->PermissionCatalog.validate(g,administration));
    }
    private void within(UUID project,Set<ProjectPermissionGrant> grants){if(!ceiling(project).containsAll(grants.stream().map(PermissionCatalog::exercise).toList()))throw new ProjectAccessDeniedException();}
    private void manage(ProjectMemberAccess actor,Set<ProjectPermissionGrant> grants,PermissionAuthority authority){
        if(actor.isOwner())return;
        within(actor.projectId(),grants);
        if(actor.role()!=ProjectRole.MANAGER)throw new ProjectAccessDeniedException();
        var delegated=store.administration(actor.projectId(),actor.userId());
        for(var g:grants)if(!delegated.contains(new ProjectPermissionGrant(g.action(),g.scope(),authority)))throw new ProjectAccessDeniedException();
        if(grants.isEmpty()&&delegated.stream().noneMatch(g->g.authority()==authority))throw new ProjectAccessDeniedException();
    }
    private void reason(String reason){if(reason==null||reason.isBlank()||reason.length()>1000)throw new IllegalArgumentException("Reason required");}
    private void key(String key){if(!Set.of("MANAGER","TECHNICAL_LEAD","DEVELOPER","QA_TESTER","VIEWER").contains(key))throw new IllegalArgumentException("Invalid profile");}
    private void validateProfile(String key,Set<ProjectPermissionGrant> grants){
        ProjectRole role=key.equals("MANAGER")?ProjectRole.MANAGER:key.equals("VIEWER")?ProjectRole.VIEWER:ProjectRole.MEMBER;
        var m=new ProjectMemberAccess(new UUID(0,1),new UUID(0,2),role,role==ProjectRole.MEMBER?ProjectResponsibility.valueOf(key):null,false,ProjectStatus.ACTIVE);
        if(grants.stream().anyMatch(g->!audience(m,g)))throw new IllegalArgumentException("Grant incompatible with membership category");
    }
    private void state(String state){if(!Set.of("ENABLED","DISABLED","RETIRED").contains(state))throw new IllegalArgumentException("Invalid state");}
    private Set<ProjectPermissionGrant> union(Set<ProjectPermissionGrant>a,Set<ProjectPermissionGrant>b){var r=new HashSet<>(a);r.addAll(b);return r;}
    private List<ProjectMemberAccess> participants(UUID project){return members.findAllCurrentAccess(project);}
    private List<UUID> impact(UUID project,Policy proposal){
        List<UUID> blocked=new ArrayList<>();
        for(var m:participants(project)){
            var before=effective(m);var after=effective(m,proposal);
            if(!before.equals(after)){
                boolean internal=after.stream().anyMatch(g->g.action()==ProjectAction.VIEW_INTERNAL_WORK)&&after.stream().anyMatch(g->g.action()==ProjectAction.VERIFY_DESIGNATED_BUG);
                boolean tasks=after.stream().anyMatch(g->g.action()==ProjectAction.VIEW_INTERNAL_WORK)&&after.stream().anyMatch(g->g.action()==ProjectAction.UPDATE_ASSIGNED_WORK);
                boolean structures=after.stream().anyMatch(g->g.action()==ProjectAction.ASSIGN_WORK);
                if(impact.hasUnresolvedImpact(project,m.userId(),new MembershipImpactService.Eligibility(internal,tasks,structures)))blocked.add(m.userId());
            }
        }return List.copyOf(blocked);
    }
    private void noSelfExpansion(ProjectMemberAccess actor,Policy proposed){
        if(actor.isOwner())return;
        if(proposed.kind().equals("PROFILE")&&proposed.key().equals(PermissionCatalog.profile(actor)))throw new ProjectAccessDeniedException();
        if(proposed.kind().equals("BUNDLE")){
            UUID owner=projects.findById(actor.projectId()).orElseThrow(ProjectNotFoundException::new).getOwnerUserId();
            if(store.assignedPolicies(actor.projectId(),actor.userId()).stream().anyMatch(p->p.id().equals(proposed.id()))
                    ||store.assignedPolicies(actor.projectId(),owner).stream().anyMatch(p->p.id().equals(proposed.id())))throw new ProjectAccessDeniedException();
        }
        if(!effective(actor).containsAll(effective(actor,proposed)))throw new ProjectAccessDeniedException();
    }
    private List<Policy> profileViews(UUID project){
        return List.of("MANAGER","TECHNICAL_LEAD","DEVELOPER","QA_TESTER","VIEWER").stream().map(key->store.find(project,"PROFILE",key).orElseGet(()->new Policy(null,project,"PROFILE",key,"ENABLED",project!=null,0,
            store.find(null,"PROFILE",key).map(Policy::grants).orElseGet(()->PermissionCatalog.defaults(key))))).toList();
    }
    private Policy ceilingView(UUID project){return store.find(project,"CEILING","ALL").orElseGet(()->new Policy(null,project,"CEILING","ALL","ENABLED",project!=null,0,ceiling(project)));}
    public Map<String,Object> profiles(UUID project,UUID actor){var m=member(project,actor);
        if(m.projectStatus()==ProjectStatus.PENDING_SETUP||m.projectStatus()==ProjectStatus.CANCELLED)throw new ProjectAccessDeniedException();
        if(!m.isOwner()&&(m.role()!=ProjectRole.MANAGER||store.administration(project,actor).isEmpty()))throw new ProjectAccessDeniedException();
        return Map.of("profiles",profileViews(project),"organizationDefaults",profileViews(null),"ceiling",ceiling(project),"projectLimit",ceilingView(project),"organizationLimit",ceilingView(null));}
    public Map<String,Object> defaults(UUID actor){admin(actor);return Map.of("profiles",profileViews(null),"ceiling",ceiling(null),"organizationLimit",ceilingView(null));}
    public Policy limitState(UUID project,UUID actor){admin(actor);if(project!=null&&!projects.existsById(project))throw new ProjectNotFoundException();return ceilingView(project);}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Policy defaultProfile(UUID actor,String key,long revision,Set<ProjectPermissionGrant> grants,String reason){lockAdmin(null,actor);key(key);reason(reason);validate(grants,false);validateProfile(key,grants);within(null,grants);var before=store.find(null,"PROFILE",key);var saved=store.save(null,"PROFILE",key,"ENABLED",false,revision,grants);store.audit(null,actor,"DEFAULT_PROFILE",key,before,saved,reason);return saved;}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Policy limit(UUID project,UUID actor,long revision,Set<ProjectPermissionGrant> grants,String reason){lockAdmin(project,actor);reason(reason);validate(grants,false);if(project!=null)within(null,grants);var before=store.find(project,"CEILING","ALL");var saved=store.save(project,"CEILING","ALL","ENABLED",false,revision,grants);store.audit(project,actor,"CEILING","ALL",before,saved,reason);return saved;}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Object profile(UUID project,UUID actor,String key,long revision,boolean inherit,Set<ProjectPermissionGrant> grants,String reason,boolean preview){
        var m=lock(project,actor);key(key);reason(reason);validate(grants,false);validateProfile(key,grants);
        var old=store.find(project,"PROFILE",key);if(old.map(Policy::revision).orElse(0L)!=revision)throw new PolicyRevisionException();var defaults=store.find(null,"PROFILE",key).map(Policy::grants).orElseGet(()->PermissionCatalog.defaults(key));
        if(inherit&&!grants.isEmpty())throw new IllegalArgumentException("Inherited profile cannot contain grants");
        var next=inherit?defaults:grants;within(project,next);manage(m,union(old.map(Policy::grants).orElse(defaults),next),PermissionAuthority.MANAGE_REVOKE);
        var proposal=new Policy(old.map(Policy::id).orElseGet(UUID::randomUUID),project,"PROFILE",key,"ENABLED",inherit,revision,next);
        noSelfExpansion(m,proposal);var blocked=impact(project,proposal);if(preview)return Map.of("blockedMemberIds",blocked);
        if(!blocked.isEmpty())throw new ProjectMembershipImpactException();
        var saved=store.save(project,"PROFILE",key,"ENABLED",inherit,revision,grants);store.audit(project,actor,"PROJECT_PROFILE",key,old,saved,reason);return saved;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Policy bundle(UUID project,UUID actor,UUID id,String name,String state,long revision,Set<ProjectPermissionGrant> grants,String reason){
        var m=lock(project,actor);reason(reason);state(state);validate(grants,false);
        if(name==null||name.isBlank()||name.length()>200)throw new IllegalArgumentException("Invalid bundle name");
        var old=id==null?Optional.<Policy>empty():Optional.of(store.bundle(project,id).orElseThrow(ProjectNotFoundException::new));
        if(id==null&&(revision!=0||store.find(project,"BUNDLE",name).isPresent()))throw new PolicyConflictException();
        if(old.isPresent()&&!old.get().key().equals(name))throw new IllegalArgumentException("Bundle identity is immutable");
        within(project,grants);manage(m,union(old.map(Policy::grants).orElse(Set.of()),grants),PermissionAuthority.MANAGE_REVOKE);
        var proposal=new Policy(old.map(Policy::id).orElseGet(UUID::randomUUID),project,"BUNDLE",name,state,false,revision,grants);
        noSelfExpansion(m,proposal);if(!impact(project,proposal).isEmpty())throw new ProjectMembershipImpactException();
        var saved=store.save(project,"BUNDLE",name,state,false,revision,grants);store.audit(project,actor,"BUNDLE",saved.id().toString(),old,saved,reason);return saved;
    }
    public List<Policy> bundles(UUID project,UUID actor){profiles(project,actor);return store.list(project,"BUNDLE");}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void assign(UUID project,UUID actor,UUID target,UUID id,boolean add,String reason){
        var m=lock(project,actor);reason(reason);var t=member(project,target);var b=store.bundle(project,id).orElseThrow(ProjectNotFoundException::new);
        if(add&&!b.state().equals("ENABLED"))throw new PolicyConflictException();
        if(add)within(project,b.grants());manage(m,b.grants(),add?PermissionAuthority.GRANT:PermissionAuthority.MANAGE_REVOKE);
        if(!m.isOwner()&&(actor.equals(target)||t.isOwner()))throw new ProjectAccessDeniedException();
        if(b.grants().stream().anyMatch(g->!audience(t,g)))throw new ProjectAccessDeniedException();
        var before=effective(t);store.assign(project,target,id,add);var after=effective(t);
        boolean internal=after.stream().anyMatch(g->g.action()==ProjectAction.VIEW_INTERNAL_WORK)&&after.stream().anyMatch(g->g.action()==ProjectAction.VERIFY_DESIGNATED_BUG);
        boolean tasks=after.stream().anyMatch(g->g.action()==ProjectAction.VIEW_INTERNAL_WORK)&&after.stream().anyMatch(g->g.action()==ProjectAction.UPDATE_ASSIGNED_WORK);
        if(!add&&!before.equals(after)&&impact.hasUnresolvedImpact(project,target,new MembershipImpactService.Eligibility(internal,tasks,after.stream().anyMatch(g->g.action()==ProjectAction.ASSIGN_WORK))))throw new ProjectMembershipImpactException();
        store.audit(project,actor,add?"BUNDLE_ASSIGN":"BUNDLE_REVOKE",target.toString(),Map.of("bundle",id,"grants",before),Map.of("bundle",id,"grants",after),reason);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void delegate(UUID project,UUID actor,UUID target,Set<ProjectPermissionGrant> grants,String reason){
        var m=lock(project,actor);reason(reason);if(!m.isOwner()||actor.equals(target))throw new ProjectAccessDeniedException();
        if(member(project,target).role()!=ProjectRole.MANAGER)throw new ProjectAccessDeniedException();validate(grants,true);within(project,grants);
        var before=store.administration(project,target);store.delegate(project,target,grants);store.audit(project,actor,"ADMINISTRATION_DELEGATION",target.toString(),before,grants,reason);
    }
    public Set<ProjectPermissionGrant> administration(UUID project,UUID actor,UUID target){
        var m=member(project,actor);
        if(m.projectStatus()==ProjectStatus.PENDING_SETUP||m.projectStatus()==ProjectStatus.CANCELLED)throw new ProjectAccessDeniedException();
        if(!m.isOwner()&&!(actor.equals(target)&&m.role()==ProjectRole.MANAGER))throw new ProjectAccessDeniedException();
        member(project,target);return store.administration(project,target);
    }
    public Map<String,Object> capabilities(UUID project,UUID actor){
        var m=member(project,actor);if(m.role()==ProjectRole.VIEWER)throw new ProjectAccessDeniedException();
        var administration=m.isOwner()?ceiling(project).stream().flatMap(g->java.util.stream.Stream.of(new ProjectPermissionGrant(g.action(),g.scope(),PermissionAuthority.GRANT),new ProjectPermissionGrant(g.action(),g.scope(),PermissionAuthority.MANAGE_REVOKE))).collect(java.util.stream.Collectors.toSet()):store.administration(project,actor);
        administration=administration.stream().filter(g->ceiling(project).contains(PermissionCatalog.exercise(g))).collect(java.util.stream.Collectors.toSet());
        if(m.projectStatus()!=ProjectStatus.ACTIVE||(!m.isOwner()&&m.role()!=ProjectRole.MANAGER))administration=Set.of();
        return Map.of("exercise",effective(m),"administration",administration);
    }
    public List<Map<String,Object>> audit(UUID project,UUID actor,int page,int size){
        if(page<0||size<1||size>100||(long)page*size>Integer.MAX_VALUE)throw new IllegalArgumentException("Invalid pagination");
        if(project==null)admin(actor);else {var m=member(project,actor);if(m.role()==ProjectRole.VIEWER||(!m.isOwner()&&effective(m).stream().noneMatch(g->g.action()==ProjectAction.VIEW_GOVERNANCE_AUDIT)))throw new ProjectAccessDeniedException();}
        return store.audit(project,project==null,page,size);
    }
}
