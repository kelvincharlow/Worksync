package com.eclectics.worksync.workitems.service;

import com.eclectics.worksync.workitems.dto.ClientWorkProgressSummary;
import com.eclectics.worksync.workitems.dto.WorkItemSummaryResponse;

import java.util.UUID;

public interface WorkItemSummaryService {

    /**
     * Returns internal aggregate status and type metrics for managers and team members.
     */
    WorkItemSummaryResponse getProjectSummary(UUID projectId);

    /**
     * Authorizes internal work access for the actor and returns aggregate project metrics.
     */
    WorkItemSummaryResponse getProjectSummary(UUID projectId, UUID actorId);

    /**
     * Returns sanitized progress metrics suitable for external or client-facing viewers.
     */
    ClientWorkProgressSummary getClientSafeSummary(UUID projectId);

    /**
     * Authorizes delivery-progress access for the actor and returns client-safe progress metrics.
     */
    ClientWorkProgressSummary getClientSafeSummary(UUID projectId, UUID actorId);
}