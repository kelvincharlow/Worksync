package com.eclectics.worksync.users.dto;

import com.eclectics.worksync.users.entity.OrganizationPermission;
import com.fasterxml.jackson.annotation.JsonCreator;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Complete replacement. A List intentionally preserves duplicates so Users can reject them with 400. */
public record UpdatePermissionsRequest(
        @NotNull List<@NotNull OrganizationPermission> permissions,
        @NotBlank @Size(min=20,max=1000) String reason) {
    @JsonCreator
    public UpdatePermissionsRequest {
        if (permissions != null) permissions = Collections.unmodifiableList(new ArrayList<>(permissions));
    }
    public UpdatePermissionsRequest(List<@NotNull OrganizationPermission> permissions) {
        this(permissions, "Administrator organization-permission update");
    }
    @JsonAnySetter
    public void rejectUnknownField(String field, Object value) {
        throw new IllegalArgumentException("Unsupported permission request field");
    }
}
