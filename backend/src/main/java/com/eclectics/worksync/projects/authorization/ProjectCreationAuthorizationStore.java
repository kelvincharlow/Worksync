package com.eclectics.worksync.projects.authorization;

import com.eclectics.worksync.projects.entity.ProjectCreationExtent;
import com.eclectics.worksync.projects.entity.ProjectCreationMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ProjectCreationAuthorizationStore {
    public record Authorization(
            UUID id,
            UUID userId,
            UUID issuedBy,
            ProjectCreationMode mode,
            ProjectCreationExtent extent,
            Instant expiresAt,
            Instant createdAt,
            long revision,
            Instant revokedAt,
            Instant consumedAt,
            UUID consumedProjectId) {
        public String status(Instant now) {
            if (revokedAt != null) return "REVOKED";
            if (consumedAt != null) return "CONSUMED";
            if (!expiresAt.isAfter(now)) return "EXPIRED";
            return "ACTIVE";
        }
    }

    private final JdbcTemplate jdbc;

    public ProjectCreationAuthorizationStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static org.springframework.jdbc.core.RowMapper<Authorization> mapper() {
        return (rs, row) -> new Authorization(
                rs.getObject("id", UUID.class),
                rs.getObject("user_id", UUID.class),
                rs.getObject("issued_by", UUID.class),
                ProjectCreationMode.valueOf(rs.getString("mode")),
                ProjectCreationExtent.valueOf(rs.getString("extent")),
                rs.getTimestamp("expires_at").toInstant(),
                rs.getTimestamp("created_at").toInstant(),
                rs.getLong("revision"),
                instant(rs.getTimestamp("revoked_at")),
                instant(rs.getTimestamp("consumed_at")),
                rs.getObject("consumed_project_id", UUID.class));
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private static final String COLUMNS = """
            id, user_id, issued_by, mode, extent, expires_at, created_at, revision,
            revoked_at, consumed_at, consumed_project_id
            """;

    public Authorization insert(UUID userId, UUID issuedBy, ProjectCreationMode mode,
            ProjectCreationExtent extent, Instant expiresAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO project_creation_authorizations(id,user_id,issued_by,mode,extent,expires_at)
                VALUES(?,?,?,?,?,?)
                """, id, userId, issuedBy, mode.name(), extent.name(), Timestamp.from(expiresAt));
        return find(id).orElseThrow();
    }

    public Optional<Authorization> find(UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM project_creation_authorizations WHERE id=?",
                mapper(), id).stream().findFirst();
    }

    public Optional<Authorization> lock(UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM project_creation_authorizations WHERE id=? FOR UPDATE",
                mapper(), id).stream().findFirst();
    }

    public List<Authorization> listForUser(UUID userId) {
        return jdbc.query("SELECT " + COLUMNS
                + " FROM project_creation_authorizations WHERE user_id=? ORDER BY created_at DESC,id",
                mapper(), userId);
    }

    public List<Authorization> listAvailableForUser(UUID userId, Instant now) {
        return jdbc.query("SELECT " + COLUMNS + """
                FROM project_creation_authorizations
                WHERE user_id=? AND revoked_at IS NULL AND consumed_at IS NULL AND expires_at>?
                ORDER BY expires_at,id
                """, mapper(), userId, Timestamp.from(now));
    }

    public Optional<Authorization> update(UUID id, long revision, Instant expiresAt, boolean revoke) {
        Timestamp expiry = expiresAt == null ? null : Timestamp.from(expiresAt);
        int changed = jdbc.update("""
                UPDATE project_creation_authorizations
                SET expires_at=COALESCE(?,expires_at),
                    revoked_at=CASE WHEN ? THEN CURRENT_TIMESTAMP ELSE revoked_at END,
                    revision=revision+1
                WHERE id=? AND revision=? AND revoked_at IS NULL AND consumed_at IS NULL
                """, expiry, revoke, id, revision);
        return changed == 1 ? find(id) : Optional.empty();
    }

    public Optional<Authorization> consume(UUID id, long revision, UUID projectId, Instant now) {
        int changed = jdbc.update("""
                UPDATE project_creation_authorizations
                SET consumed_at=?,consumed_project_id=?,revision=revision+1
                WHERE id=? AND mode='ONE_TIME' AND revision=?
                    AND revoked_at IS NULL AND consumed_at IS NULL AND expires_at>?
                """, Timestamp.from(now), projectId, id, revision, Timestamp.from(now));
        return changed == 1 ? find(id) : Optional.empty();
    }
}
