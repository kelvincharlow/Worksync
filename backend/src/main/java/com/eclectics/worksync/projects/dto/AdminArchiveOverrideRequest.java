package com.eclectics.worksync.projects.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AdminArchiveOverrideRequest(
        @NotNull @Pattern(regexp="LEGAL_REGULATORY|SECURITY_ABUSE|OWNER_UNAVAILABLE") String reasonCode,
        @NotBlank @Size(min=20,max=1000) String justification,
        @Size(min=3,max=100) @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9._:/-]*") String reference) {
    @JsonAnySetter
    public void rejectUnknownField(String name,Object value) {
        throw new IllegalArgumentException("Unsupported archive override field");
    }
}
