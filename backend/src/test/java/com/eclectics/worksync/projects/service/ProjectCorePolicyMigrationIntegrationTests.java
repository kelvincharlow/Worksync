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

/** All schemas are created only in TEST_DB_URL's disposable database. */
@SpringBootTest(properties={"debug=false","logging.level.org.springframework=WARN"})
@ActiveProfiles("test")
class ProjectCorePolicyMigrationIntegrationTests {
    @Autowired JdbcTemplate jdbc;
    @Value("${spring.datasource.url}") String url;
    @Value("${spring.datasource.username}") String user;
    @Value("${spring.datasource.password}") String password;
    @MockitoBean JavaMailSender sender;
    Flyway flyway(String schema,String target) {
        var config=Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema);
        if(target!=null)config.target(target);
        return config.load();
    }
    Map<String,String> fingerprints(String schema) {
        var result=new TreeMap<String,String>();
        for(String table:jdbc.queryForList("SELECT tablename FROM pg_tables WHERE schemaname=? ORDER BY tablename",String.class,schema)) {
            if(table.equals("flyway_schema_history")||table.equals("project_enabled_work_types"))continue;
            String row=table.equals("projects")?"to_jsonb(x)-'methodology'":"to_jsonb(x)";
            result.put(table,jdbc.queryForObject("SELECT md5(coalesce(string_agg(h,'' ORDER BY h),'')) FROM (SELECT md5(("+row+")::text) h FROM "+schema+"."+table+" x) rows",String.class));
        }
        return result;
    }
    @Test void populatedV12ToV13PreservesHistoryAndOnlyBackfillsMissingCore() throws Exception {
        String schema="core_"+UUID.randomUUID().toString().replace("-","");
        try {
            flyway(schema,"12").migrate();
            var ids=new ArrayList<UUID>();
            String[][] types={{},{"TASK"},{"BUG"},{"EPIC"},{"TASK","BUG","STORY"},{"TASK","BUG","EPIC","STORY"}};
            try(var connection=java.sql.DriverManager.getConnection(url,user,password);var sql=connection.createStatement()) {
                connection.setSchema(schema);connection.setAutoCommit(false);
                UUID owner=UUID.randomUUID(),dev=UUID.randomUUID(),qa=UUID.randomUUID();
                for(UUID id:List.of(owner,dev,qa))sql.execute("INSERT INTO users(id,first_name,last_name,email,phone_number,password_hash,status) VALUES ('"+id+"','Synthetic','Migration','"+id+"@example.invalid','+254712345678','synthetic-hash','ACTIVE')");
                sql.execute("INSERT INTO organization_permissions(user_id,permission,granted_by_user_id) VALUES ('"+owner+"','PROJECT_CREATE','"+owner+"')");
                for(int i=0;i<types.length;i++) {
                    UUID p=UUID.randomUUID(),task=UUID.randomUUID(),bug=UUID.randomUUID();ids.add(p);
                    sql.execute("INSERT INTO projects(id,creator_user_id,owner_user_id,name,status) VALUES ('"+p+"','"+owner+"','"+owner+"','Preserved "+i+"','"+(i%2==0?"ACTIVE":"ARCHIVED")+"')");
                    sql.execute("INSERT INTO project_members(project_id,user_id,role,responsibility) VALUES ('"+p+"','"+owner+"','MANAGER',NULL), ('"+p+"','"+dev+"','MEMBER','DEVELOPER'), ('"+p+"','"+qa+"','MEMBER','QA_TESTER')");
                    for(String type:types[i])sql.execute("INSERT INTO project_enabled_work_types VALUES ('"+p+"','"+type+"')");
                    sql.execute("INSERT INTO project_enabled_views VALUES ('"+p+"','"+(i%2==0?"LIST":"BOARD")+"')");
                    sql.execute("INSERT INTO project_milestones(project_id,title,due_date,status) VALUES ('"+p+"','Preserved milestone','2026-12-01','ACHIEVED')");
                    sql.execute("INSERT INTO project_workspace_preferences(project_id,user_id,preferred_view) VALUES ('"+p+"','"+dev+"','LIST')");
                    sql.execute("INSERT INTO work_items(id,project_id,type,title,status,creator_id,assignee_id,description) VALUES ('"+task+"','"+p+"','TASK','Preserved task','IN_PROGRESS','"+owner+"','"+dev+"','Original task'), ('"+bug+"','"+p+"','BUG','Preserved bug','CLOSED','"+owner+"','"+dev+"','Original report')");
                    sql.execute("INSERT INTO bug_details(work_item_id,severity,affected_area,reproduction_steps,expected_result,actual_result,fixer_id,verifier_id) VALUES ('"+bug+"','HIGH','UI','Steps','Expected','Actual','"+dev+"','"+qa+"')");
                    sql.execute("INSERT INTO bug_verifications(bug_id,verifier_id,result,notes) VALUES ('"+bug+"','"+qa+"','PASS','Historical verification')");
                    sql.execute("INSERT INTO work_item_history(project_id,work_item_id,actor_id,action,details) VALUES ('"+p+"','"+bug+"','"+dev+"','FIX_SUBMITTED','Historical fix')");
                    sql.execute("INSERT INTO work_item_links(project_id,source_id,target_id,link_type) VALUES ('"+p+"','"+task+"','"+bug+"','RELATES_TO')");
                }
                connection.commit();
            }
            var before=fingerprints(schema);
            var history=jdbc.queryForList("SELECT * FROM "+schema+".flyway_schema_history ORDER BY installed_rank");
            var migrated=flyway(schema,null);assertThat(migrated.migrate().migrationsExecuted).isEqualTo(1);migrated.validate();
            assertThat(fingerprints(schema)).isEqualTo(before);
            assertThat(jdbc.queryForList("SELECT * FROM "+schema+".flyway_schema_history WHERE version IS DISTINCT FROM '13' ORDER BY installed_rank")).isEqualTo(history);
            for(int i=0;i<ids.size();i++) {
                var expected=new TreeSet<>(List.of(types[i]));expected.addAll(List.of("TASK","BUG"));
                assertThat(jdbc.queryForList("SELECT work_type FROM "+schema+".project_enabled_work_types WHERE project_id=? ORDER BY work_type",String.class,ids.get(i))).containsExactlyElementsOf(expected);
            }
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".project_enabled_work_types",Integer.class)).isEqualTo(16);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".projects WHERE methodology='SIMPLE_TASKING'",Integer.class)).isEqualTo(6);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".projects WHERE status='ARCHIVED'",Integer.class)).isEqualTo(3);
            assertThatThrownBy(()->jdbc.update("UPDATE "+schema+".projects SET methodology='AGILE_PLANNING' WHERE id=?",ids.getFirst())).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThatThrownBy(()->jdbc.update("UPDATE "+schema+".projects SET methodology=NULL WHERE id=?",ids.getFirst())).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(migrated.migrate().migrationsExecuted).isZero();
        } finally {jdbc.execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE");}
    }
    @Test void freshSchemaAppliesThroughV13AndRetainsEmptyDomainTables() {
        String schema="fresh_core_"+UUID.randomUUID().toString().replace("-","");
        try {
            var fresh=flyway(schema,null);assertThat(fresh.migrate().migrationsExecuted).isEqualTo(12);fresh.validate();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".projects",Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".flyway_schema_history WHERE success AND version IS NOT NULL",Integer.class)).isEqualTo(12);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_schema=? AND table_name='projects' AND column_name='methodology' AND is_nullable='NO'",Integer.class,schema)).isOne();
        } finally {jdbc.execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE");}
    }
}
