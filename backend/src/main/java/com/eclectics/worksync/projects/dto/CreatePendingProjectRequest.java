package com.eclectics.worksync.projects.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;
import tools.jackson.databind.annotation.JsonDeserialize;

public record CreatePendingProjectRequest(
        @NotNull UUID creationAuthorizationId,
        @NotBlank @Size(max = 200) @JsonDeserialize(using = StrictProjectStringDeserializer.class)
        String name,
        @JsonDeserialize(using = StrictProjectStringDeserializer.class) String description,
        @JsonDeserialize(using = StrictProjectStringDeserializer.class) String requirements,
        @JsonDeserialize(using = StrictProjectStringDeserializer.class) String scope,
        @JsonDeserialize(using = StrictProjectStringDeserializer.class) String deliverables,
        @JsonDeserialize(using = StrictProjectStringDeserializer.class) String successCriteria,
        LocalDate startDate,
        LocalDate dueDate) {

    @AssertTrue(message = "startDate must not be after dueDate")
    public boolean isDateRangeValid() {
        return startDate == null || dueDate == null || !startDate.isAfter(dueDate);
    }

    @JsonAnySetter
    public void rejectUnknownField(String field, Object value) {
        throw new IllegalArgumentException("Unsupported project request field");
    }
}
