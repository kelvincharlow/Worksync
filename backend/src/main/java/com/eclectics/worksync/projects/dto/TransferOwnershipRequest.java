package com.eclectics.worksync.projects.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import tools.jackson.databind.annotation.JsonDeserialize;

public record TransferOwnershipRequest(
        @NotNull @JsonDeserialize(using=StrictProjectUuidDeserializer.class) UUID newOwnerUserId,
        @NotBlank @Size(min=20,max=1000) String reason) {
    public TransferOwnershipRequest {}
    public TransferOwnershipRequest(UUID newOwnerUserId) {
        this(newOwnerUserId, "Administrator ownership governance change");
    }
    @JsonAnySetter
    public void rejectUnknownField(String name,Object value) { throw new IllegalArgumentException("Unsupported transfer field"); }
}
