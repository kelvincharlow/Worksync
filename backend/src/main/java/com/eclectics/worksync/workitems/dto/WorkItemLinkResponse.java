package com.eclectics.worksync.workitems.dto;

import com.eclectics.worksync.workitems.entity.WorkItemLink;
import com.eclectics.worksync.workitems.entity.WorkItemLinkType;

import java.time.Instant;
import java.util.UUID;

public record WorkItemLinkResponse(
    UUID id,
    UUID projectId,
    UUID sourceId,
    UUID targetId,
    WorkItemLinkType linkType,
    Instant createdAt
) {
    public static WorkItemLinkResponse fromEntity(WorkItemLink link) {
        return new WorkItemLinkResponse(
            link.getId(),
            link.getProjectId(),
            link.getSourceId(),
            link.getTargetId(),
            link.getLinkType(),
            link.getCreatedAt()
        );
    }
}