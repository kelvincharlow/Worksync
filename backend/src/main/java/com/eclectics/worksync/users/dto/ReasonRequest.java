package com.eclectics.worksync.users.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Administrator request only. Rejection reasons are persisted in governance audit. */
public record ReasonRequest(
        @NotBlank @Size(min=20,max=1000) String reason
) {
    @JsonAnySetter
    public void rejectUnknownField(String field, Object value) {
        throw new IllegalArgumentException("Unsupported administrator request field");
    }
}
