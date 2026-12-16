package com.eclectics.worksync.projects.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;
import tools.jackson.databind.annotation.JsonDeserialize;

public record MethodologyConfirmationRequest(
        @NotBlank @JsonDeserialize(using = StrictProjectStringDeserializer.class) String methodology) {
    @JsonAnySetter
    public void rejectUnknownField(String field, Object value) {
        throw new IllegalArgumentException("Unsupported methodology field");
    }
}
