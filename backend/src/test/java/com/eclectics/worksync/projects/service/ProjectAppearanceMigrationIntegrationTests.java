package com.eclectics.worksync.projects.service;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import java.sql.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
@SpringBootTest @ActiveProfiles("test")
class ProjectAppearanceMigrationIntegrationTests {
 @Value("${spring.datasource.url}") String url;
 @Value("${spring.datasource.username}") String user;
 @Value("${spring.datasource.password}") String password;
 @Autowired JdbcTemplate jdbc;
 Flyway flyway(String schema,String target){var c=Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema);if(target!=null)c.target(target);return c.load();}
 @Test void populatedV13ToV14PreservesSavedChoicesAndMemberships() throws Exception {
  String schema="appearance_"+UUID.randomUUID().toString().replace("-","");
  try {
   flyway(schema,"13").migrate();UUID owner=UUID.randomUUID(),member=UUID.randomUUID(),project=UUID.randomUUID();
   try(var c=DriverManager.getConnection(url,user,password);var sql=c.createStatement()){
    c.setAutoCommit(false);sql.execute("SET search_path TO "+schema);
    for(var id:List.of(owner,member))sql.execute("INSERT INTO users(id,first_name,last_name,email,password_hash,phone_number,role,status) VALUES ('"+id+"','Migration','User','"+id+"@example.invalid','fixture-hash','+254712345678','USER','ACTIVE')");
    sql.execute("INSERT INTO projects(id,creator_user_id,owner_user_id,name,status) VALUES ('"+project+"','"+owner+"','"+owner+"','Preserved archived project','ARCHIVED')");
    sql.execute("INSERT INTO project_members(project_id,user_id,role,responsibility) VALUES ('"+project+"','"+owner+"','MANAGER',NULL),('"+project+"','"+member+"','MEMBER','DEVELOPER')");
    sql.execute("INSERT INTO project_workspace_preferences(project_id,user_id,preferred_view,landing_page,filter_type,filter_status,filter_assigned_to_me,sort,group_by) VALUES ('"+project+"','"+member+"','BOARD','DEVELOPMENT_OVERVIEW','TASK','TODO',true,'PRIORITY_DESC','ASSIGNEE')");c.commit();
   }
   var old=jdbc.queryForMap("select * from "+schema+".project_workspace_preferences");
   var projects=jdbc.queryForList("select * from "+schema+".projects");var memberships=jdbc.queryForList("select * from "+schema+".project_members");var history=jdbc.queryForList("select * from "+schema+".flyway_schema_history order by installed_rank");
   var migrated=flyway(schema,"14");assertThat(migrated.migrate().migrationsExecuted).isOne();migrated.validate();
   var current=jdbc.queryForMap("select * from "+schema+".project_workspace_preferences");assertThat(current.remove("card_palette")).isEqualTo("DEFAULT");assertThat(current.remove("density")).isEqualTo("COMPACT");assertThat(current).isEqualTo(old);
   assertThat(jdbc.queryForList("select * from "+schema+".projects")).isEqualTo(projects);assertThat(jdbc.queryForList("select * from "+schema+".project_members")).isEqualTo(memberships);
   assertThat(jdbc.queryForList("select * from "+schema+".flyway_schema_history where version is distinct from '14' order by installed_rank")).isEqualTo(history);
   assertThatThrownBy(()->jdbc.update("update "+schema+".project_workspace_preferences set card_palette='INVALID'")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
   assertThatThrownBy(()->jdbc.update("update "+schema+".project_workspace_preferences set density=null")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
   var beforePlain=jdbc.queryForMap("select * from "+schema+".project_workspace_preferences");
   var plainMigration=flyway(schema,"15");assertThat(plainMigration.migrate().migrationsExecuted).isOne();plainMigration.validate();
   assertThat(jdbc.queryForMap("select * from "+schema+".project_workspace_preferences")).isEqualTo(beforePlain);
   jdbc.update("update "+schema+".project_workspace_preferences set card_palette='PLAIN'");
   assertThat(jdbc.queryForObject("select card_palette from "+schema+".project_workspace_preferences",String.class)).isEqualTo("PLAIN");

  }finally{jdbc.execute("drop schema if exists "+schema+" cascade");}
 }
 @Test void freshSchemaIncludesAppearanceWithoutCreatingPreferences(){String schema="fresh_appearance_"+UUID.randomUUID().toString().replace("-","");try{var f=flyway(schema,"14");f.migrate();f.validate();assertThat(jdbc.queryForObject("select count(*) from "+schema+".project_workspace_preferences",Integer.class)).isZero();assertThat(jdbc.queryForObject("select count(*) from "+schema+".flyway_schema_history where version='14' and success",Integer.class)).isOne();}finally{jdbc.execute("drop schema if exists "+schema+" cascade");}}

 @Test void v15AddsPlainWithoutChangingExistingRows() throws Exception {
  String schema="plain_"+UUID.randomUUID().toString().replace("-","");
  try{var old=flyway(schema,"14");old.migrate();var before=jdbc.queryForList("select * from "+schema+".project_workspace_preferences");var next=flyway(schema,"15");assertThat(next.migrate().migrationsExecuted).isOne();next.validate();assertThat(jdbc.queryForList("select * from "+schema+".project_workspace_preferences")).isEqualTo(before);assertThat(jdbc.queryForObject("select pg_get_constraintdef(oid) from pg_constraint where connamespace=(select oid from pg_namespace where nspname=?) and conname='ck_preference_card_palette'",String.class,schema)).contains("PLAIN");}finally{jdbc.execute("drop schema if exists "+schema+" cascade");}
 }
}
