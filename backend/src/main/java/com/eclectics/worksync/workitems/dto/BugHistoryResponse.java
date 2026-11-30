package com.eclectics.worksync.workitems.dto;

import com.eclectics.worksync.workitems.entity.WorkItemHistory;

import java.time.Instant;
import java.util.UUID;

public record BugHistoryResponse(
    UUID id,
    UUID workItemId,
    UUID actorId,
    String action,
    String oldValue,
    String newValue,
    String details,
    Instant createdAt
) {
    public static BugHistoryResponse fromEntity(WorkItemHistory history) {
        return new BugHistoryResponse(
            history.getId(),
            history.getWorkItemId(),
            history.getActorId(),
            history.getAction(),
            history.getOldValue(),
            history.getNewValue(),
            history.getDetails(),
            history.getCreatedAt()
        );
    }
}
