package com.eclectics.worksync.projects.dto;

import com.eclectics.worksync.projects.entity.ProjectResponsibility;
import com.eclectics.worksync.projects.entity.ProjectRole;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

public class SetupMemberRequest {
    private UUID userId;
    private ProjectRole role;
    private ProjectResponsibility responsibility;
    private boolean responsibilityPresent;

    public void setUserId(JsonNode node) {
        if (node == null || !node.isString()) throw new IllegalArgumentException("userId must be a UUID");
        try {
            userId = UUID.fromString(node.asString());
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("userId must be a UUID", invalid);
        }
    }

    public void setRole(JsonNode node) {
        if (node == null || !node.isString()) throw new IllegalArgumentException("role must be a project role");
        try {
            role = ProjectRole.valueOf(node.asString());
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("role must be a project role", invalid);
        }
    }

    public void setResponsibility(JsonNode node) {
        responsibilityPresent = true;
        if (node == null || node.isNull()) {
            responsibility = null;
            return;
        }
        if (!node.isString()) throw new IllegalArgumentException("responsibility must be a project responsibility");
        try {
            responsibility = ProjectResponsibility.valueOf(node.asString());
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("responsibility must be a project responsibility", invalid);
        }
    }

    @JsonAnySetter
    public void rejectUnknownField(String field, Object value) {
        throw new IllegalArgumentException("Unsupported setup member field");
    }

    public void validate() {
        if (userId == null || role == null) throw new IllegalArgumentException("userId and role are required");
        if (role == ProjectRole.MEMBER) {
            if (!responsibilityPresent || responsibility == null) throw new IllegalArgumentException("MEMBER requires a responsibility");
        } else if (responsibility != null) {
            throw new IllegalArgumentException("MANAGER and VIEWER cannot have a responsibility");
        }
    }

    public UUID userId() { return userId; }
    public ProjectRole role() { return role; }
    public ProjectResponsibility responsibility() { return responsibility; }
}
