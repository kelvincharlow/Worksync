package com.eclectics.worksync.projects.dto;

import java.util.UUID;

public record ProjectSetupAssignmentResponse(
        UUID projectId,
        String name,
        String status,
        long setupRevision,
        String ownerAssignment) {
}
