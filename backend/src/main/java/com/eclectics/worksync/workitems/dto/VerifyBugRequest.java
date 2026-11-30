package com.eclectics.worksync.workitems.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record VerifyBugRequest(
    @NotBlank(message = "Verification result is required")
    @Pattern(regexp = "PASS|FAIL", message = "Result must be PASS or FAIL")
    String result,

    String notes
) {}