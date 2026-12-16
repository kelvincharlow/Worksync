package com.eclectics.worksync.projects.controller;

import com.eclectics.worksync.auth.service.JwtService;
import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.exception.ProjectCreationSetupException;
import com.eclectics.worksync.projects.exception.ProjectNotActiveException;
import com.eclectics.worksync.projects.service.ProjectAccessService;
import com.eclectics.worksync.projects.service.ProjectCreationSetupService;
import com.eclectics.worksync.users.dto.CreateUserCommand;
import com.eclectics.worksync.users.dto.UpdatePermissionsRequest;
import com.eclectics.worksync.users.dto.UserResponse;
import com.eclectics.worksync.users.entity.AccountStatus;
import com.eclectics.worksync.users.entity.OrganizationPermission;
import com.eclectics.worksync.users.entity.SystemRole;
import com.eclectics.worksync.users.service.UserService;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"debug=false", "logging.level.org.springframework=WARN"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProjectCreationIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserService users;
    @Autowired JwtService jwt;
    @Autowired ProjectCreationSetupService setup;
    @Autowired ProjectAccessService access;
    @Autowired PlatformTransactionManager transactionManager;
    @MockitoBean JavaMailSender sender;

    @BeforeEach
    @AfterEach
    void cleanup() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            for (String table : List.of("project_creation_idempotency", "project_setup_states",
                    "project_creation_authorization_idempotency", "project_creation_authorizations",
                    "bug_verifications", "bug_details", "work_item_history", "work_item_links", "work_items",
                    "authorization_bundle_assignments", "authorization_policy_grants",
                    "authorization_administration_grants", "authorization_policies",
                    "project_workspace_preferences", "project_milestones",
                    "project_enabled_views", "project_enabled_work_types", "project_members",
                    "projects", "organization_permissions", "refresh_tokens", "password_reset_tokens", "users")) {
                jdbc.update("DELETE FROM " + table);
            }
        });
    }

    private UserResponse fixture(SystemRole role, AccountStatus status) {
        UserResponse user = users.createPendingUser(new CreateUserCommand("Test", "User",
                UUID.randomUUID() + "@example.com", "+254712345678", "fixture-hash"));
        jdbc.update("UPDATE users SET role=?,status=? WHERE id=?", role.name(), status.name(), user.id());
        return users.getUserById(user.id());
    }

    private String bearer(UserResponse user) {
        return "Bearer " + jwt.generateToken(user.id().toString(), user.email(),
                "ADMIN", "ACTIVE", Set.of("PROJECT_CREATE"));
    }

    private UUID issue(UserResponse admin, UserResponse recipient, String mode, String extent) throws Exception {
        String result = issueAction(admin, recipient, UUID.randomUUID(), mode, extent,
                Instant.now().plusSeconds(3600)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(result).get("id").asString().transform(UUID::fromString);
    }

    private ResultActions issueAction(UserResponse admin, UserResponse recipient, UUID key,
            String mode, String extent, Instant expiresAt) throws Exception {
        String body = """
                {"mode":"%s","extent":"%s","expiresAt":"%s","reason":"P4 integration test"}
                """.formatted(mode, extent, expiresAt);
        return mvc.perform(post("/api/v1/admin/users/{userId}/project-creation-authorizations", recipient.id())
                        .header("Authorization", bearer(admin))
                        .header("Idempotency-Key", key)
                        .contentType("application/json").content(body))
                ;
    }

    private ResultActions create(UserResponse actor, UUID authorization,
            UUID key, String name) throws Exception {
        return mvc.perform(post("/api/v1/projects")
                        .header("Authorization", bearer(actor))
                        .header("Idempotency-Key", key)
                        .contentType("application/json")
                        .content("""
                                {"creationAuthorizationId":"%s","name":"%s"}
                                """.formatted(authorization, name)));
    }

    private UUID projectId(String receipt) throws Exception {
        return tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(receipt).get("projectId").asString().transform(UUID::fromString);
    }

    @Test
    void receiptReflectsTerminalStateWithoutChangingOriginalIdempotentCreationResult() throws Exception {
        UserResponse admin = fixture(SystemRole.ADMIN, AccountStatus.ACTIVE);
        UserResponse creator = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UUID grant = issue(admin, creator, "ONE_TIME", "LIMITED_CREATION");
        UUID key = UUID.randomUUID();
        String original = create(creator, grant, key, "Terminal receipt").andReturn().getResponse().getContentAsString();
        UUID project = projectId(original);
        mvc.perform(post("/api/v1/projects/{projectId}/setup/cancellation", project)
                .header("Authorization", bearer(admin)).header("If-Match", "\"1\"")
                .contentType("application/json").content("{\"reason\":\"Receipt regression\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/projects/{projectId}/creation-receipt", project)
                .header("Authorization", bearer(creator)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.operatorAssignment").value("EXPIRED"))
                .andExpect(jsonPath("$.permittedNextAction").value("NONE"))
                .andExpect(jsonPath("$.setupRevision").value(2));
        create(creator, grant, key, "Terminal receipt").andExpect(status().isOk())
                .andExpect(content().json(original));
    }

    @Test
    void ownerWhoIsAlsoSetupOperatorRetainsIndependentGovernanceActions() throws Exception {
        UserResponse admin = fixture(SystemRole.ADMIN, AccountStatus.ACTIVE);
        UserResponse operator = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UserResponse owner = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UUID grant = issue(admin, operator, "ONE_TIME", "FULL_SETUP");
        UUID project = projectId(create(operator, grant, UUID.randomUUID(), "Combined authorities")
                .andReturn().getResponse().getContentAsString());
        mvc.perform(post("/api/v1/projects/{projectId}/setup/members", project)
                .header("Authorization", bearer(operator)).header("If-Match", "\"1\"")
                .contentType("application/json").content("{\"userId\":\""+owner.id()+"\",\"role\":\"MANAGER\"}"))
                .andExpect(status().isCreated());
        mvc.perform(put("/api/v1/admin/projects/{projectId}/owner", project)
                .header("Authorization", bearer(admin)).contentType("application/json")
                .content("{\"newOwnerUserId\":\""+owner.id()+"\",\"reason\":\"Approved Administrator Owner appointment\"}"))
                .andExpect(status().isOk());
        mvc.perform(put("/api/v1/projects/{projectId}/setup/operator", project)
                .header("Authorization", bearer(admin)).header("If-Match", "\"3\"")
                .contentType("application/json").content("{\"userId\":\""+owner.id()+"\",\"reason\":\"Owner operates setup\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/projects/{projectId}/setup", project).header("Authorization", bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowedActions", org.hamcrest.Matchers.hasItems("UPDATE_BASICS", "ASSIGN_OPERATOR", "CANCEL_SETUP")));
    }

    @Test
    void fullSetupCreatesOwnerlessPendingProjectWithoutMembershipOrConfirmedMethodology() throws Exception {
        UserResponse admin = fixture(SystemRole.ADMIN, AccountStatus.ACTIVE);
        UserResponse creator = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UUID grant = issue(admin, creator, "ONE_TIME", "FULL_SETUP");

        String receipt = create(creator, grant, UUID.randomUUID(), "Pending").andReturn().getResponse().getContentAsString();
        UUID projectId = projectId(receipt);

        assertThat(jdbc.queryForObject("SELECT status FROM projects WHERE id=?", String.class, projectId))
                .isEqualTo("PENDING_SETUP");
        assertThat(jdbc.queryForObject("SELECT creator_user_id FROM projects WHERE id=?", UUID.class, projectId))
                .isEqualTo(creator.id());
        assertThat(jdbc.queryForObject("SELECT owner_user_id FROM projects WHERE id=?", UUID.class, projectId))
                .isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM project_members WHERE project_id=?",
                Integer.class, projectId)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT operator_user_id FROM project_setup_states WHERE project_id=?
                """, UUID.class, projectId)).isEqualTo(creator.id());
        assertThat(jdbc.queryForObject("""
                SELECT methodology_confirmed FROM project_setup_states WHERE project_id=?
                """, Boolean.class, projectId)).isFalse();
        assertThat(jdbc.queryForObject("""
                SELECT consumed_project_id FROM project_creation_authorizations WHERE id=?
                """, UUID.class, grant)).isEqualTo(projectId);
        assertThat(receipt).contains("\"status\":\"PENDING_SETUP\"", "\"setupRevision\":1",
                "\"operatorAssignment\":\"ASSIGNED_TO_CREATOR\"", "\"ownerAssignment\":\"AWAITING_ADMIN\"");
    }

    @Test
    void limitedCreationWaitsForAdminAndDoesNotGrantCreatorSetupAccess() throws Exception {
        UserResponse admin = fixture(SystemRole.ADMIN, AccountStatus.ACTIVE);
        UserResponse creator = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UUID grant = issue(admin, creator, "ONGOING", "LIMITED_CREATION");
        UUID project = projectId(create(creator, grant, UUID.randomUUID(), "Limited")
                .andReturn().getResponse().getContentAsString());

        assertThat(jdbc.queryForObject("SELECT operator_user_id FROM project_setup_states WHERE project_id=?",
                UUID.class, project)).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM project_members WHERE project_id=?",
                Integer.class, project)).isZero();
        mvc.perform(get("/api/v1/projects/{projectId}/setup", project)
                        .header("Authorization", bearer(creator)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/projects/setup-assignments").header("Authorization", bearer(creator)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void legacyProjectCreateGrantDoesNotAuthorizeTheNewCreationFlow() throws Exception {
        UserResponse admin = fixture(SystemRole.ADMIN, AccountStatus.ACTIVE);
        UserResponse creator = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        users.updatePermissions(admin.id(), creator.id(),
                new UpdatePermissionsRequest(List.of(OrganizationPermission.PROJECT_CREATE)));

        mvc.perform(post("/api/v1/projects").header("Authorization", bearer(creator))
                        .header("Idempotency-Key", UUID.randomUUID()).contentType("application/json")
                        .content("""
                                {"creationAuthorizationId":"%s","name":"Denied"}
                                """.formatted(UUID.randomUUID())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CREATION_AUTHORIZATION_NOT_FOUND"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM projects", Integer.class)).isZero();
    }

    @Test
    void projectCreationIdempotencyReplaysTheSafeReceiptAndRejectsChangedPayload() throws Exception {
        UserResponse admin = fixture(SystemRole.ADMIN, AccountStatus.ACTIVE);
        UserResponse creator = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UUID grant = issue(admin, creator, "ONE_TIME", "FULL_SETUP");
        UUID key = UUID.randomUUID();

        var first = create(creator, grant, key, "Replay")
                .andExpect(status().isCreated()).andReturn();
        var replay = create(creator, grant, key, "Replay")
                .andExpect(status().isOk()).andExpect(header().string("Idempotency-Replayed", "true"))
                .andReturn();
        assertThat(replay.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        create(creator, grant, key, "Different").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED_WITH_DIFFERENT_REQUEST"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM projects", Integer.class)).isOne();
    }

    @Test
    void authorizationIssuanceIdempotencyReplaysAndRejectsDifferentPayload() throws Exception {
        UserResponse admin = fixture(SystemRole.ADMIN, AccountStatus.ACTIVE);
        UserResponse recipient = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UUID key = UUID.randomUUID();
        Instant expiry = Instant.now().plusSeconds(3600);

        var first = issueAction(admin, recipient, key, "ONGOING", "FULL_SETUP", expiry)
                .andExpect(status().isCreated()).andReturn();
        var replay = issueAction(admin, recipient, key, "ONGOING", "FULL_SETUP", expiry)
                .andExpect(status().isOk()).andExpect(header().string("Idempotency-Replayed", "true"))
                .andReturn();
        assertThat(replay.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        issueAction(admin, recipient, key, "ONE_TIME", "FULL_SETUP", expiry)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED_WITH_DIFFERENT_REQUEST"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM project_creation_authorizations", Integer.class)).isOne();
    }

    @Test
    void authorizationIssuanceReplayReturnsOriginalResultAfterExpiryAndRecipientDeactivation() throws Exception {
        UserResponse admin = fixture(SystemRole.ADMIN, AccountStatus.ACTIVE);
        UserResponse recipient = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UUID key = UUID.randomUUID();
        Instant expiry = Instant.now().plusSeconds(2);

        var first = issueAction(admin, recipient, key, "ONGOING", "LIMITED_CREATION", expiry)
                .andExpect(status().isCreated()).andReturn();
        Thread.sleep(2200);
        jdbc.update("UPDATE users SET status='BLOCKED' WHERE id=?", recipient.id());

        var replay = issueAction(admin, recipient, key, "ONGOING", "LIMITED_CREATION", expiry)
                .andExpect(status().isOk()).andExpect(header().string("Idempotency-Replayed", "true"))
                .andReturn();
        assertThat(replay.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        issueAction(admin, recipient, UUID.randomUUID(), "ONGOING", "LIMITED_CREATION",
                Instant.now().minusSeconds(1))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CREATION_AUTHORIZATION_REQUEST"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM project_creation_authorizations",
                Integer.class)).isOne();
    }

    @Test
    void revokedAuthorizationCannotCreateAndRequiresCurrentRevision() throws Exception {
        UserResponse admin = fixture(SystemRole.ADMIN, AccountStatus.ACTIVE);
        UserResponse creator = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UUID grant = issue(admin, creator, "ONE_TIME", "FULL_SETUP");

        mvc.perform(patch("/api/v1/admin/project-creation-authorizations/{id}", grant)
                        .header("Authorization", bearer(admin)).header("If-Match", "\"1\"")
                        .contentType("application/json").content("{\"revoked\":true,\"reason\":\"Revoked\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REVOKED"))
                .andExpect(header().string("ETag", "\"2\""));
        mvc.perform(patch("/api/v1/admin/project-creation-authorizations/{id}", grant)
                        .header("Authorization", bearer(admin)).header("If-Match", "\"1\"")
                        .contentType("application/json").content("{\"revoked\":true,\"reason\":\"Stale\"}"))
                .andExpect(status().isPreconditionFailed());
        create(creator, grant, UUID.randomUUID(), "Revoked")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CREATION_AUTHORIZATION_UNAVAILABLE"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM projects", Integer.class)).isZero();
    }

    @Test
    void oneTimeAuthorizationCanBeConsumedByOnlyOneConcurrentCreation() throws Exception {
        UserResponse admin = fixture(SystemRole.ADMIN, AccountStatus.ACTIVE);
        UserResponse creator = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UUID grant = issue(admin, creator, "ONE_TIME", "FULL_SETUP");
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(() -> createDirect(start, creator.id(), grant, UUID.randomUUID(), "Concurrent A"));
            var two = pool.submit(() -> createDirect(start, creator.id(), grant, UUID.randomUUID(), "Concurrent B"));
            start.countDown();
            List<Object> results = List.of(one.get(15, TimeUnit.SECONDS), two.get(15, TimeUnit.SECONDS));
            assertThat(results.stream().filter(ProjectCreationSetupService.CreationResult.class::isInstance)).hasSize(1);
            assertThat(results.stream().filter(ProjectCreationSetupException.class::isInstance)).hasSize(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM projects", Integer.class)).isOne();
        }
    }

    private Object createDirect(CountDownLatch start, UUID actor, UUID grant, UUID key, String name) {
        try {
            assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
            return setup.createPending(actor, key,
                    new CreatePendingProjectRequest(grant, name, null, null, null, null, null, null, null));
        } catch (ProjectCreationSetupException expected) {
            return expected;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    @Test
    void setupOperatorCannotSelfPromoteAndManagerLimitIsMonotonic() throws Exception {
        UserResponse admin = fixture(SystemRole.ADMIN, AccountStatus.ACTIVE);
        UserResponse operator = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UserResponse managerOne = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UserResponse managerTwo = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UUID grant = issue(admin, operator, "ONE_TIME", "FULL_SETUP");
        UUID project = projectId(create(operator, grant, UUID.randomUUID(), "Limited managers")
                .andReturn().getResponse().getContentAsString());

        mvc.perform(patch("/api/v1/admin/projects/{projectId}/setup-policy", project)
                        .header("Authorization", bearer(admin)).header("If-Match", "\"1\"")
                        .contentType("application/json")
                        .content("""
                                {"ownerMayReassignOperator":true,"managerAppointmentLimit":1,"reason":"Limit test"}
                                """))
                .andExpect(status().isOk()).andExpect(header().string("ETag", "\"2\""));

        mvc.perform(post("/api/v1/projects/{projectId}/setup/members", project)
                        .header("Authorization", bearer(operator)).header("If-Match", "\"2\"")
                        .contentType("application/json")
                        .content("""
                                {"userId":"%s","role":"MANAGER"}
                                """.formatted(operator.id())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SETUP_SELF_PROMOTION_FORBIDDEN"));
        mvc.perform(post("/api/v1/projects/{projectId}/setup/members", project)
                        .header("Authorization", bearer(operator)).header("If-Match", "\"2\"")
                        .contentType("application/json")
                        .content("""
                                {"userId":"%s","role":"MANAGER"}
                                """.formatted(managerOne.id())))
                .andExpect(status().isCreated()).andExpect(header().string("ETag", "\"3\""));
        mvc.perform(post("/api/v1/projects/{projectId}/setup/members", project)
                        .header("Authorization", bearer(operator)).header("If-Match", "\"3\"")
                        .contentType("application/json")
                        .content("""
                                {"userId":"%s","role":"MANAGER"}
                                """.formatted(managerTwo.id())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SETUP_MANAGER_APPOINTMENT_LIMIT_REACHED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM project_members WHERE project_id=?",
                Integer.class, project)).isOne();
        assertThat(jdbc.queryForObject("SELECT manager_appointments_used FROM project_setup_states WHERE project_id=?",
                Integer.class, project)).isOne();
    }

    @Test
    void setupOperatorMayExplicitlyAssignThemselfMemberOrViewerParticipation() throws Exception {
        UserResponse admin = fixture(SystemRole.ADMIN, AccountStatus.ACTIVE);
        UserResponse operator = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UUID grant = issue(admin, operator, "ONGOING", "FULL_SETUP");
        UUID memberProject = projectId(create(operator, grant, UUID.randomUUID(), "Self member")
                .andReturn().getResponse().getContentAsString());
        UUID viewerProject = projectId(create(operator, grant, UUID.randomUUID(), "Self viewer")
                .andReturn().getResponse().getContentAsString());

        mvc.perform(post("/api/v1/projects/{projectId}/setup/members", memberProject)
                        .header("Authorization", bearer(operator)).header("If-Match", "\"1\"")
                        .contentType("application/json")
                        .content("""
                                {"userId":"%s","role":"MEMBER","responsibility":"DEVELOPER"}
                                """.formatted(operator.id())))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("MEMBER"));
        mvc.perform(post("/api/v1/projects/{projectId}/setup/members", viewerProject)
                        .header("Authorization", bearer(operator)).header("If-Match", "\"1\"")
                        .contentType("application/json")
                        .content("""
                                {"userId":"%s","role":"VIEWER"}
                                """.formatted(operator.id())))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("VIEWER"));

        assertThat(jdbc.queryForObject("""
                SELECT responsibility FROM project_members WHERE project_id=? AND user_id=?
                """, String.class, memberProject, operator.id())).isEqualTo("DEVELOPER");
        assertThat(jdbc.queryForObject("""
                SELECT role FROM project_members WHERE project_id=? AND user_id=?
                """, String.class, viewerProject, operator.id())).isEqualTo("VIEWER");
    }

    @Test
    void limitedOperatorAssignmentCanBeReassignedAndInvalidatesPreviousOperator() throws Exception {
        UserResponse admin = fixture(SystemRole.ADMIN, AccountStatus.ACTIVE);
        UserResponse creator = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UserResponse operatorOne = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UserResponse operatorTwo = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UUID grant = issue(admin, creator, "ONGOING", "LIMITED_CREATION");
        UUID project = projectId(create(creator, grant, UUID.randomUUID(), "Delegated")
                .andReturn().getResponse().getContentAsString());

        mvc.perform(put("/api/v1/projects/{projectId}/setup/operator", project)
                        .header("Authorization", bearer(admin)).header("If-Match", "\"1\"")
                        .contentType("application/json")
                        .content("""
                                {"userId":"%s","reason":"Initial assignment"}
                                """.formatted(operatorOne.id())))
                .andExpect(status().isOk()).andExpect(header().string("ETag", "\"2\""));
        mvc.perform(put("/api/v1/projects/{projectId}/setup/operator", project)
                        .header("Authorization", bearer(admin)).header("If-Match", "\"2\"")
                        .contentType("application/json")
                        .content("""
                                {"userId":"%s","reason":"Reassignment"}
                                """.formatted(operatorTwo.id())))
                .andExpect(status().isOk()).andExpect(header().string("ETag", "\"3\""));
        mvc.perform(get("/api/v1/projects/{projectId}/setup", project)
                        .header("Authorization", bearer(operatorOne)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/projects/{projectId}/setup", project)
                        .header("Authorization", bearer(operatorTwo)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.operatorUserId").value(operatorTwo.id().toString()));
        mvc.perform(get("/api/v1/projects/{projectId}/setup", project)
                        .header("Authorization", bearer(creator)))
                .andExpect(status().isNotFound());
    }

    @Test
    void activationRequiresConfigurationAndOwnerAndExpiresTemporaryAuthority() throws Exception {
        UserResponse admin = fixture(SystemRole.ADMIN, AccountStatus.ACTIVE);
        UserResponse operator = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UUID grant = issue(admin, operator, "ONE_TIME", "FULL_SETUP");
        UUID project = projectId(create(operator, grant, UUID.randomUUID(), "Activation")
                .andReturn().getResponse().getContentAsString());

        mvc.perform(post("/api/v1/projects/{projectId}/setup/activation", project)
                        .header("Authorization", bearer(operator)).header("If-Match", "\"1\""))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SETUP_VALIDATION_FAILED"));

        UserResponse owner = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        mvc.perform(post("/api/v1/projects/{projectId}/setup/members", project)
                        .header("Authorization", bearer(operator)).header("If-Match", "\"1\"")
                        .contentType("application/json")
                        .content("""
                                {"userId":"%s","role":"MANAGER"}
                                """.formatted(owner.id())))
                .andExpect(status().isCreated()).andExpect(header().string("ETag", "\"2\""));
        mvc.perform(put("/api/v1/admin/projects/{projectId}/owner", project)
                        .header("Authorization", bearer(admin)).contentType("application/json")
                        .content("""
                                {"newOwnerUserId":"%s","reason":"Approved Administrator Owner appointment"}
                                """.formatted(owner.id())))
                .andExpect(status().isOk());
        mvc.perform(put("/api/v1/projects/{projectId}/setup/methodology", project)
                        .header("Authorization", bearer(operator)).header("If-Match", "\"3\"")
                        .contentType("application/json").content("{\"methodology\":\"SIMPLE_TASKING\"}"))
                .andExpect(status().isOk()).andExpect(header().string("ETag", "\"4\""));
        mvc.perform(put("/api/v1/projects/{projectId}/setup/configuration", project)
                        .header("Authorization", bearer(operator)).header("If-Match", "\"4\"")
                        .contentType("application/json")
                        .content("{\"workTypes\":[\"TASK\",\"BUG\"],\"views\":[]}"))
                .andExpect(status().isOk()).andExpect(header().string("ETag", "\"5\""));
        mvc.perform(post("/api/v1/projects/{projectId}/setup/activation", project)
                        .header("Authorization", bearer(operator)).header("If-Match", "\"5\""))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(header().string("ETag", "\"6\""));

        assertThat(jdbc.queryForObject("SELECT status FROM projects WHERE id=?", String.class, project))
                .isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT operator_user_id FROM project_setup_states WHERE project_id=?",
                UUID.class, project)).isNull();
        assertThat(jdbc.queryForObject("SELECT owner_user_id FROM projects WHERE id=?", UUID.class, project))
                .isEqualTo(owner.id());
    }

    @Test
    void activationAndCancellationRaceHasOneTerminalOutcomeAndExpiresAuthority() throws Exception {
        UserResponse admin = fixture(SystemRole.ADMIN, AccountStatus.ACTIVE);
        UserResponse operator = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UserResponse owner = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UUID grant = issue(admin, operator, "ONE_TIME", "FULL_SETUP");
        UUID project = projectId(create(operator, grant, UUID.randomUUID(), "Race")
                .andReturn().getResponse().getContentAsString());
        mvc.perform(post("/api/v1/projects/{projectId}/setup/members", project)
                        .header("Authorization", bearer(operator)).header("If-Match", "\"1\"")
                        .contentType("application/json")
                        .content("""
                                {"userId":"%s","role":"MANAGER"}
                                """.formatted(owner.id())))
                .andExpect(status().isCreated());
        mvc.perform(put("/api/v1/admin/projects/{projectId}/owner", project)
                        .header("Authorization", bearer(admin)).contentType("application/json")
                        .content("""
                                {"newOwnerUserId":"%s","reason":"Approved Administrator Owner appointment"}
                                """.formatted(owner.id())))
                .andExpect(status().isOk());
        mvc.perform(put("/api/v1/projects/{projectId}/setup/methodology", project)
                        .header("Authorization", bearer(operator)).header("If-Match", "\"3\"")
                        .contentType("application/json").content("{\"methodology\":\"SIMPLE_TASKING\"}"))
                .andExpect(status().isOk());
        mvc.perform(put("/api/v1/projects/{projectId}/setup/configuration", project)
                        .header("Authorization", bearer(operator)).header("If-Match", "\"4\"")
                        .contentType("application/json").content("{\"workTypes\":[\"TASK\",\"BUG\"]}"))
                .andExpect(status().isOk());

        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var activation = pool.submit(() -> raceCall(start,
                    () -> setup.activate(operator.id(), project, 5)));
            var cancellation = pool.submit(() -> raceCall(start,
                    () -> setup.cancel(admin.id(), project, 5,
                            new com.eclectics.worksync.projects.dto.CancelProjectSetupRequest("Race cancellation"))));
            start.countDown();
            Object activated = activation.get(15, TimeUnit.SECONDS);
            Object cancelled = cancellation.get(15, TimeUnit.SECONDS);
            assertThat(List.of(activated, cancelled).stream()
                    .filter(ProjectSetupResponse.class::isInstance)).hasSize(1);
            assertThat(List.of(activated, cancelled).stream()
                    .filter(ProjectCreationSetupException.class::isInstance)).hasSize(1);
        }
        assertThat(jdbc.queryForObject("SELECT status FROM projects WHERE id=?", String.class, project))
                .isIn("ACTIVE", "CANCELLED");
        assertThat(jdbc.queryForObject("SELECT operator_user_id FROM project_setup_states WHERE project_id=?",
                UUID.class, project)).isNull();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM authorization_governance_audit WHERE project_id=?
                  AND event IN ('PROJECT_SETUP_ACTIVATED','PROJECT_SETUP_CANCELLED')
                """, Integer.class, project)).isOne();
    }

    private Object raceCall(CountDownLatch start, java.util.concurrent.Callable<ProjectSetupResponse> operation) {
        try {
            assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
            return operation.call();
        } catch (ProjectCreationSetupException expected) {
            return expected;
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    @Test
    void cancellationExpiresSetupAuthorityAndPendingProjectsRemainNotWritable() throws Exception {
        UserResponse admin = fixture(SystemRole.ADMIN, AccountStatus.ACTIVE);
        UserResponse operator = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UUID grant = issue(admin, operator, "ONE_TIME", "FULL_SETUP");
        UUID project = projectId(create(operator, grant, UUID.randomUUID(), "Cancelled")
                .andReturn().getResponse().getContentAsString());

        assertThatThrownBy(() -> access.requireWritable(project)).isInstanceOf(ProjectNotActiveException.class);
        mvc.perform(post("/api/v1/projects/{projectId}/setup/cancellation", project)
                        .header("Authorization", bearer(admin)).header("If-Match", "\"1\"")
                        .contentType("application/json").content("{\"reason\":\"No longer required\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(header().string("ETag", "\"2\""));
        assertThat(jdbc.queryForObject("SELECT operator_user_id FROM project_setup_states WHERE project_id=?",
                UUID.class, project)).isNull();
        assertThat(jdbc.queryForObject("SELECT status FROM projects WHERE id=?", String.class, project))
                .isEqualTo("CANCELLED");
        assertThatThrownBy(() -> access.requireWritable(project)).isInstanceOf(ProjectNotActiveException.class);
    }

    @Test
    void designatedOwnerCanCancelPendingSetup() throws Exception {
        UserResponse admin = fixture(SystemRole.ADMIN, AccountStatus.ACTIVE);
        UserResponse operator = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UserResponse owner = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UUID grant = issue(admin, operator, "ONE_TIME", "FULL_SETUP");
        UUID project = projectId(create(operator, grant, UUID.randomUUID(), "Owner cancellation")
                .andReturn().getResponse().getContentAsString());

        mvc.perform(post("/api/v1/projects/{projectId}/setup/members", project)
                        .header("Authorization", bearer(operator)).header("If-Match", "\"1\"")
                        .contentType("application/json")
                        .content("""
                                {"userId":"%s","role":"MANAGER"}
                                """.formatted(owner.id())))
                .andExpect(status().isCreated());
        mvc.perform(put("/api/v1/admin/projects/{projectId}/owner", project)
                        .header("Authorization", bearer(admin)).contentType("application/json")
                        .content("""
                                {"newOwnerUserId":"%s","reason":"Approved Administrator Owner appointment"}
                                """.formatted(owner.id())))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/projects/{projectId}/setup/cancellation", project)
                        .header("Authorization", bearer(owner)).header("If-Match", "\"3\"")
                        .contentType("application/json").content("{\"reason\":\"Owner cancellation\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(header().string("ETag", "\"4\""));
        assertThat(jdbc.queryForObject("SELECT status FROM projects WHERE id=?", String.class, project))
                .isEqualTo("CANCELLED");
    }

    @Test
    void setupMutationsRequireIfMatchAndStaleRevisionsDoNotChangeState() throws Exception {
        UserResponse admin = fixture(SystemRole.ADMIN, AccountStatus.ACTIVE);
        UserResponse operator = fixture(SystemRole.USER, AccountStatus.ACTIVE);
        UUID grant = issue(admin, operator, "ONGOING", "FULL_SETUP");
        UUID project = projectId(create(operator, grant, UUID.randomUUID(), "Revision")
                .andReturn().getResponse().getContentAsString());

        mvc.perform(put("/api/v1/projects/{projectId}/setup/methodology", project)
                        .header("Authorization", bearer(operator)).contentType("application/json")
                        .content("{\"methodology\":\"SIMPLE_TASKING\"}"))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.code").value("SETUP_PRECONDITION_REQUIRED"));
        mvc.perform(put("/api/v1/projects/{projectId}/setup/methodology", project)
                        .header("Authorization", bearer(operator)).header("If-Match", "\"99\"")
                        .contentType("application/json").content("{\"methodology\":\"SIMPLE_TASKING\"}"))
                .andExpect(status().isPreconditionFailed());
        assertThat(jdbc.queryForObject("SELECT setup_revision FROM project_setup_states WHERE project_id=?",
                Long.class, project)).isEqualTo(1L);
    }
}
