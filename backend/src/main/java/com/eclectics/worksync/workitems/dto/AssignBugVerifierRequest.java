package com.eclectics.worksync.workitems.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record AssignBugVerifierRequest(
    @NotNull(message = "Verifier ID is required")
    UUID verifierId
) {}