package com.eclectics.worksync.workitems.dto;

import com.eclectics.worksync.workitems.entity.WorkItemLinkType;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record CreateWorkItemLinkRequest(
    @NotNull(message = "Target work item ID is required")
    UUID targetId,

    @NotNull(message = "Link type is required")
    WorkItemLinkType linkType
) {}