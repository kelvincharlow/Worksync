package com.eclectics.worksync.projects.dto;

import java.util.List;

public record ProjectSetupAssignmentPageResponse(
        List<ProjectSetupAssignmentResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages) {
    public static ProjectSetupAssignmentPageResponse from(
            org.springframework.data.domain.Page<ProjectSetupAssignmentResponse> result) {
        return new ProjectSetupAssignmentPageResponse(result.getContent(), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }
}
