package com.eclectics.worksync.workitems.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record AssignWorkItemRequest(
    @NotNull(message = "Assignee ID is required")
    UUID assigneeId
) {}