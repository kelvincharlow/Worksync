package com.eclectics.worksync.workitems.dto;

import jakarta.validation.constraints.NotBlank;

public record SubmitBugFixRequest(
    @NotBlank(message = "Fix summary is required")
    String fixSummary,

    String reference
) {}