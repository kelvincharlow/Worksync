package com.eclectics.worksync.workitems.dto;

import com.eclectics.worksync.workitems.entity.WorkItemPriority;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.util.UUID;

public record TriageBugRequest(
    @NotBlank(message = "Triage outcome is required")
    @Pattern(
        regexp = "ACCEPTED|INVALID|DUPLICATE", 
        message = "Outcome must be ACCEPTED, INVALID, or DUPLICATE"
    )
    String outcome,

    WorkItemPriority priority,

    String reason,

    UUID duplicateBugId
) {}