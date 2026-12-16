package com.eclectics.worksync.projects.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import tools.jackson.databind.annotation.JsonDeserialize;

public record IssueProjectCreationAuthorizationRequest(
        @NotBlank @JsonDeserialize(using = StrictProjectStringDeserializer.class) String mode,
        @NotBlank @JsonDeserialize(using = StrictProjectStringDeserializer.class) String extent,
        @NotNull @JsonDeserialize(using = StrictInstantDeserializer.class) Instant expiresAt,
        @NotBlank @Size(max = 1000) @JsonDeserialize(using = StrictProjectStringDeserializer.class) String reason) {

    @JsonAnySetter
    public void rejectUnknownField(String field, Object value) {
        throw new IllegalArgumentException("Unsupported authorization field");
    }
}
