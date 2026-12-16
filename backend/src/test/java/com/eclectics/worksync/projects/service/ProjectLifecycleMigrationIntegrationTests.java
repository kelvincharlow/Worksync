package com.eclectics.worksync.projects.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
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

@SpringBootTest(properties={"debug=false","logging.level.org.springframework=WARN"})
@ActiveProfiles("test")
class ProjectLifecycleMigrationIntegrationTests {
    @Autowired JdbcTemplate jdbc;
    @Value("${spring.datasource.url}") String url;
    @Value("${spring.datasource.username}") String user;
    @Value("${spring.datasource.password}") String password;
    @MockitoBean JavaMailSender sender;

    Flyway flyway(String schema,String target) {
        return Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema).target(target).load();
    }

    Map<String,String> fingerprints(String schema,Set<String> tables) {
        Map<String,String> out=new TreeMap<>();
        for(String table:tables)out.put(table,jdbc.queryForObject(
                "SELECT md5(coalesce(string_agg(h,'' ORDER BY h),'')) FROM (SELECT md5(to_jsonb(x)::text) h FROM "+schema+"."+table+" x) rows",
                String.class));
        return out;
    }

    @Test void populatedV16ToV17PreservesProjectsMembershipWorkAndP2History() throws Exception {
        String schema="lifecycle_data_"+UUID.randomUUID().toString().replace("-","");
        try {
            flyway(schema,"16").migrate();
            UUID owner=UUID.randomUUID(),developer=UUID.randomUUID();
            try(Connection connection=java.sql.DriverManager.getConnection(url,user,password);
                    PreparedStatement statement=connection.prepareStatement(
                            "INSERT INTO users(id,first_name,last_name,email,phone_number,password_hash,status) VALUES (?, 'Synthetic','Migration',?,'+254712345678','synthetic','ACTIVE')")) {
                connection.setSchema(schema);
                connection.setAutoCommit(false);
                for(UUID id:List.of(owner,developer)) {
                    statement.setObject(1,id);
                    statement.setString(2,id+"@example.invalid");
                    statement.executeUpdate();
                }
                try(var sql=connection.createStatement()) {
                    for(String status:List.of("ACTIVE","ARCHIVED")) {
                        UUID project=UUID.randomUUID(),work=UUID.randomUUID();
                        sql.execute("INSERT INTO projects(id,creator_user_id,owner_user_id,name,status) VALUES ('"+project+"','"+owner+"','"+owner+"','Preserved "+status+"','"+status+"')");
                        sql.execute("INSERT INTO project_members(project_id,user_id,role,responsibility) VALUES ('"+project+"','"+owner+"','MANAGER',NULL),('"+project+"','"+developer+"','MEMBER','DEVELOPER')");
                        sql.execute("INSERT INTO work_items(id,project_id,type,title,status,creator_id,assignee_id) VALUES ('"+work+"','"+project+"','TASK','Preserved work','IN_PROGRESS','"+owner+"','"+developer+"')");
                        sql.execute("INSERT INTO authorization_policies(project_id,kind,policy_key,state,inherit) VALUES ('"+project+"','PROFILE','MANAGER','ENABLED',FALSE)");
                        sql.execute("INSERT INTO authorization_governance_audit(project_id,actor_id,event,target,before_value,after_value,reason) VALUES ('"+project+"','"+owner+"','P3_MIGRATION_TEST','profile','{}','{}','preserve P2 history')");
                    }
                }
                connection.commit();
            }
            Set<String> tables=new HashSet<>(jdbc.queryForList(
                    "SELECT tablename FROM pg_tables WHERE schemaname=? AND tablename<>'flyway_schema_history'",String.class,schema));
            Map<String,String> before=fingerprints(schema,tables);
            List<Map<String,Object>> history=jdbc.queryForList("SELECT * FROM "+schema+".flyway_schema_history ORDER BY installed_rank");
            Flyway next=flyway(schema,"17");
            assertThat(next.migrate().migrationsExecuted).isOne();
            next.validate();
            assertThat(fingerprints(schema,tables)).isEqualTo(before);
            assertThat(jdbc.queryForList("SELECT * FROM "+schema+".flyway_schema_history WHERE version IS DISTINCT FROM '17' ORDER BY installed_rank"))
                    .isEqualTo(history);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".projects WHERE status IN ('ACTIVE','ARCHIVED') AND owner_user_id IS NOT NULL",Integer.class)).isEqualTo(2);
            assertThat(next.migrate().migrationsExecuted).isZero();
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE");
        }
    }

    @Test void freshV17AllowsOnlyRestrictedOwnerlessStatesAndKeepsActiveOwnerConstraint() throws Exception {
        String schema="lifecycle_fresh_"+UUID.randomUUID().toString().replace("-","");
        try {
            Flyway migration=flyway(schema,"17");
            assertThat(migration.migrate().migrationsExecuted).isEqualTo(16);
            migration.validate();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".flyway_schema_history WHERE version='17' AND success",Integer.class)).isOne();
            assertThat(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns WHERE table_schema=? AND table_name='projects' AND column_name='owner_user_id'",String.class,schema)).isEqualTo("YES");

            UUID creator=UUID.randomUUID();
            try(Connection connection=java.sql.DriverManager.getConnection(url,user,password)) {
                connection.setSchema(schema);
                insertUser(connection,creator);
                try(var statement=connection.createStatement()) {
                    for(String status:List.of("PENDING_SETUP","CANCELLED")) {
                        UUID project=UUID.randomUUID();
                        statement.execute("INSERT INTO projects(id,creator_user_id,owner_user_id,name,status) VALUES ('"+project+"','"+creator+"',NULL,'Ownerless "+status+"','"+status+"')");
                    }
                    for(String status:List.of("ACTIVE","ARCHIVED")) {
                        UUID project=UUID.randomUUID();
                        assertThatThrownBy(()->statement.execute("INSERT INTO projects(id,creator_user_id,owner_user_id,name,status) VALUES ('"+project+"','"+creator+"',NULL,'Invalid "+status+"','"+status+"')"))
                                .isInstanceOf(SQLException.class);
                    }
                }
            }
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".projects WHERE owner_user_id IS NULL",Integer.class)).isEqualTo(2);

            UUID invalidProject=UUID.randomUUID();
            try(Connection connection=java.sql.DriverManager.getConnection(url,user,password)) {
                connection.setSchema(schema);
                connection.setAutoCommit(false);
                try(var statement=connection.createStatement()) {
                    statement.execute("INSERT INTO projects(id,creator_user_id,owner_user_id,name,status) VALUES ('"+invalidProject+"','"+creator+"','"+creator+"','Missing manager','ACTIVE')");
                    assertThatThrownBy(connection::commit).isInstanceOf(SQLException.class);
                    connection.rollback();
                }
            }
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".projects WHERE id=?",Integer.class,invalidProject)).isZero();
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE");
        }
    }

    private static void insertUser(Connection connection,UUID id) throws SQLException {
        try(PreparedStatement insert=connection.prepareStatement(
                "INSERT INTO users(id,first_name,last_name,email,phone_number,password_hash,status) VALUES (?, 'Synthetic','Lifecycle',?,'+254712345678','synthetic','ACTIVE')")) {
            insert.setObject(1,id);
            insert.setString(2,id+"@example.invalid");
            insert.executeUpdate();
        }
    }
}
