package com.eclectics.worksync.projects.authorization;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.eclectics.worksync.projects.entity.ProjectAction;

@Repository
public class AuthorizationPolicyStore {
    private final JdbcTemplate jdbc;
    public AuthorizationPolicyStore(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public record Policy(UUID id,UUID projectId,String kind,String key,String state,boolean inherit,long revision,Set<ProjectPermissionGrant> grants) { }
    private org.springframework.jdbc.core.RowMapper<Policy> mapper(){return (rs,n)->new Policy(rs.getObject("id",UUID.class),rs.getObject("project_id",UUID.class),rs.getString("kind"),rs.getString("policy_key"),rs.getString("state"),rs.getBoolean("inherit"),rs.getLong("revision"),Set.of());}
    private Policy withGrants(Policy p){return new Policy(p.id(),p.projectId(),p.kind(),p.key(),p.state(),p.inherit(),p.revision(),grants("SELECT action,scope,authority FROM authorization_policy_grants WHERE policy_id=?",p.id()));}
    public Optional<Policy> find(UUID project,String kind,String key){return jdbc.query("SELECT * FROM authorization_policies WHERE project_id IS NOT DISTINCT FROM ? AND kind=? AND policy_key=?",mapper(),project,kind,key).stream().findFirst().map(this::withGrants);}
    public Optional<Policy> bundle(UUID project,UUID id){return jdbc.query("SELECT * FROM authorization_policies WHERE project_id=? AND id=? AND kind='BUNDLE'",mapper(),project,id).stream().findFirst().map(this::withGrants);}
    public List<Policy> list(UUID project,String kind){return jdbc.query("SELECT * FROM authorization_policies WHERE project_id IS NOT DISTINCT FROM ? AND kind=? ORDER BY policy_key,id",mapper(),project,kind).stream().map(this::withGrants).toList();}
    public Set<ProjectPermissionGrant> grants(String sql,Object...args){return Set.copyOf(jdbc.query(sql,(rs,n)->new ProjectPermissionGrant(ProjectAction.valueOf(rs.getString("action")),PermissionScope.valueOf(rs.getString("scope")),PermissionAuthority.valueOf(rs.getString("authority"))),args));}
    public Set<ProjectPermissionGrant> assigned(UUID project,UUID user){return grants("SELECT g.action,g.scope,g.authority FROM authorization_bundle_assignments a JOIN authorization_policies p ON p.project_id=a.project_id AND p.id=a.bundle_id JOIN authorization_policy_grants g ON g.policy_id=p.id WHERE a.project_id=? AND a.user_id=? AND p.state IN ('ENABLED','RETIRED')",project,user);}
    public List<Policy> assignedPolicies(UUID project,UUID user){return jdbc.query("SELECT p.* FROM authorization_bundle_assignments a JOIN authorization_policies p ON p.project_id=a.project_id AND p.id=a.bundle_id WHERE a.project_id=? AND a.user_id=?",mapper(),project,user).stream().map(this::withGrants).toList();}
    public Set<ProjectPermissionGrant> administration(UUID project,UUID user){return grants("SELECT action,scope,authority FROM authorization_administration_grants WHERE project_id=? AND user_id=?",project,user);}
    public Policy save(UUID project,String kind,String key,String state,boolean inherit,long expected,Set<ProjectPermissionGrant> grants){
        var old=find(project,kind,key);if(old.map(Policy::revision).orElse(0L)!=expected)throw new PolicyRevisionException();
        UUID id=old.map(Policy::id).orElseGet(UUID::randomUUID);
        if(old.isEmpty())jdbc.update("INSERT INTO authorization_policies(id,project_id,kind,policy_key,state,inherit) VALUES(?,?,?,?,?,?)",id,project,kind,key,state,inherit);
        else if(jdbc.update("UPDATE authorization_policies SET state=?,inherit=?,revision=revision+1 WHERE id=? AND revision=?",state,inherit,id,expected)!=1)throw new PolicyRevisionException();
        jdbc.update("DELETE FROM authorization_policy_grants WHERE policy_id=?",id);
        for(var g:grants)jdbc.update("INSERT INTO authorization_policy_grants(policy_id,action,scope,authority) VALUES(?,?,?,?)",id,g.action().name(),g.scope().name(),g.authority().name());
        return find(project,kind,key).orElseThrow();
    }
    public void assign(UUID project,UUID user,UUID bundle,boolean add){
        if(add)jdbc.update("INSERT INTO authorization_bundle_assignments(project_id,user_id,bundle_id) VALUES(?,?,?) ON CONFLICT DO NOTHING",project,user,bundle);
        else jdbc.update("DELETE FROM authorization_bundle_assignments WHERE project_id=? AND user_id=? AND bundle_id=?",project,user,bundle);
    }
    public void delegate(UUID project,UUID user,Set<ProjectPermissionGrant> grants){jdbc.update("DELETE FROM authorization_administration_grants WHERE project_id=? AND user_id=?",project,user);for(var g:grants)jdbc.update("INSERT INTO authorization_administration_grants(project_id,user_id,action,scope,authority) VALUES(?,?,?,?,?)",project,user,g.action().name(),g.scope().name(),g.authority().name());}
    public void audit(UUID project,UUID actor,String event,String target,Object before,Object after,String reason){
        var mapper=tools.jackson.databind.json.JsonMapper.builder().build();
        jdbc.update("INSERT INTO authorization_governance_audit(project_id,actor_id,event,target,before_value,after_value,reason) VALUES(?,?,?,?,?::jsonb,?::jsonb,?)",project,actor,event,target,mapper.writeValueAsString(before),mapper.writeValueAsString(after),reason);
    }
    public List<Map<String,Object>> audit(UUID project,boolean system,int page,int size){return jdbc.queryForList("SELECT id,project_id,actor_id,event,target,before_value::text AS before_value,after_value::text AS after_value,reason,created_at FROM authorization_governance_audit WHERE (? OR project_id=?) ORDER BY id DESC LIMIT ? OFFSET ?",system,project,size,(long)page*size);}
    public JdbcTemplate jdbc(){return jdbc;}
}
