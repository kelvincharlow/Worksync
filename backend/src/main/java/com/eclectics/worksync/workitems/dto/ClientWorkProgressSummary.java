package com.eclectics.worksync.workitems.dto;

import java.util.UUID;

public record ClientWorkProgressSummary(
    UUID projectId,
    Long totalDeliverables,
    Long completedDeliverables,
    Long inProgressDeliverables,
    Double progressPercentage,
    String publicationStatus
) {
    public ClientWorkProgressSummary(UUID id,long total,long done,long progress,double percent){this(id,total,done,progress,percent,"INTERNAL");}
}