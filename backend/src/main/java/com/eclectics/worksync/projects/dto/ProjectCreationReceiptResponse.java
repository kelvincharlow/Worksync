package com.eclectics.worksync.projects.dto;

import java.util.UUID;

public record ProjectCreationReceiptResponse(
        UUID receiptId,
        UUID projectId,
        String status,
        String mode,
        String ownerAssignment,
        String operatorAssignment,
        long setupRevision,
        String permittedNextAction) {
}
