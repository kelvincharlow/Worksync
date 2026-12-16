package com.eclectics.worksync.projects.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import tools.jackson.databind.JsonNode;

public class PatchProjectCreationAuthorizationRequest {
    private Instant expiresAt;
    private boolean expiresAtPresent;
    private Boolean revoked;
    private String reason;

    public void setExpiresAt(JsonNode node) {
        expiresAtPresent = true;
        if (node == null || !node.isString()) throw new IllegalArgumentException("expiresAt must be an ISO timestamp");
        try {
            expiresAt = Instant.parse(node.asString());
        } catch (DateTimeParseException invalid) {
            throw new IllegalArgumentException("expiresAt must be an ISO timestamp", invalid);
        }
    }

    public void setRevoked(JsonNode node) {
        if (node == null || !node.isBoolean()) throw new IllegalArgumentException("revoked must be boolean");
        revoked = node.booleanValue();
    }

    public void setReason(JsonNode node) {
        if (node == null || !node.isString()) throw new IllegalArgumentException("reason must be string");
        reason = node.asString();
    }

    @JsonAnySetter
    public void rejectUnknownField(String field, Object value) {
        throw new IllegalArgumentException("Unsupported authorization field");
    }

    public void validate() {
        if ((!expiresAtPresent && !Boolean.TRUE.equals(revoked))
                || Boolean.FALSE.equals(revoked)
                || (reason == null || reason.isBlank() || reason.length() > 1000)
                || (expiresAtPresent && (expiresAt == null || !expiresAt.isAfter(Instant.now())))) {
            throw new IllegalArgumentException("Invalid authorization update");
        }
    }

    public Instant expiresAt() { return expiresAt; }
    public boolean expiresAtPresent() { return expiresAtPresent; }
    public boolean revoke() { return Boolean.TRUE.equals(revoked); }
    public String reason() { return reason; }
}
