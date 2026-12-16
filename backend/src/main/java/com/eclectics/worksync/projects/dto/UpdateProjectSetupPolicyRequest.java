package com.eclectics.worksync.projects.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import tools.jackson.databind.JsonNode;

public class UpdateProjectSetupPolicyRequest {
    private Boolean ownerMayReassignOperator;
    private Integer managerAppointmentLimit;
    private boolean managerAppointmentLimitPresent;
    private String reason;

    public void setOwnerMayReassignOperator(JsonNode node) {
        if (node == null || !node.isBoolean()) throw new IllegalArgumentException("ownerMayReassignOperator must be boolean");
        ownerMayReassignOperator = node.booleanValue();
    }

    public void setManagerAppointmentLimit(JsonNode node) {
        managerAppointmentLimitPresent = true;
        if (node == null || node.isNull()) {
            managerAppointmentLimit = null;
            return;
        }
        if (!node.isIntegralNumber() || !node.canConvertToInt() || node.intValue() < 0) {
            throw new IllegalArgumentException("managerAppointmentLimit must be a non-negative integer or null");
        }
        managerAppointmentLimit = node.intValue();
    }

    public void setReason(JsonNode node) {
        if (node == null || !node.isString()) throw new IllegalArgumentException("reason must be string");
        reason = node.asString();
    }

    @JsonAnySetter
    public void rejectUnknownField(String field, Object value) {
        throw new IllegalArgumentException("Unsupported setup policy field");
    }

    public void validate() {
        if (ownerMayReassignOperator == null || reason == null || reason.isBlank() || reason.length() > 1000) {
            throw new IllegalArgumentException("Invalid setup policy");
        }
    }

    public boolean ownerMayReassignOperator() { return Boolean.TRUE.equals(ownerMayReassignOperator); }
    public Integer managerAppointmentLimit() { return managerAppointmentLimit; }
    public boolean managerAppointmentLimitPresent() { return managerAppointmentLimitPresent; }
    public String reason() { return reason; }
}
