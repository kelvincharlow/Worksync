package com.eclectics.worksync.users.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Administrator request only. Blocking reasons are persisted in governance audit. */
public record ChangeAccountStatusRequest(
        @NotNull @Pattern(regexp = "ACTIVE|BLOCKED") String status,
        @Size(max=1000) String reason
) {
    @JsonAnySetter
    public void rejectUnknownField(String field, Object value) {
        throw new IllegalArgumentException("Unsupported administrator request field");
    }
}
