package com.eclectics.worksync.projects.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import tools.jackson.databind.annotation.JsonDeserialize;

public record SetupOperatorAssignmentRequest(
        @NotNull UUID userId,
        @jakarta.validation.constraints.NotBlank @Size(max = 1000)
        @JsonDeserialize(using = StrictProjectStringDeserializer.class) String reason) {
    @JsonAnySetter
    public void rejectUnknownField(String field, Object value) {
        throw new IllegalArgumentException("Unsupported operator assignment field");
    }
}
