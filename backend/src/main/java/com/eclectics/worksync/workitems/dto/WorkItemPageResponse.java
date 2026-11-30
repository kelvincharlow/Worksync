package com.eclectics.worksync.workitems.dto;

import org.springframework.data.domain.Page;

import java.util.List;

public record WorkItemPageResponse(
    List<WorkItemResponse> content,
    int page,
    int size,
    long totalElements,
    int totalPages,
    boolean last
) {
    public static WorkItemPageResponse fromPage(Page<WorkItemResponse> page) {
        return new WorkItemPageResponse(
            page.getContent(),
            page.getNumber(),
            page.getSize(),
            page.getTotalElements(),
            page.getTotalPages(),
            page.isLast()
        );
    }
}