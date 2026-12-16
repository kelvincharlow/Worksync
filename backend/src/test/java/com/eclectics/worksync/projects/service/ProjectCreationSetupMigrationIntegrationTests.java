package com.eclectics.worksync.projects.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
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

@SpringBootTest(properties = {"debug=false", "logging.level.org.springframework=WARN"})
@ActiveProfiles("test")
class ProjectCreationSetupMigrationIntegrationTests {
    @Autowired JdbcTemplate jdbc;
    @Value("${spring.datasource.url}") String url;
    @Value("${spring.datasource.username}") String user;
    @Value("${spring.datasource.password}") String password;
    @MockitoBean JavaMailSender sender;

    private Flyway flyway(String schema, String target) {
        return Flyway.configure().dataSource(url, user, password).schemas(schema).defaultSchema(schema)
                .target(target).load();
    }

    private Map<String, String> fingerprints(String schema, Set<String> tables) {
        Map<String, String> result = new TreeMap<>();
        for (String table : tables) {
            result.put(table, jdbc.queryForObject("""
                    SELECT md5(coalesce(string_agg(row_hash,'' ORDER BY row_hash),''))
                    FROM (SELECT md5(to_jsonb(row_data)::text) AS row_hash FROM %s.%s row_data) rows
                    """.formatted(schema, table), String.class));
        }
        return result;
    }

    @Test
    void populatedV17ToV18PreservesAllExistingRowsAndMigrationHistory() throws Exception {
        String schema = "creation_populated_" + UUID.randomUUID().toString().replace("-", "");
        try {
            flyway(schema, "17").migrate();
            UUID owner = UUID.randomUUID();
            UUID project = UUID.randomUUID();
            UUID task = UUID.randomUUID();
            try (Connection connection = java.sql.DriverManager.getConnection(url, user, password)) {
                connection.setSchema(schema);
                connection.setAutoCommit(false);
                insertUser(connection, owner);
                try (var statement = connection.createStatement()) {
                    statement.execute("""
                            INSERT INTO projects(id,creator_user_id,owner_user_id,name,status)
                            VALUES ('%s','%s','%s','Existing project','ACTIVE')
                            """.formatted(project, owner, owner));
                    statement.execute("""
                            INSERT INTO project_members(project_id,user_id,role,responsibility)
                            VALUES ('%s','%s','MANAGER',NULL)
                            """.formatted(project, owner));
                    statement.execute("""
                            INSERT INTO work_items(id,project_id,type,title,status,creator_id)
                            VALUES ('%s','%s','TASK','Existing task','TODO','%s')
                            """.formatted(task, project, owner));
                    statement.execute("""
                            INSERT INTO authorization_governance_audit(
                                project_id,actor_id,event,target,before_value,after_value,reason)
                            VALUES ('%s','%s','P3_PRESERVATION_TEST','project','{}','{}','preserve')
                            """.formatted(project, owner));
                }
                connection.commit();
            }

            Set<String> existingTables = new HashSet<>(jdbc.queryForList("""
                    SELECT tablename FROM pg_tables
                    WHERE schemaname=? AND tablename<>'flyway_schema_history'
                    """, String.class, schema));
            Map<String, String> before = fingerprints(schema, existingTables);
            List<Map<String, Object>> oldHistory = jdbc.queryForList(
                    "SELECT * FROM " + schema + ".flyway_schema_history ORDER BY installed_rank");

            Flyway next = flyway(schema, "18");
            assertThat(next.migrate().migrationsExecuted).isOne();
            next.validate();

            assertThat(fingerprints(schema, existingTables)).isEqualTo(before);
            assertThat(jdbc.queryForList("SELECT * FROM " + schema
                    + ".flyway_schema_history WHERE version IS DISTINCT FROM '18' ORDER BY installed_rank"))
                    .isEqualTo(oldHistory);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".projects WHERE id=?",
                    Integer.class, project)).isOne();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".work_items WHERE id=?",
                    Integer.class, task)).isOne();
            assertThat(next.migrate().migrationsExecuted).isZero();
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    @Test
    void freshV18CreatesAdditiveAuthorizationAndSetupSchema() throws Exception {
        String schema = "creation_fresh_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway migration = flyway(schema, "18");
            assertThat(migration.migrate().migrationsExecuted).isEqualTo(17);
            migration.validate();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema
                    + ".flyway_schema_history WHERE version='18' AND success", Integer.class)).isOne();
            assertThat(jdbc.queryForList("""
                    SELECT tablename FROM pg_tables WHERE schemaname=?
                    AND tablename IN ('project_creation_authorizations','project_setup_states',
                        'project_creation_idempotency','project_creation_authorization_idempotency')
                    """, String.class, schema)).containsExactlyInAnyOrder(
                    "project_creation_authorizations", "project_setup_states",
                    "project_creation_idempotency", "project_creation_authorization_idempotency");

            UUID creator = UUID.randomUUID();
            UUID authorization = UUID.randomUUID();
            UUID project = UUID.randomUUID();
            try (Connection connection = java.sql.DriverManager.getConnection(url, user, password)) {
                connection.setSchema(schema);
                connection.setAutoCommit(false);
                insertUser(connection, creator);
                try (var statement = connection.createStatement()) {
                    statement.execute("""
                            INSERT INTO project_creation_authorizations(id,user_id,issued_by,mode,extent,expires_at)
                            VALUES ('%s','%s','%s','ONE_TIME','FULL_SETUP',CURRENT_TIMESTAMP+INTERVAL '1 day')
                            """.formatted(authorization, creator, creator));
                    statement.execute("""
                            INSERT INTO projects(id,creator_user_id,owner_user_id,name,status)
                            VALUES ('%s','%s',NULL,'Ownerless pending','PENDING_SETUP')
                            """.formatted(project, creator));
                    statement.execute("""
                            INSERT INTO project_setup_states(project_id,creation_authorization_id,creation_mode,
                                operator_user_id,assignment_generation,setup_revision)
                            VALUES ('%s','%s','FULL_SETUP','%s',1,1)
                            """.formatted(project, authorization, creator));
                }
                connection.commit();
            }
            assertThat(jdbc.queryForObject("SELECT status FROM " + schema + ".projects WHERE id=?",
                    String.class, project)).isEqualTo("PENDING_SETUP");
            assertThat(jdbc.queryForObject("SELECT owner_user_id FROM " + schema + ".projects WHERE id=?",
                    UUID.class, project)).isNull();
            assertThat(jdbc.queryForObject("SELECT methodology_confirmed FROM " + schema
                    + ".project_setup_states WHERE project_id=?", Boolean.class, project)).isFalse();
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    private static void insertUser(Connection connection, UUID id) throws Exception {
        try (PreparedStatement insert = connection.prepareStatement("""
                INSERT INTO users(id,first_name,last_name,email,phone_number,password_hash,role,status)
                VALUES (?,'Synthetic','P4',?,'+254712345678','synthetic','USER','ACTIVE')
                """)) {
            insert.setObject(1, id);
            insert.setString(2, id + "@example.invalid");
            insert.executeUpdate();
        }
    }
}
