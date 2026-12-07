package com.eclectics.worksync.projects.controller;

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
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"debug=false","logging.level.org.springframework=WARN"})
@AutoConfigureMockMvc @ActiveProfiles("test")
class AdminProjectDirectoryIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserService users;
    @Autowired ProjectService creation;
    @Autowired ProjectTeamService teams;
    @Autowired JwtService jwt;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
    @MockitoBean JavaMailSender sender;
    UserResponse admin,owner,member;
    UUID first,second;
    @BeforeEach void setup(){
        cleanup();admin=fixture(SystemRole.ADMIN);owner=fixture(SystemRole.USER);member=fixture(SystemRole.USER);
        users.updatePermissions(admin.id(),owner.id(),new UpdatePermissionsRequest(List.of(OrganizationPermission.PROJECT_CREATE)));
        first=creation.createProject(owner.id(),new CreateProjectRequest("Directory private one","Private brief",null,null,null,null,null,null)).id();
        second=creation.createProject(owner.id(),new CreateProjectRequest("Directory private two",null,null,null,null,null,null,null)).id();
        teams.addMember(first,owner.id(),new AddProjectMemberRequest(member.id(),ProjectRole.MEMBER,ProjectResponsibility.DEVELOPER));
        jdbc.update("update projects set status='ARCHIVED' where id=?",second);
    }
    @AfterEach void cleanup(){
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(t -> {
        for(String table:List.of("project_milestones","work_item_history","bug_verifications","bug_details","work_item_links","work_items","organization_permissions","project_members","projects","refresh_tokens","password_reset_tokens","users"))jdbc.update("DELETE FROM "+table);
        });
    }
    UserResponse fixture(SystemRole role){var u=users.createPendingUser(new CreateUserCommand("Directory","User",UUID.randomUUID()+"@example.invalid","+254712345678","fixture-hash"));jdbc.update("update users set role=?,status='ACTIVE' where id=?",role.name(),u.id());return users.getUserById(u.id());}
    String token(UserResponse actor){return "Bearer "+jwt.generateToken(actor.id().toString(),actor.email(),"ADMIN","ACTIVE",Set.of("PROJECT_CREATE"));}
    @Test void adminWithoutMembershipSeesOnlyMetadata() throws Exception {
        var response=mvc.perform(get("/api/v1/admin/projects").header("Authorization",token(admin))).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.content.length()").value(2)).andReturn();
        var json=new com.fasterxml.jackson.databind.ObjectMapper().readTree(response.getResponse().getContentAsString());
        for(var row:json.get("content")){var fields=new HashSet<String>();row.fieldNames().forEachRemaining(fields::add);assertThat(fields).containsExactlyInAnyOrder("id","name","status","ownerDisplayName","createdAt","membershipCount");assertThat(row.get("ownerDisplayName").asText()).isEqualTo("Directory User");}
        assertThat(response.getResponse().getContentAsString()).doesNotContain("Private brief","email","permissions","configuration","responsibility");
        mvc.perform(get("/api/v1/projects/"+first).header("Authorization",token(admin))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/projects").header("Authorization",token(admin))).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }
    @Test void databasePaginationStatusCountsAndBoundary() throws Exception {
        mvc.perform(get("/api/v1/admin/projects?status=ACTIVE&size=1").header("Authorization",token(admin))).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].membershipCount").value(2));
        mvc.perform(get("/api/v1/admin/projects?size=1&page=1").header("Authorization",token(admin))).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.content.length()").value(1));
        mvc.perform(get("/api/v1/admin/projects?size=1&page=2147483647").header("Authorization",token(admin))).andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(0));
    }
    @ParameterizedTest @ValueSource(strings={"page=-1","size=0","size=101","page=2147483647&size=100","status=UNKNOWN","search=private","size=1&size=2"})
    void invalidFiltersAreSafe400(String query) throws Exception {mvc.perform(get("/api/v1/admin/projects?"+query).header("Authorization",token(admin))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PROJECT_REQUEST"));}
    @Test void creatorAndParticipantDeniedDespiteForgedRoleClaims() throws Exception {
        for(var actor:List.of(owner,member))mvc.perform(get("/api/v1/admin/projects").header("Authorization",token(actor))).andExpect(status().isForbidden());
    }
    @Test void staleAdminRoleOrInactiveAccountDenied() throws Exception {
        String bearer=token(admin);jdbc.update("update users set role='USER' where id=?",admin.id());mvc.perform(get("/api/v1/admin/projects").header("Authorization",bearer)).andExpect(status().isForbidden());
        jdbc.update("update users set role='ADMIN',status='BLOCKED' where id=?",admin.id());mvc.perform(get("/api/v1/admin/projects").header("Authorization",bearer)).andExpect(status().isUnauthorized());
    }
    @Test void authenticationRequired() throws Exception {mvc.perform(get("/api/v1/admin/projects")).andExpect(status().isUnauthorized());}
}
