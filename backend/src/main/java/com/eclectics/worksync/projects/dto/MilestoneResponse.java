package com.eclectics.worksync.projects.dto;
import com.eclectics.worksync.projects.entity.*;
import java.time.*;
import java.util.UUID;
public record MilestoneResponse(UUID id,UUID projectId,String title,LocalDate dueDate,MilestoneStatus status,Instant createdAt,Instant updatedAt){
    public static MilestoneResponse from(ProjectMilestone m){return new MilestoneResponse(m.getId(),m.getProjectId(),m.getTitle(),m.getDueDate(),m.getStatus(),m.getCreatedAt(),m.getUpdatedAt());}
}
