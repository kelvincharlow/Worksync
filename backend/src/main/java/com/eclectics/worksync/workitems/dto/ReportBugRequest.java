package com.eclectics.worksync.workitems.dto;

import com.eclectics.worksync.workitems.entity.BugSeverity;
import com.eclectics.worksync.workitems.entity.WorkItemPriority;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record ReportBugRequest(
    @NotBlank(message = "Title is required")
    @Size(min = 1, max = 255, message = "Title must be between 1 and 255 characters")
    String title,

    @NotBlank(message = "Affected area is required")
    @Size(min = 1, max = 100, message = "Affected area must be between 1 and 100 characters")
    String affectedArea,

    @NotNull(message = "Severity is required")
    BugSeverity severity,

    @NotBlank(message = "Reproduction steps are required")
    String reproductionSteps,

    @NotBlank(message = "Expected result is required")
    String expectedResult,

    @NotBlank(message = "Actual result is required")
    String actualResult,

    WorkItemPriority priority,

    UUID relatedWorkItemId
) {}