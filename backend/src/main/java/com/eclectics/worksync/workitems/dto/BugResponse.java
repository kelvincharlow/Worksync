package com.eclectics.worksync.workitems.dto;

import com.eclectics.worksync.workitems.entity.BugDetails;
import com.eclectics.worksync.workitems.entity.BugSeverity;
import com.eclectics.worksync.workitems.entity.WorkItem;
import com.eclectics.worksync.workitems.entity.WorkItemPriority;
import com.eclectics.worksync.workitems.entity.WorkItemStatus;

import java.time.Instant;
import java.util.UUID;

public record BugResponse(
    UUID id,
    UUID projectId,
    String title,
    String description,
    WorkItemStatus status,
    WorkItemPriority priority,
    BugSeverity severity,
    String affectedArea,
    String reproductionSteps,
    String expectedResult,
    String actualResult,
    String triageOutcome,
    String triageReason,
    UUID reporterId,
    UUID fixerId,
    UUID verifierId,
    UUID relatedWorkItemId,
    Instant createdAt,
    Instant updatedAt
) {
    public static BugResponse from(WorkItem item, BugDetails details) {
        return new BugResponse(
            item.getId(),
            item.getProjectId(),
            item.getTitle(),
            item.getDescription(),
            item.getStatus(),
            item.getPriority(),
            details != null ? details.getSeverity() : null,
            details != null ? details.getAffectedArea() : null,
            details != null ? details.getReproductionSteps() : null,
            details != null ? details.getExpectedResult() : null,
            details != null ? details.getActualResult() : null,
            details != null ? details.getTriageOutcome() : null,
            details != null ? details.getTriageReason() : null,
            item.getCreatorId(),
            details != null ? details.getFixerId() : null,
            details != null ? details.getVerifierId() : null,
            item.getParentId(),
            item.getCreatedAt(),
            item.getUpdatedAt()
        );
    }
}