package com.eclectics.worksync.projects.dto;

import java.time.Instant;
import java.util.UUID;

public record ProjectCreationAuthorizationResponse(
        UUID id,
        String mode,
        String extent,
        String status,
        Instant expiresAt,
        long revision) {
}
