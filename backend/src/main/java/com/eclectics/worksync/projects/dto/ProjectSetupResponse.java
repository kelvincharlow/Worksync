package com.eclectics.worksync.projects.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record ProjectSetupResponse(
        UUID projectId,
        String status,
        long setupRevision,
        String creationMode,
        UUID ownerUserId,
        UUID operatorUserId,
        long assignmentGeneration,
        String ownerAssignment,
        String operatorAssignment,
        String name,
        String description,
        String requirements,
        String scope,
        String deliverables,
        String successCriteria,
        LocalDate startDate,
        LocalDate dueDate,
        String methodology,
        boolean methodologyConfirmed,
        List<String> enabledViews,
        List<String> enabledWorkTypes,
        boolean configurationConfirmed,
        List<ProjectSetupMemberSummary> members,
        List<String> completedSteps,
        List<String> allowedActions) {
}
