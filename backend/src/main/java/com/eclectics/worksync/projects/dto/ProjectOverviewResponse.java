package com.eclectics.worksync.projects.dto;

import com.eclectics.worksync.workitems.dto.WorkItemSummaryResponse;
import java.util.List;

/** Internal participant projection. Viewer publication uses a separate contract. */
public record ProjectOverviewResponse(ProjectResponse project, List<MilestoneResponse> milestones,
        WorkItemSummaryResponse workSummary) {
    public ProjectOverviewResponse { milestones = List.copyOf(milestones); }
}
