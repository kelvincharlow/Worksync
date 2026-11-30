package com.eclectics.worksync.projects.dto;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import tools.jackson.databind.annotation.JsonDeserialize;
public record CreateMilestoneRequest(
    @NotBlank @Size(max=200) @JsonDeserialize(using=StrictProjectStringDeserializer.class) String title,
    @NotNull @JsonDeserialize(using=StrictProjectDateDeserializer.class) LocalDate dueDate) {
    @JsonAnySetter public void unknown(String name,Object value){throw new IllegalArgumentException("Unsupported milestone field");}
}
