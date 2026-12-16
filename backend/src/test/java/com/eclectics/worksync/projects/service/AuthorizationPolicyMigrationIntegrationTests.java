package com.eclectics.worksync.projects.service;

import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={"debug=false","logging.level.org.springframework=WARN"}) @ActiveProfiles("test")
class AuthorizationPolicyMigrationIntegrationTests {
    @Autowired JdbcTemplate jdbc;
    @Value("${spring.datasource.url}") String url;
    @Value("${spring.datasource.username}") String user;
    @Value("${spring.datasource.password}") String password;
    @MockitoBean JavaMailSender sender;
    Flyway flyway(String schema,String target){return Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema).target(target).load();}
    Map<String,String> fingerprints(String schema,Set<String> tables){
        Map<String,String> out=new TreeMap<>();
        for(String table:tables)out.put(table,jdbc.queryForObject("SELECT md5(coalesce(string_agg(h,'' ORDER BY h),'')) FROM (SELECT md5(to_jsonb(x)::text) h FROM "+schema+"."+table+" x) rows",String.class));return out;
    }
    @Test void populatedV15ToV16PreservesEveryExistingTableAndHistory() throws Exception {
        String schema="auth_migration_"+UUID.randomUUID().toString().replace("-","");
        try{
            flyway(schema,"15").migrate();
            try(var connection=java.sql.DriverManager.getConnection(url,user,password);var sql=connection.createStatement()){
                connection.setSchema(schema);connection.setAutoCommit(false);
                UUID owner=UUID.randomUUID(),dev=UUID.randomUUID(),qa=UUID.randomUUID();
                for(UUID id:List.of(owner,dev,qa))sql.execute("INSERT INTO users(id,first_name,last_name,email,phone_number,password_hash,status) VALUES('"+id+"','Synthetic','Migration','"+id+"@example.invalid','+254712345678','synthetic','ACTIVE')");
                for(String status:List.of("ACTIVE","ARCHIVED")){
                    UUID p=UUID.randomUUID(),task=UUID.randomUUID(),bug=UUID.randomUUID();
                    sql.execute("INSERT INTO projects(id,creator_user_id,owner_user_id,name,status) VALUES('"+p+"','"+owner+"','"+owner+"','Preserved','"+status+"')");
                    sql.execute("INSERT INTO project_members(project_id,user_id,role,responsibility) VALUES('"+p+"','"+owner+"','MANAGER',NULL),('"+p+"','"+dev+"','MEMBER','DEVELOPER'),('"+p+"','"+qa+"','MEMBER','QA_TESTER')");
                    sql.execute("INSERT INTO project_enabled_work_types VALUES('"+p+"','TASK'),('"+p+"','BUG'),('"+p+"','EPIC')");
                    sql.execute("INSERT INTO project_enabled_views VALUES('"+p+"','BOARD')");
                    sql.execute("INSERT INTO project_milestones(project_id,title,due_date,status) VALUES('"+p+"','Preserved','2026-12-16','ACHIEVED')");
                    sql.execute("INSERT INTO project_workspace_preferences(project_id,user_id,preferred_view) VALUES('"+p+"','"+dev+"','PLANNING')");
                    sql.execute("INSERT INTO work_items(id,project_id,type,title,status,creator_id,assignee_id) VALUES('"+task+"','"+p+"','TASK','Task','IN_PROGRESS','"+owner+"','"+dev+"'),('"+bug+"','"+p+"','BUG','Bug','CLOSED','"+owner+"','"+dev+"')");
                    sql.execute("INSERT INTO bug_details(work_item_id,severity,affected_area,reproduction_steps,expected_result,actual_result,fixer_id,verifier_id) VALUES('"+bug+"','HIGH','UI','Steps','Expected','Actual','"+dev+"','"+qa+"')");
                    sql.execute("INSERT INTO bug_verifications(bug_id,verifier_id,result,notes) VALUES('"+bug+"','"+qa+"','PASS','History')");
                    sql.execute("INSERT INTO work_item_history(project_id,work_item_id,actor_id,action,details) VALUES('"+p+"','"+bug+"','"+dev+"','FIX_SUBMITTED','Preserved')");
                    sql.execute("INSERT INTO work_item_links(project_id,source_id,target_id,link_type) VALUES('"+p+"','"+task+"','"+bug+"','RELATES_TO')");
                }connection.commit();
            }
            var tables=new HashSet<>(jdbc.queryForList("SELECT tablename FROM pg_tables WHERE schemaname=? AND tablename<>'flyway_schema_history'",String.class,schema));
            var before=fingerprints(schema,tables);var history=jdbc.queryForList("SELECT * FROM "+schema+".flyway_schema_history ORDER BY installed_rank");
            var next=flyway(schema,"16");assertThat(next.migrate().migrationsExecuted).isOne();next.validate();
            assertThat(fingerprints(schema,tables)).isEqualTo(before);
            assertThat(jdbc.queryForList("SELECT * FROM "+schema+".flyway_schema_history WHERE version IS DISTINCT FROM '16' ORDER BY installed_rank")).isEqualTo(history);
            assertThat(next.migrate().migrationsExecuted).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".authorization_policies",Integer.class)).isZero();
        }finally{jdbc.execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE");}
    }
    @Test void freshV16DatabaseHasAllPoliciesConstraintsAndNoProductLifecycleChanges(){
        String schema="auth_fresh_"+UUID.randomUUID().toString().replace("-","");
        try{var f=flyway(schema,"16");assertThat(f.migrate().migrationsExecuted).isEqualTo(15);f.validate();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".flyway_schema_history WHERE version='16' AND success",Integer.class)).isOne();
            assertThat(jdbc.queryForList("SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE connamespace=(SELECT oid FROM pg_namespace WHERE nspname=?) AND conrelid=?::regclass",String.class,schema,schema+".projects").toString()).contains("ACTIVE","ARCHIVED").doesNotContain("PENDING_SETUP","CANCELLED");
        }finally{jdbc.execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE");}
    }
}
