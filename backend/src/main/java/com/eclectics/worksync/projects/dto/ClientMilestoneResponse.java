package com.eclectics.worksync.projects.dto;
import com.eclectics.worksync.projects.entity.MilestoneStatus;
import java.time.LocalDate;
import java.util.UUID;
/** Reserved safe shape; no publication mapper exists until approval rules are implemented. */
public record ClientMilestoneResponse(UUID id,String title,LocalDate dueDate,MilestoneStatus status){}
