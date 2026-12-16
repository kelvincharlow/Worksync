package com.eclectics.worksync.projects.authorization;

import com.eclectics.worksync.projects.dto.ProjectCreationReceiptResponse;
import com.eclectics.worksync.projects.dto.ProjectCreationAuthorizationResponse;
import com.eclectics.worksync.projects.dto.ProjectSetupAssignmentResponse;
import com.eclectics.worksync.projects.entity.ProjectCreationExtent;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class ProjectSetupStore {
    public record Setup(
            UUID projectId,
            UUID authorizationId,
            ProjectCreationExtent creationMode,
            UUID operatorUserId,
            long assignmentGeneration,
            long revision,
            boolean ownerMayReassignOperator,
            Integer managerAppointmentLimit,
            int managerAppointmentsUsed,
            boolean methodologyConfirmed,
            boolean configurationConfirmed) {
    }

    public record IdempotencyRecord(String requestHash, ProjectCreationReceiptResponse receipt) {
    }
    public record AuthorizationIdempotencyRecord(String requestHash, ProjectCreationAuthorizationResponse response) {
    }

    private final JdbcTemplate jdbc;
    private final JsonMapper json = JsonMapper.builder().build();

    public ProjectSetupStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static org.springframework.jdbc.core.RowMapper<Setup> setupMapper() {
        return (rs, row) -> new Setup(
                rs.getObject("project_id", UUID.class),
                rs.getObject("creation_authorization_id", UUID.class),
                ProjectCreationExtent.valueOf(rs.getString("creation_mode")),
                rs.getObject("operator_user_id", UUID.class),
                rs.getLong("assignment_generation"),
                rs.getLong("setup_revision"),
                rs.getBoolean("owner_may_reassign_operator"),
                (Integer) rs.getObject("manager_appointment_limit"),
                rs.getInt("manager_appointments_used"),
                rs.getBoolean("methodology_confirmed"),
                rs.getBoolean("configuration_confirmed"));
    }

    private static final String SETUP_COLUMNS = """
            project_id,creation_authorization_id,creation_mode,operator_user_id,
            assignment_generation,setup_revision,owner_may_reassign_operator,
            manager_appointment_limit,manager_appointments_used,
            methodology_confirmed,configuration_confirmed
            """;

    public void insertSetup(UUID projectId, UUID authorizationId, ProjectCreationExtent mode, UUID operator) {
        jdbc.update("""
                INSERT INTO project_setup_states(project_id,creation_authorization_id,creation_mode,
                    operator_user_id,assignment_generation,setup_revision,
                    methodology_confirmed,configuration_confirmed)
                VALUES(?,?,?,?,?,?,FALSE,FALSE)
                """, projectId, authorizationId, mode.name(), operator, operator == null ? 0 : 1, 1);
    }

    public Optional<Setup> find(UUID projectId) {
        return jdbc.query("SELECT " + SETUP_COLUMNS
                + " FROM project_setup_states WHERE project_id=?", setupMapper(), projectId).stream().findFirst();
    }

    public Optional<Setup> lock(UUID projectId) {
        return jdbc.query("SELECT " + SETUP_COLUMNS
                + " FROM project_setup_states WHERE project_id=? FOR UPDATE", setupMapper(), projectId).stream().findFirst();
    }

    public Optional<Setup> updateOperator(UUID projectId, long expectedRevision, UUID operator) {
        int changed = jdbc.update("""
                UPDATE project_setup_states
                SET operator_user_id=?,assignment_generation=assignment_generation+1,
                    setup_revision=setup_revision+1,updated_at=CURRENT_TIMESTAMP
                WHERE project_id=? AND setup_revision=?
                """, operator, projectId, expectedRevision);
        return changed == 1 ? find(projectId) : Optional.empty();
    }

    public Optional<Setup> updatePolicy(UUID projectId, long expectedRevision,
            boolean ownerMayReassign, Integer managerLimit) {
        int changed = jdbc.update("""
                UPDATE project_setup_states
                SET owner_may_reassign_operator=?,manager_appointment_limit=?,
                    setup_revision=setup_revision+1,updated_at=CURRENT_TIMESTAMP
                WHERE project_id=? AND setup_revision=?
                """, ownerMayReassign, managerLimit, projectId, expectedRevision);
        return changed == 1 ? find(projectId) : Optional.empty();
    }

    public Optional<Setup> confirmMethodology(UUID projectId, long expectedRevision) {
        int changed = jdbc.update("""
                UPDATE project_setup_states
                SET methodology_confirmed=TRUE,setup_revision=setup_revision+1,updated_at=CURRENT_TIMESTAMP
                WHERE project_id=? AND setup_revision=? AND methodology_confirmed=FALSE
                """, projectId, expectedRevision);
        return changed == 1 ? find(projectId) : Optional.empty();
    }

    public Optional<Setup> confirmConfiguration(UUID projectId, long expectedRevision) {
        int changed = jdbc.update("""
                UPDATE project_setup_states
                SET configuration_confirmed=TRUE,setup_revision=setup_revision+1,updated_at=CURRENT_TIMESTAMP
                WHERE project_id=? AND setup_revision=?
                """, projectId, expectedRevision);
        return changed == 1 ? find(projectId) : Optional.empty();
    }

    public Optional<Setup> incrementManagerAppointments(UUID projectId, long expectedRevision) {
        int changed = jdbc.update("""
                UPDATE project_setup_states
                SET manager_appointments_used=manager_appointments_used+1,
                    setup_revision=setup_revision+1,updated_at=CURRENT_TIMESTAMP
                WHERE project_id=? AND setup_revision=?
                    AND (manager_appointment_limit IS NULL
                        OR manager_appointments_used<manager_appointment_limit)
                """, projectId, expectedRevision);
        return changed == 1 ? find(projectId) : Optional.empty();
    }

    public Optional<Setup> incrementRevision(UUID projectId, long expectedRevision) {
        int changed = jdbc.update("""
                UPDATE project_setup_states
                SET setup_revision=setup_revision+1,updated_at=CURRENT_TIMESTAMP
                WHERE project_id=? AND setup_revision=?
                """, projectId, expectedRevision);
        return changed == 1 ? find(projectId) : Optional.empty();
    }

    public Optional<Setup> expireOperator(UUID projectId, long expectedRevision) {
        int changed = jdbc.update("""
                UPDATE project_setup_states
                SET operator_user_id=NULL,setup_revision=setup_revision+1,updated_at=CURRENT_TIMESTAMP
                WHERE project_id=? AND setup_revision=?
                """, projectId, expectedRevision);
        return changed == 1 ? find(projectId) : Optional.empty();
    }

    public Page<ProjectSetupAssignmentResponse> assignments(UUID operatorId, int page, int size) {
        long offset = (long) page * size;
        List<ProjectSetupAssignmentResponse> rows = jdbc.query("""
                SELECT p.id,p.name,p.status,s.setup_revision,
                    CASE WHEN p.owner_user_id IS NULL THEN 'AWAITING_ADMIN' ELSE 'ASSIGNED' END AS owner_assignment
                FROM project_setup_states s JOIN projects p ON p.id=s.project_id
                WHERE s.operator_user_id=? AND p.status='PENDING_SETUP'
                ORDER BY p.created_at DESC,p.id LIMIT ? OFFSET ?
                """, (rs, row) -> new ProjectSetupAssignmentResponse(
                        rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("status"),
                        rs.getLong("setup_revision"), rs.getString("owner_assignment")), operatorId, size, offset);
        Long count = jdbc.queryForObject("""
                SELECT count(*) FROM project_setup_states s JOIN projects p ON p.id=s.project_id
                WHERE s.operator_user_id=? AND p.status='PENDING_SETUP'
                """, Long.class, operatorId);
        return new PageImpl<>(rows, PageRequest.of(page, size), count == null ? 0 : count);
    }

    public Optional<IdempotencyRecord> idempotency(UUID creatorId, UUID key) {
        return jdbc.query("""
                SELECT request_hash,response_body::text AS response_body
                FROM project_creation_idempotency WHERE creator_user_id=? AND idempotency_key=?
                """, (rs, row) -> new IdempotencyRecord(
                        rs.getString("request_hash"),
                        json.readValue(rs.getString("response_body"), ProjectCreationReceiptResponse.class)),
                creatorId, key).stream().findFirst();
    }

    public Optional<ProjectCreationReceiptResponse> receiptByProject(UUID projectId) {
        return jdbc.query("""
                SELECT response_body::text AS response_body
                FROM project_creation_idempotency WHERE project_id=?
                """, (rs, row) -> json.readValue(rs.getString("response_body"), ProjectCreationReceiptResponse.class),
                projectId).stream().findFirst();
    }

    public void lockIdempotency(UUID actorId, UUID targetId, UUID key, String operation) {
        String scope = operation + ":" + actorId + ":" + targetId + ":" + key;
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))", (rs, row) -> null, scope);
    }

    public Optional<AuthorizationIdempotencyRecord> authorizationIdempotency(UUID adminId, UUID targetId, UUID key) {
        return jdbc.query("""
                SELECT request_hash,response_body::text AS response_body
                FROM project_creation_authorization_idempotency
                WHERE admin_user_id=? AND target_user_id=? AND idempotency_key=?
                """, (rs, row) -> new AuthorizationIdempotencyRecord(
                        rs.getString("request_hash"),
                        json.readValue(rs.getString("response_body"), ProjectCreationAuthorizationResponse.class)),
                adminId, targetId, key).stream().findFirst();
    }

    public void insertAuthorizationIdempotency(UUID adminId, UUID targetId, UUID key,
            String requestHash, UUID authorizationId, ProjectCreationAuthorizationResponse response) {
        jdbc.update("""
                INSERT INTO project_creation_authorization_idempotency(
                    admin_user_id,target_user_id,idempotency_key,request_hash,authorization_id,response_body)
                VALUES(?,?,?,?,?,?::jsonb)
                """, adminId, targetId, key, requestHash, authorizationId, json.writeValueAsString(response));
    }

    public void insertIdempotency(UUID creatorId, UUID key, String requestHash,
            ProjectCreationReceiptResponse receipt) {
        jdbc.update("""
                INSERT INTO project_creation_idempotency(
                    creator_user_id,idempotency_key,request_hash,receipt_id,project_id,response_body)
                VALUES(?,?,?,?,?,?::jsonb)
                """, creatorId, key, requestHash, receipt.receiptId(), receipt.projectId(),
                json.writeValueAsString(receipt));
    }
}
